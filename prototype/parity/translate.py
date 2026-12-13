"""`parity translate`: an LLM writes the Java translation; the verifier judges it (CONTRACTS §6).

Context is built deterministically and generically from the parser (`parse.json`), the program
spec (harness interface), the GnuCOBOL dialect rules (`prompts/dialect-gnucobol-ibm.md`), the
runtime API (generated from the Java sources, so it cannot drift) and the COBOL source with
copybooks expanded by `cobc -E`. No program-specific facts or expected values go in. The rendered
prompt (`prompts/translate-v2.md`) goes to the Claude Code CLI; the single Java code block in the
answer is written to `out/<P>/impl/translated/<Class>.java`.

With `repair=True` the candidate is compiled (`javarun.compile_candidate`) and verified
(`compare.verify`). What goes back to the model for a corrected full file, at most `max_rounds`
times: javac errors, a truncated verifier error, a rejected answer's format error, or a compact
field-level diff summary (the first few differing fields per failing dataset, with the COBOL and
Java values of those fields). Never whole expected records or files.

Cache (`cache/<P>/`, committed), key = sha256(prompt version, provider, model, rendered prompt):
  * `<key>.prompt.md`: the exact prompt sent, for audit.
  * `<key>.<timestamp>.json` (+ `.java`, or `.answer.md` for an answer with no valid Java): every
    attempt, failed ones included, with its repair rounds.
  * `<key>.java` + `<key>.json`: the entry: the verified attempt if there is one (a later failed
    attempt never replaces it), otherwise the latest attempt; `history` lists every attempt.
  * `latest.json`: the newest entry verified equivalent on every dataset (provider and model
    recorded).

Precedence (`use_cache=True`, the default):
  1. the exact key, only if its entry is verified equivalent (`note`: exact cache hit);
  2. else `latest.json`'s verified entry (`note`: fallback, e.g. after the prompt changed);
  3. else a live call.
`use_cache=False` always goes live. `provider="cache"` is steps 1-2 or ParityError, and works
without cobc or the parser. A replay is pure: no model call, no compile, no verify (`parity
verify --impl translated` does that).
"""

from __future__ import annotations

import hashlib
import importlib
import json
import re
import subprocess
import tempfile
import time
from datetime import UTC, datetime
from pathlib import Path

from parity import parse, paths, report
from parity.model import Comparison, ParityError, Translation

PROMPT_VERSION = "v2"
PROMPTS = paths.PROTO / "prompts"
DIALECT = PROMPTS / "dialect-gnucobol-ibm.md"
CACHE = paths.PROTO / "cache"
RUNTIME_SRC = paths.PROTO / "java/runtime/src/main/java/com/cobolparity/runtime"

CLAUDE_MODEL = "claude-opus-5-5"  # pinned full id: it is part of the cache key
CLAUDE_EFFORT = "high"
CLAUDE_TIMEOUT = 600  # seconds per model call
CLAUDE_CMD = [
    "claude",
    "-p",  # non-interactive, prompt on stdin
    "--model",
    CLAUDE_MODEL,
    "--effort",
    CLAUDE_EFFORT,
    "--output-format",
    "json",  # result text plus is_error and the models actually used
    "--tools",
    "",  # no tools: a pure text completion
    "--safe-mode",  # no CLAUDE.md, skills, plugins, hooks, MCP servers or custom agents
    "--no-session-persistence",
    "--strict-mcp-config",
    "--setting-sources",
    "",  # no user/project settings
]

DIFF_DATASETS = 4  # failing datasets described per repair round
DIFF_FIELDS = 3  # field diffs shown per dataset
FEEDBACK_LINES = 40  # javac / stderr lines fed back
ERROR_LINES = 20  # verifier exception lines fed back
ANSWER_CHARS = 20_000  # a rejected answer shown back to the model


# ---------------------------------------------------------------- context


def _class_name(program: str) -> tuple[str, str]:
    pkg, _, cls = paths.load_spec(program)["java_main"].rpartition(".")
    return pkg, cls


def _parse(program: str) -> dict:
    return parse.parse(program)


def _words(text: str) -> list[str]:
    """Tokens for comparing a cobc -E line with its source line (cobc drops separator commas)."""
    return text.replace(",", " ").split()


def expanded_source(source: Path, copybooks: Path, flags: list[str]) -> str:
    """`cobc -E` output, labelled with original line numbers (`CPYBOOK:n` inside copybooks).

    Each line keeps its original indentation when it matches the source text (it always does
    without COPY REPLACING); the cobc directives and their machine-specific paths are dropped.
    """
    cmd = ["cobc", "-E", *flags, "-I", str(copybooks), str(source)]
    try:
        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=120)
    except FileNotFoundError as e:
        raise ParityError("cobc (GnuCOBOL) not found on PATH") from e
    if proc.returncode != 0:
        raise ParityError(f"cobc -E failed for {source.name}:\n{proc.stderr}")
    out, texts = [], {}
    current, n, src = source, 0, source.resolve()
    for line in proc.stdout.splitlines():
        if m := re.match(r'#line (\d+) "(.*)"', line):
            n, current = int(m[1]), Path(m[2])
            continue
        if line.startswith("#"):
            continue
        if line.strip():
            if current not in texts:
                texts[current] = current.read_text(encoding="latin-1").splitlines()
            orig = texts[current]
            text = orig[n - 1][7:72].rstrip() if n <= len(orig) else ""
            if _words(text) != _words(line):
                text = " " + line.strip()
            label = str(n) if current.resolve() == src else f"{current.stem.upper()}:{n}"
            out.append(f"{label:>11} |{text}")
        n += 1
    return "\n".join(out)


def _javadoc(lines: list[str]) -> str:
    """A Javadoc comment as plain text: tags unwrapped, HTML reduced to line breaks."""
    text = "\n".join(re.sub(r"^\s*/?\*+/?", "", ln).rstrip("*/ ") for ln in lines)
    text = re.sub(r"\{@code ('.')\}", r"\1", text)  # {@code '{'} has unbalanced braces
    text = re.sub(
        r"\{@(?:code|link|linkplain|literal)\s+([^{}]*(?:\{[^{}]*\}[^{}]*)*)\}", r"\1", text
    )
    text = re.sub(r"\s*<li>\s*", "\n- ", text)
    text = re.sub(r"\s*<(?:p|ul|ol|table|/tr)>\s*", "\n", text)
    text = re.sub(r"\s*<td>\s*", " | ", text)
    text = re.sub(r"</?\w+[^>]*>", "", text)
    paras = [" ".join(p.split()) for p in re.split(r"\n(?=\s*(?:- |@|\n))|\n\s*\n", text)]
    return "\n".join(p for p in paras if p)


def _first_sentence(doc: str) -> str:
    line = doc.split("\n", 1)[0]
    m = re.search(r"(?<![.])(?<!e\.g)(?<!i\.e)\.(?=\s|$)", line)
    return line[: m.start() + 1] if m else line


def runtime_api(src: Path = RUNTIME_SRC) -> str:
    """Public API of the runtime from its sources: package doc, every class's Javadoc, and each
    public member's full signature (wrapped lines joined) with its first Javadoc sentence."""
    out = []
    pkg = src / "package-info.java"
    if pkg.exists():
        lines = pkg.read_text().splitlines()
        out.append(_javadoc([ln for ln in lines if not ln.startswith("package")]))
    for path in sorted(src.glob("*.java")):
        if path.name == "package-info.java":
            continue
        doc, buf, sig_lines = None, None, None
        for line in path.read_text().splitlines():
            s = line.strip()
            if buf is not None:  # inside a Javadoc comment
                buf.append(line)
                if "*/" in s:
                    doc, buf = _javadoc(buf), None
                continue
            if sig_lines is not None:  # inside a wrapped declaration
                sig_lines.append(s)
            elif s.startswith("/**"):
                buf = [line]
                if s.endswith("*/") and len(s) > 4:
                    doc, buf = _javadoc(buf), None
                continue
            elif s.startswith("public "):
                sig_lines = [s]
            elif s and not s.startswith("@"):
                doc = None
                continue
            else:
                continue
            joined = " ".join(sig_lines)
            end = re.search(r"[{;]", joined)
            if not end:
                continue
            sig = re.sub(r"\(\s+", "(", re.sub(r"\s+\)", ")", joined[: end.start()].strip()))
            sig_lines = None
            if re.search(r"\b(class|interface|enum|record)\b", sig) and "(" not in sig:
                out.append(f"\n### {sig}\n{doc or ''}".rstrip())
            else:
                out.append(f"- `{sig}`" + (f": {_first_sentence(doc)}" if doc else ""))
            doc = None
    return "\n".join(out).strip()


def _harness(program: str) -> str:
    """The harness interface from the program spec: entry, env vars, formats, exit code."""
    spec = paths.load_spec(program)
    pkg, cls = _class_name(program)
    lines = [
        f"- Run as `java -cp <runtime.jar>:<classes> {pkg}.{cls} <PARM-DATE>`; `args[0]` is the "
        f"PARM-DATE the harness passes (e.g. `{spec.get('parm_date', '')}`).",
    ]
    for f in spec["files"]:
        rec = f"{f['record']}, {f['length']}-byte records"
        if f["organization"] == "indexed":
            keys = f"primary key at offset {f['key'][0]}, length {f['key'][1]}"
            if "alt_key" in f:
                keys += f"; alternate key at offset {f['alt_key'][0]}, length {f['alt_key'][1]}"
            lines.append(
                f"- `{f['dd']}`: path of a line-sequential `.txt` file with the initial contents "
                f"of indexed file `{f['name']}` ({rec}, one record per line, in primary-key order"
                f"; {keys})."
            )
        if "java_output_env" in f:
            lines.append(
                f"- `{f['java_output_env']}`: path where the Java writes the final state of "
                f"`{f['name']}` when the program ends: every record, primary-key order, fixed "
                f"{f['length']}-byte records, no newlines. Also on the abend path: the COBOL "
                "harness unloads the indexed file after the program ends, whatever the exit code."
            )
        elif f["role"] == "output":
            lines.append(
                f"- `{f['dd']}`: path of output file `{f['name']}` ({rec}, written as fixed-length"
                " records with no newlines)."
            )
        for start, end, why in f.get("mask", []):
            lines.append(
                f"  - bytes {start}-{end} of `{f['name']}` ({why}) are masked in the compare, "
                "but must still be produced in the COBOL format."
            )
    lines += [
        "- stdout must be byte-identical to the COBOL program's DISPLAY output, line for line.",
        "- Exit code 0 when the program ends normally; 16 after an abend (`CALL 'CEE3ABD'`), with "
        "everything written so far flushed.",
    ]
    driver = spec.get("driver")
    if driver:
        code = [
            ln.rstrip()
            for ln in paths.resolve(driver).read_text().splitlines()
            if ln.strip() and ln[6:7] != "*"
        ]
        lines.append("\nThe COBOL program is called by this driver (not translated):\n")
        lines.append("```cobol\n" + "\n".join(code) + "\n```")
    return "\n".join(lines)


def _files(data: dict) -> str:
    out = []
    for f in data.get("files", []):
        alt = ", alt " + ", ".join(f["alternate_keys"]) if f.get("alternate_keys") else ""
        out.append(
            f"- {f.get('select')} ASSIGN {f.get('assign')}: {f.get('organization')} "
            f"{f.get('access')}, key {f.get('record_key') or '-'}{alt}, status "
            f"{f.get('status')}, FD {f.get('fd_record')} ({f.get('length')} bytes), "
            f"OPEN {f.get('open_mode')}"
        )
    return "\n".join(out) or "(none)"


def _records(data: dict) -> str:
    out = []
    for name, fields in data.get("records", {}).items():
        size = max((f.get("offset", 0) + f.get("length", 0) for f in fields), default=0)
        out.append(f"{name} ({size} bytes)")
        for f in fields:
            extra = [
                f"{k}={f[k]}"
                for k in ("occurs", "redefines", "value")
                if f.get(k) not in (None, "")
            ]
            extra += [
                f"88 {c['name']}={'/'.join(c.get('values', []))}" for c in f.get("conditions", [])
            ]
            kind = f.get("kind", "")
            if kind in ("zoned", "packed", "binary"):
                kind += f" {f.get('int_digits', 0)}.{f.get('scale', 0)}"
                kind += " signed" if f.get("signed") else ""
            out.append(
                f"  {f.get('offset', '?')!s:>4} {f.get('length', '?')!s:>4}  "
                f"{f.get('level', '')!s:>2} {f.get('name', ''):<24} "
                f"{f.get('pic') or '-':<11} {f.get('usage', ''):<8} "
                f"{kind}  {' '.join(extra)}".rstrip()
            )
    return "\n".join(out) or "(none)"


def _rules(data: dict) -> str:
    out = []
    for r in data.get("rules", []):
        out.append(
            f"- **{r.get('id')}** ({r.get('kind')}, {r.get('paragraph')}, line {r.get('line')}): "
            f"`{r.get('text')}`\n  {r.get('summary')}"
            + (f"\n  Semantics: {r['semantics']}" if r.get("semantics") else "")
        )
    return "\n".join(out) or "(none)"


def build_context(program: str) -> dict[str, str]:
    """Every template slot, deterministically."""
    spec = paths.load_spec(program)
    pkg, cls = _class_name(program)
    data = _parse(program)
    source = expanded_source(
        paths.resolve(spec["source"]),
        paths.resolve(spec["copybooks"]),
        list(spec.get("cobc_flags", [])),
    )
    return {
        "program": spec["program"],
        "package": pkg,
        "class": cls,
        "harness": _harness(program),
        "dialect": DIALECT.read_text().strip(),
        "files": _files(data),
        "records": _records(data),
        "rules": _rules(data),
        "assumptions": "\n".join(f"- {a}" for a in data.get("assumptions", [])) or "(none)",
        "runtime_api": runtime_api(),
        "source": source,
    }


def _fill(template: str, slots: dict[str, str]) -> str:
    text = (PROMPTS / f"{template}-{PROMPT_VERSION}.md").read_text()
    # one pass, so slot values containing `{{...}}` are never expanded again
    return re.sub(r"\{\{(\w+)\}\}", lambda m: slots[m[1]], text)


def render_prompt(program: str) -> str:
    return _fill("translate", build_context(program))


def cache_key(prompt: str, provider: str, model: str) -> str:
    h = hashlib.sha256()
    for part in (PROMPT_VERSION, provider, model, prompt):
        h.update(part.encode())
        h.update(b"\0")
    return h.hexdigest()


# ---------------------------------------------------------------- provider


def _call_claude(prompt: str) -> tuple[str, str]:
    """One non-interactive Claude Code call: (answer text, model actually used)."""
    with tempfile.TemporaryDirectory(prefix="parity-claude-") as cwd:  # no project CLAUDE.md
        try:
            proc = subprocess.run(
                CLAUDE_CMD,
                input=prompt,
                capture_output=True,
                text=True,
                timeout=CLAUDE_TIMEOUT,
                cwd=cwd,
            )
        except FileNotFoundError as e:
            raise ParityError("claude CLI not found on PATH (use --provider cache)") from e
        except subprocess.TimeoutExpired as e:
            raise ParityError(f"claude timed out after {CLAUDE_TIMEOUT}s") from e
    if proc.returncode != 0:
        raise ParityError(
            f"claude failed (rc {proc.returncode}): {_tail(proc.stderr + proc.stdout)}"
        )
    try:
        data = json.loads(proc.stdout)
    except ValueError as e:
        raise ParityError(f"claude returned no JSON: {_tail(proc.stdout)}") from e
    if data.get("is_error") or not isinstance(data.get("result"), str):
        raise ParityError(f"claude error: {_tail(str(data.get('result') or data))}")
    usage = data.get("modelUsage") or {}
    used = max(usage, key=lambda m: usage[m].get("outputTokens", 0), default=CLAUDE_MODEL)
    return data["result"], used


PROVIDERS = {"claude": (_call_claude, CLAUDE_MODEL)}

FENCE = re.compile(r"^[ \t]*```[ \t]*([\w+-]*)[ \t]*\n(.*?)^[ \t]*```[ \t]*$", re.M | re.S)


def extract_java(text: str, package: str, cls: str) -> str:
    """The answer's single fenced block, which must declare `package.cls`."""
    blocks = FENCE.findall(text)
    if not blocks:
        raise ParityError("model answer has no fenced code block")
    if len(blocks) > 1:
        raise ParityError(f"model answer has {len(blocks)} code blocks, expected exactly one")
    code = blocks[0][1].rstrip() + "\n"
    if not re.search(rf"^\s*package\s+{re.escape(package)}\s*;", code, re.M):
        raise ParityError(f"translated source does not declare package {package}")
    if not re.search(rf"\bpublic\s+(?:final\s+)?class\s+{re.escape(cls)}\b", code):
        raise ParityError(f"translated source does not declare public class {cls}")
    return code


# ---------------------------------------------------------------- cache


def _now() -> str:
    return datetime.now(UTC).isoformat(timespec="seconds")


def _cache_dir(program: str) -> Path:
    return CACHE / program.upper()


def _write_json(path: Path, data: dict) -> None:
    path.write_text(json.dumps(data, indent=2) + "\n")


def _load_entry(program: str, key: str | None) -> tuple[str, dict] | None:
    if not key:
        return None
    d = _cache_dir(program)
    src, meta = d / f"{key}.java", d / f"{key}.json"
    if not (src.is_file() and meta.is_file()):
        return None
    return src.read_text(), json.loads(meta.read_text())


def _latest_key(program: str) -> str | None:
    f = _cache_dir(program) / "latest.json"
    return json.loads(f.read_text()).get("key") if f.is_file() else None


def _summary(meta: dict) -> dict:
    return {
        "attempt": meta["attempt"],
        "created": meta["created"],
        "model_used": meta.get("model_used"),
        "seconds": meta.get("seconds"),
        "rounds": len(meta.get("rounds", [])),
        "equivalent": meta.get("equivalent"),
    }


def _save_attempt(program: str, meta: dict, source: str | None, answer: str | None) -> None:
    """Write the attempt's own files, then update the entry and `latest.json`.

    A verified entry is only ever replaced by another verified attempt; `latest.json` only ever
    names a verified entry with its provider and model recorded."""
    d, key, slot = _cache_dir(program), meta["key"], meta["attempt"]
    d.mkdir(parents=True, exist_ok=True)
    if source is not None:
        (d / f"{slot}.java").write_text(source)
    if answer is not None:
        (d / f"{slot}.answer.md").write_text(answer)
    _write_json(d / f"{slot}.json", meta)

    entry_meta = d / f"{key}.json"
    entry = json.loads(entry_meta.read_text()) if entry_meta.is_file() else None
    history = [h for h in (entry or {}).get("history", []) if h["attempt"] != slot]
    history.append(_summary(meta))
    verified = meta.get("equivalent") is True
    keep = entry and entry.get("equivalent") is True and entry.get("attempt") != slot
    if source is not None and (verified or not keep):
        (d / f"{key}.java").write_text(source)
        _write_json(entry_meta, meta | {"history": history})
    else:
        _write_json(entry_meta, (entry or meta) | {"history": history})
    if verified and meta.get("provider") and meta.get("model"):
        latest = {"key": key, "model": meta["model"], "updated": _now()}
        _write_json(d / "latest.json", latest)


def _out_path(program: str) -> Path:
    _, cls = _class_name(program)
    return paths.program_dir(program) / "impl" / "translated" / f"{cls}.java"


def _write_out(program: str, source: str) -> Path:
    """Write the translated source; a changed source makes the last translated verdict stale."""
    out = _out_path(program)
    if not out.is_file() or out.read_text() != source:
        (report.results_dir(program) / "verify-translated.json").unlink(missing_ok=True)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(source)
    return out


# ---------------------------------------------------------------- repair


def _verifier():
    """Package E's (compile_candidate, verify), or None while it isn't installed."""
    try:
        javarun = importlib.import_module("parity.javarun")
        compare = importlib.import_module("parity.compare")
    except ModuleNotFoundError as e:
        if e.name in ("parity.javarun", "parity.compare"):
            return None
        raise
    return javarun.compile_candidate, compare.verify


def _tail(text: str, n: int = FEEDBACK_LINES) -> str:
    lines = text.strip().splitlines()
    return "\n".join(lines[-n:]) if len(lines) > n else text.strip()


def _head(text: str, n: int = FEEDBACK_LINES) -> str:
    lines = text.strip().splitlines()
    return "\n".join(lines[:n] + ([f"... ({len(lines) - n} more lines)"] if len(lines) > n else []))


def _rules_near(field: str, rules: list[dict]) -> list[str]:
    pat = re.compile(rf"(?<![\w-]){re.escape(field)}(?![\w-])")
    return [
        r["id"]
        for r in rules
        if any(pat.search(str(r.get(k, ""))) for k in ("text", "summary", "semantics"))
    ]


def compile_feedback(error: str) -> str:
    return "**The Java does not compile.** javac reported:\n\n```\n" + _head(error) + "\n```"


def diff_feedback(program: str, comparisons: list[Comparison], rules: list[dict]) -> str:
    """Field-level evidence only: which fields differ and how, never whole expected records."""
    bad = [c for c in comparisons if not c.ok]
    out = [f"**{len(comparisons) - len(bad)} of {len(comparisons)} datasets match.**"]
    for c in bad[:DIFF_DATASETS]:
        out.append(f"\nDataset `{c.dataset}`:")  # no tags: they name the cases (hints)
        if c.rc_cobol != c.rc_java:
            out.append(f"- exit code: COBOL {c.rc_cobol}, Java {c.rc_java}")
            stderr = paths.run_dir(program, c.dataset, f"java:{c.impl}") / "stderr.txt"
            if stderr.is_file() and stderr.read_text(errors="replace").strip():
                err = _tail(stderr.read_text(errors="replace"), 15)
                out.append(f"- Java stderr (last lines):\n```\n{err}\n```")
        for name, s in c.files.items():
            if not s.records_cobol == s.records_java == s.records_equal:
                out.append(
                    f"- `{name}`: {s.records_cobol} records from COBOL, {s.records_java} from "
                    f"Java, {s.records_equal} identical"
                )
        if not c.stdout_equal and not any(d.file == "stdout" for d in c.diffs):
            out.append("- stdout differs")
        for d in c.diffs[:DIFF_FIELDS]:
            cob, jav = report.show_pair(d.cobol, d.java, 60)
            near = _rules_near(d.field, rules)
            where = "stdout" if d.file == "stdout" else f"`{d.file}` record {d.record}"
            out.append(
                f"- {where}, field {d.field} (offset {d.offset}, length {d.length}): "
                f"COBOL `{cob}` vs Java `{jav}`" + (f" (rules {', '.join(near)})" if near else "")
            )
        if len(c.diffs) > DIFF_FIELDS:
            out.append(f"- ... {len(c.diffs) - DIFF_FIELDS} more field differences")
    if len(bad) > DIFF_DATASETS:
        out.append(f"\n... {len(bad) - DIFF_DATASETS} more datasets differ")
    return "\n".join(out)


def _first_diff(comparisons: list[Comparison]) -> dict | None:
    for c in comparisons:
        if c.ok:
            continue
        if c.diffs:
            d = c.diffs[0]
            return {"dataset": c.dataset, "file": d.file, "record": d.record, "field": d.field,
                    "cobol": d.cobol, "java": d.java}  # fmt: skip
        return {"dataset": c.dataset, "rc_cobol": c.rc_cobol, "rc_java": c.rc_java,
                "stdout_equal": c.stdout_equal}  # fmt: skip
    return None


def _run_attempt(
    program: str, prompt: str, meta: dict, text: str, call, verifier, max_rounds: int
) -> str:
    """Check the answer, compile, verify, and feed every failure back, at most `max_rounds`
    times; returns the last valid source. The attempt is saved after every step, so a crash or
    a malformed answer never loses a paid generation. Without a verifier: one check, no repair."""
    pkg, cls = _class_name(program)
    rounds = meta["rounds"]
    good = None  # the last answer with valid Java
    for i in range(max_rounds + 1):
        rec: dict = {"round": i}
        try:
            source = extract_java(text, pkg, cls)
        except ParityError as e:
            source = None
            rec["answer_error"] = str(e)
            feedback = f"**Your answer was rejected:** {e}."
        else:
            good = source
            _write_out(program, source)
        if source is not None and verifier is None:
            rounds.append(rec)
            _save_attempt(program, meta, source, None)
            return source
        if source is not None:
            compile_candidate, verify = verifier
            try:
                compile_candidate(program, "translated", _out_path(program))
            except ParityError as e:
                rec |= {"compile_ok": False, "error": _head(str(e), 5)}
                feedback = compile_feedback(str(e))
            else:
                rec["compile_ok"] = True
                try:  # datasets exist (checked first), so this is the candidate's (hang, crash)
                    comparisons = verify(program, impl="translated")
                except ParityError as e:
                    rec["error"] = _head(str(e), 5)
                    feedback = (
                        "**The verifier could not finish running the Java:**\n\n```\n"
                        + _head(str(e), ERROR_LINES)
                        + "\n```"
                    )
                else:
                    ok = sum(1 for c in comparisons if c.ok)
                    rec |= {"datasets_ok": ok, "datasets_total": len(comparisons),
                            "first_diff": _first_diff(comparisons)}  # fmt: skip
                    if comparisons and ok == len(comparisons):
                        rounds.append(rec)
                        meta["equivalent"] = True
                        _save_attempt(program, meta, source, None)
                        return source
                    feedback = diff_feedback(program, comparisons, _parse(program)["rules"])
        rounds.append(rec)
        if verifier is not None:
            meta["equivalent"] = False
        _save_attempt(program, meta, good, text if source is None else None)
        if verifier is None or i == max_rounds:
            break
        last = source or good
        shown = f"```java\n{last}```" if last else _head(text[:ANSWER_CHARS], 400)
        slots = {"prompt": prompt, "round": str(i + 1), "source": shown, "feedback": feedback}
        t0 = time.perf_counter()
        text, used = call(_fill("repair", slots))
        meta["seconds"] = round(meta["seconds"] + time.perf_counter() - t0, 1)
        meta["model_used"] = used
    if good is None:
        raise ParityError(f"no valid Java in the model's answer ({rounds[-1]['answer_error']})")
    return good


# ---------------------------------------------------------------- entry point


def _replay(program: str, hit: tuple[str, dict], t0: float, note: str) -> Translation:
    source, meta = hit
    return Translation(
        source=_write_out(program, source),
        cached=True,
        seconds=time.perf_counter() - t0,
        provider=meta.get("provider", "cache"),
        model=meta.get("model_used") or meta.get("model", ""),
        note=note,
    )


def _live_note(meta: dict, repair: bool) -> str:
    repairs = max(len(meta["rounds"]) - 1, 0)
    if meta["equivalent"] is True:
        return f"live: equivalent after {report.plural(repairs, 'repair round')}"
    if meta["equivalent"] is False:
        return f"live: NOT equivalent after {report.plural(repairs, 'repair round')}"
    return "live: not verified" + ("" if not repair else " (verifier not installed)")


def translate(
    program: str,
    provider: str = "claude",
    use_cache: bool = True,
    *,
    repair: bool = True,
    max_rounds: int = 3,
) -> Translation:
    """Translate `program` to Java; see the module docstring for the cache precedence."""
    program = program.upper()
    if provider != "cache" and provider not in PROVIDERS:
        raise ParityError(f"unknown provider {provider!r} (known: cache, {', '.join(PROVIDERS)})")
    t0 = time.perf_counter()

    keyed = "claude" if provider == "cache" else provider  # replay looks up claude's entries
    prompt = key = None
    try:
        prompt = render_prompt(program)
        key = cache_key(prompt, keyed, PROVIDERS[keyed][1])
    except ParityError:
        if provider != "cache":
            raise  # replay works without cobc / the parser: it falls back to latest.json

    if use_cache or provider == "cache":
        exact = _load_entry(program, key)
        if exact and exact[1].get("equivalent") is True:
            return _replay(program, exact, t0, "exact cache hit (verified for this prompt)")
        latest_key = _latest_key(program)
        latest = _load_entry(program, latest_key)
        if latest and latest[1].get("equivalent") is True:
            why = "prompt changed since" if latest_key != key else "no entry for this prompt"
            return _replay(program, latest, t0, f"fallback to last verified translation ({why})")
        if provider == "cache":
            raise ParityError(f"no verified cached translation for {program}")

    verifier = _verifier() if repair else None
    if verifier is not None and not paths.datasets(program):
        raise ParityError(f"no datasets for {program}: run `parity gen {program}` before repair")
    call, model = PROVIDERS[provider]
    d = _cache_dir(program)
    d.mkdir(parents=True, exist_ok=True)
    (d / f"{key}.prompt.md").write_text(prompt)
    pkg, cls = _class_name(program)
    meta = {
        "program": program,
        "class": f"{pkg}.{cls}",
        "key": key,
        "attempt": f"{key}.{datetime.now(UTC):%Y%m%dT%H%M%S%f}",
        "prompt_version": PROMPT_VERSION,
        "prompt_sha256": hashlib.sha256(prompt.encode()).hexdigest(),
        "provider": provider,
        "model": model,
        "effort": CLAUDE_EFFORT if provider == "claude" else None,
        "created": _now(),
        "equivalent": None,  # unknown until verified
        "verified": "yes" if verifier else ("unavailable" if repair else "repair off"),
        "rounds": [],
    }
    text, meta["model_used"] = call(prompt)
    meta["seconds"] = round(time.perf_counter() - t0, 1)
    source = _run_attempt(program, prompt, meta, text, call, verifier, max_rounds)
    return Translation(
        source=_write_out(program, source),
        cached=False,
        seconds=time.perf_counter() - t0,
        provider=provider,
        model=meta["model_used"],
        note=_live_note(meta, repair),
    )
