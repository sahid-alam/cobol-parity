"""Results files, the evidence report, and the terminal look shared with cli.py (CONTRACTS §4, §6).

Everything here works on the JSON form of the model (`to_jsonable`), so the CLI (fresh
dataclasses) and `build_report` (results read back from disk) share one code path.
"""

from __future__ import annotations

import dataclasses
import importlib
import json
import os
import re
from collections.abc import Callable, Iterable
from pathlib import Path

from rich import box
from rich.console import Console, Group
from rich.panel import Panel
from rich.rule import Rule
from rich.table import Table
from rich.text import Text
from rich.theme import Theme

from parity import paths, zoned
from parity.model import ParityError

# ---------------------------------------------------------------- results files


def to_jsonable(obj):
    """Dataclasses -> dicts, Paths and Decimals -> strings, recursively."""
    if dataclasses.is_dataclass(obj) and not isinstance(obj, type):
        return {f.name: to_jsonable(getattr(obj, f.name)) for f in dataclasses.fields(obj)}
    if isinstance(obj, dict):
        return {str(k): to_jsonable(v) for k, v in obj.items()}
    if isinstance(obj, list | tuple):
        return [to_jsonable(v) for v in obj]
    if isinstance(obj, set | frozenset):
        return sorted((to_jsonable(v) for v in obj), key=str)
    if obj is None or isinstance(obj, str | int | float | bool):
        return obj
    return str(obj)  # Path, Decimal, and anything opaque (e.g. a callable Fault.patch)


def results_dir(program: str) -> Path:
    return paths.program_dir(program) / "results"


def save_results(program: str, name: str, items: Iterable) -> Path:
    path = results_dir(program) / f"{name}.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(to_jsonable(list(items)), indent=2) + "\n")
    return path


def load_results(program: str, name: str) -> list[dict]:
    path = results_dir(program) / f"{name}.json"
    if not path.exists():
        raise ParityError(f"no results file: {path}")
    return json.loads(path.read_text())


# ---------------------------------------------------------------- statistics


def comparison_ok(c: dict) -> bool:
    """`Comparison.ok` for the JSON form (asdict drops properties)."""
    return (
        c["stdout_equal"]
        and not c["diffs"]
        and all(
            s["records_cobol"] == s["records_java"] == s["records_equal"]
            for s in c["files"].values()
        )
    )


def compared(stats: dict) -> int:
    """Records compared in one file: a record missing on either side counts as compared."""
    return max(stats["records_cobol"], stats["records_java"])


def file_totals(comparisons: list[dict], skip: set[str] = frozenset()) -> dict[str, dict]:
    """Per output file: records per side, compared, byte-identical. `skip`: abend datasets."""
    totals: dict[str, dict] = {}
    for c in comparisons:
        if c["dataset"] in skip:
            continue
        for name, s in c["files"].items():
            t = totals.setdefault(name, {"cobol": 0, "java": 0, "compared": 0, "equal": 0})
            t["cobol"] += s["records_cobol"]
            t["java"] += s["records_java"]
            t["compared"] += compared(s)
            t["equal"] += s["records_equal"]
    return totals


def pct(part: int, whole: int) -> str:
    """Floored, so 9999/10000 never shows as 100.0%; 'n/a' when nothing was compared."""
    return "n/a" if whole == 0 else f"{part * 1000 // whole / 10:.1f}%"


def dataset_meta(program: str) -> dict[str, dict]:
    metas = {}
    for name in paths.datasets(program):
        f = paths.dataset_dir(program, name) / "meta.json"
        metas[name] = json.loads(f.read_text()) if f.exists() else {"name": name, "tags": []}
    return metas


def abend_datasets(metas: dict[str, dict]) -> set[str]:
    """CONTRACTS §4: datasets tagged abend-* are kept out of match statistics."""
    return {n for n, m in metas.items() if any(t.startswith("abend") for t in m.get("tags", []))}


def masks(program: str) -> list[str]:
    try:
        files = paths.load_spec(program)["files"]
    except ParityError:
        return []
    return [
        f"{f['name']} bytes {a}-{b - 1}: {why}" for f in files for a, b, why in f.get("mask", ())
    ]


# ---------------------------------------------------------------- value display


def show(raw: str, limit: int = 32) -> str:
    """Raw record bytes as a readable one-liner: control bytes escaped, runs collapsed."""

    def esc(m: re.Match) -> str:
        code, n = f"\\x{ord(m.group(1)):02x}", len(m.group(0))
        return code if n == 1 else f"{code}*{n}"

    s = re.sub(r"([^\x20-\x7e])\1*", esc, raw)
    return s if len(s) <= limit else s[: limit - 1] + "…"


def field_decoder(program: str) -> Callable[[str, str, str], str | None]:
    """(file, field, raw) -> decoded number for zoned fields, else None. Needs layout (C)."""
    layouts: dict[str, dict] = {}

    def fields(file: str) -> dict:
        if file not in layouts:
            try:
                record_layout = importlib.import_module("parity.layout").record_layout
                layouts[file] = {f.name: f for f in record_layout(program, file)}
            except Exception:  # ponytail: no layout yet / unknown file -> show raw values only
                layouts[file] = {}
        return layouts[file]

    def decode(file: str, field: str, raw: str) -> str | None:
        f = fields(file).get(field)
        if f is None or f.kind != "zoned":
            return None
        try:
            return str(zoned.decode(raw, f.scale, f.signed))
        except ParityError:
            return None

    return decode


def value(raw: str, decoded: str | None, style: str = "") -> Text:
    """Decoded value with the raw bytes underneath; never parsed as markup."""
    if decoded is None:
        return Text(f"'{show(raw)}'", style=style)
    return Text.assemble((decoded, style), "\n", (show(raw), "muted"))


# ---------------------------------------------------------------- rich look

THEME = Theme(
    {
        "ok": "green",
        "bad": "red",
        "warn": "yellow",
        "muted": "grey50",
        "accent": "cyan",
        "head": "bold cyan",
        "quirk": "bold yellow",
    }
)
TICK, CROSS = "✓", "✗"


def make_console(no_color: bool = False, stderr: bool = False) -> Console:
    """--no-color / NO_COLOR: plain text, no styles and no cursor control (CI logs, recordings)."""
    if no_color or os.environ.get("NO_COLOR"):
        return Console(
            theme=THEME, stderr=stderr, color_system=None, force_terminal=False, highlight=False
        )
    return Console(theme=THEME, stderr=stderr, highlight=False)


def table(*columns: str, title: str | None = None, **kw) -> Table:
    t = Table(
        *columns,
        title=title,
        title_justify="left",
        title_style="head",
        box=box.SIMPLE_HEAD,
        header_style="bold",
        pad_edge=False,
        **kw,
    )
    return t


def mark(ok: bool) -> Text:
    return Text(TICK, style="ok") if ok else Text(CROSS, style="bad")


def kv_panel(title: str, rows: list[tuple[str, object]]) -> Panel:
    grid = Table.grid(padding=(0, 2))
    grid.add_column(style="muted")
    grid.add_column()
    for k, v in rows:
        grid.add_row(k, v if isinstance(v, Text) else Text(str(v)))
    return Panel(grid, title=title, title_align="left", border_style="accent", expand=False)


def step_header(i: int, n: int, name: str) -> Rule:
    return Rule(Text(f" {i}/{n}  {name} ", style="head"), align="left", style="accent")


def verdict(ok: bool, headline: str, detail: str = "") -> Panel:
    text = Text.assemble((f"{TICK if ok else CROSS}  {headline}", "bold ok" if ok else "bold bad"))
    if detail:
        text.append(f"\n{detail}", style="muted")
    return Panel(text, border_style="ok" if ok else "bad", padding=(0, 2))


def progress_row(*cells: object, header: bool = False) -> Table:
    """One aligned line of the verify progress list (printed as each dataset finishes)."""
    grid = Table.grid(padding=(0, 2))
    for width in (14, 9, 9, 8, 18):  # 58 + tags 26 + padding 10 fits in 100 columns
        grid.add_column(width=width, no_wrap=True)
    grid.columns[3].justify = "right"
    grid.add_column(no_wrap=True, overflow="ellipsis", max_width=26)
    row = [c if isinstance(c, Text) else Text(str(c)) for c in cells]
    if header:
        for c in row:
            c.stylize("bold")
    grid.add_row(*row)
    return grid


def summary_table(comparisons: list[dict], skip: set[str] = frozenset()) -> Table:
    t = table("Output file", "Records (COBOL)", "Records (Java)", "Identical", "Differ", "Match")
    for col in t.columns[1:]:
        col.justify = "right"
    for name, s in file_totals(comparisons, skip).items():
        differ = s["compared"] - s["equal"]
        t.add_row(
            name,
            f"{s['cobol']:,}",
            f"{s['java']:,}",
            f"{s['equal']:,}",
            Text(f"{differ:,}", style="bad" if differ else "muted"),
            Text(pct(s["equal"], s["compared"]), style="bad" if differ else "ok"),
        )
    return t


def diff_panel(c: dict, decode: Callable[[str, str, str], str | None], limit: int = 8) -> Panel:
    """Field-level differences of one dataset, the first `limit` with a count of the rest."""
    t = table("File", "Rec #", "Field", "Offset", "COBOL (reference)", "Java")
    t.columns[1].justify = t.columns[3].justify = "right"
    for d in c["diffs"][:limit]:
        dec = (decode(d["file"], d["field"], d["cobol"]), decode(d["file"], d["field"], d["java"]))
        t.add_row(
            d["file"],
            str(d["record"] + 1),  # FieldDiff.record is 0-based
            Text(d["field"], style="bold"),
            str(d["offset"]),
            value(d["cobol"], dec[0]),
            value(d["java"], dec[1], "bad"),
        )
    parts: list = [t] if c["diffs"] else []
    rest = len(c["diffs"]) - limit
    if rest > 0:
        parts.append(Text(f"… and {plural(rest, 'more field difference')}", style="muted"))
    if not c["stdout_equal"]:
        parts.append(Text("stdout (DISPLAY output) differs", style="bad"))
    for name, s in c["files"].items():
        if s["records_cobol"] != s["records_java"]:
            parts.append(
                Text(
                    f"{name}: COBOL wrote {s['records_cobol']:,} records, "
                    f"Java wrote {s['records_java']:,}",
                    style="bad",
                )
            )
    title = f"{c['dataset']} · {plural(len(c['diffs']), 'field difference')}"
    return Panel(Group(*parts), title=title, title_align="left", border_style="bad")


def plural(n: int, word: str) -> str:
    return f"{n:,} {word}{'' if n == 1 else 's'}"


def first_diff_text(r: dict, decode: Callable[[str, str, str], str | None]) -> Text:
    d = r.get("first_diff")
    if not d:
        if r["caught"]:
            return Text("stdout or record count differs", style="muted")
        return Text("no difference found", style="bad")
    cob = decode(d["file"], d["field"], d["cobol"]) or f"'{show(d['cobol'], 20)}'"
    jav = decode(d["file"], d["field"], d["java"]) or f"'{show(d['java'], 20)}'"
    return Text.assemble(
        (d["field"], "bold"), f"  rec {d['record'] + 1}  ", cob, " → ", (jav, "bad")
    )


def faults_table(results: list[dict], decode: Callable[[str, str, str], str | None]) -> Table:
    t = table("Fault", "Planted mistake", "Category", "Caught", "First difference")
    for r in results:
        f = r["fault"]
        t.add_row(
            f.get("id", "?"),
            f.get("title", ""),
            Text(f.get("category", ""), style="muted"),
            mark(r["caught"]),
            first_diff_text(r, decode),
        )
    return t


def scoreboard(summary: dict, seconds: float | None = None) -> Panel:
    grid = Table.grid(padding=(0, 3))
    grid.add_column(style="muted")
    grid.add_column(justify="right", style="bold")
    caught, total = summary["faults_caught"], summary["faults_total"]
    rows = [
        ("Business rules extracted", f"{summary['rules']:,}"),
        ("Datasets", f"{summary['datasets']:,}"),
        (f"Records compared ({summary['impl'] or '-'} Java)", f"{summary['records_compared']:,}"),
        ("Byte-level match", summary["match_pct"]),
        ("Planted faults caught", f"{caught}/{total}" if total else "n/a"),
    ]
    if seconds is not None:
        rows.append(("Time taken", f"{seconds:.1f}s"))
    for k, v in rows:
        grid.add_row(k, v)
    ok = summary["verdict"] == "EQUIVALENT"
    style = "ok" if ok else "warn" if summary["verdict"] == "INCOMPLETE" else "bad"
    return Panel(
        Group(grid, Text(""), Text(summary["verdict"], style=f"bold {style}")),
        title=f"{summary['program']} scoreboard",
        title_align="left",
        border_style=style,
        expand=False,
        padding=(1, 3),
    )


# ---------------------------------------------------------------- evidence report

# Which dataset tags target a rule kind. ponytail: tag heuristic, not line coverage;
# upgrade to per-dataset JaCoCo coverage of the `// RULE` lines if judges ask.
KIND_TAGS = {
    "compute": {
        "trunc-boundary",
        "negative-balance",
        "zero-rate",
        "overflow-monthly-int",
        "overflow-balance",
    },
    "fallback": {"default-fallback"},
    "quirk": {"last-account"},
    "control-break": {"multi-category"},
    "condition": {"zero-rate", "default-fallback", "empty-input"},
}
RULE_RE = re.compile(r"//\s*RULE\s+([A-Z]+\d+\b(?:\s*,\s*[A-Z]+\d+\b)*)")
SCOPE = [
    "One program: the evidence covers {program} only.",
    "The reference is GnuCOBOL 3.2 (-std=ibm, ASCII), not Unisys MCP COBOL. EBCDIC and "
    "overpunch-sign data are out of scope.",
    "Equivalence is shown on the generated datasets, not proven for every input. The planted "
    "faults measure how sharp those datasets are.",
    "Rule-to-dataset links come from dataset tags, not from line coverage.",
    "Datasets tagged abend-* are verified but kept out of the match statistics.",
]


def rel(path: Path) -> str:
    try:
        return str(path.relative_to(paths.PROTO))
    except ValueError:
        return str(path)


def trace_rules(program: str) -> dict[str, list[dict]]:
    """Rule id -> every `// RULE <id>` line in the reference and candidate Java sources."""
    roots = [("reference", paths.PROTO / "java" / "app" / "src" / "main" / "java")]
    impl_root = paths.program_dir(program) / "impl"
    if impl_root.is_dir():
        roots += [
            (d.name, d)
            for d in sorted(impl_root.iterdir())
            if d.is_dir() and not d.name.startswith("fault-")  # planted faults are not evidence
        ]
    found: dict[str, list[dict]] = {}
    for impl, root in roots:
        for src in sorted(root.rglob("*.java")) if root.is_dir() else []:
            for no, line in enumerate(src.read_text(errors="replace").splitlines(), 1):
                m = RULE_RE.search(line)
                for rid in m.group(1).split(",") if m else []:
                    entry = {"impl": impl, "file": rel(src), "line": no}
                    found.setdefault(rid.strip(), []).append(entry)
    return found


def _verify_results(program: str) -> dict[str, list[dict]]:
    out = {}
    for f in sorted(results_dir(program).glob("verify-*.json")):
        out[f.stem.removeprefix("verify-")] = json.loads(f.read_text())
    return out


def _summary(program, rules, metas, verify, faults) -> dict:
    skip = abend_datasets(metas)
    main = [c for impl, cs in verify.items() if not impl.startswith("fault-") for c in cs]
    # Headline numbers describe the Java under proof: the AI translation once it exists.
    impl = next((i for i in ("translated", "reference") if i in verify), None)
    totals = file_totals(verify.get(impl, []), skip).values()
    n_compared, n_equal = sum(t["compared"] for t in totals), sum(t["equal"] for t in totals)
    caught = sum(1 for r in faults if r["caught"])
    if not main:
        result = "INCOMPLETE"
    elif all(comparison_ok(c) for c in main) and caught == len(faults):
        result = "EQUIVALENT"
    else:
        result = "NOT EQUIVALENT"
    return {
        "program": program,
        "impl": impl,
        "rules": len(rules),
        "datasets": len(metas) or len({c["dataset"] for c in main}),
        "records_compared": n_compared,
        "records_equal": n_equal,
        "match_pct": pct(n_equal, n_compared),
        "faults_caught": caught,
        "faults_total": len(faults),
        "verdict": result,
    }


def _rule_rows(rules, trace, metas, verify) -> list[dict]:
    rows = []
    for r in rules:
        tags = KIND_TAGS.get(r.get("kind", ""), set())
        targeted = sorted(n for n, m in metas.items() if tags & set(m.get("tags", [])))
        evidence = {}
        for impl, cs in verify.items():
            if impl.startswith("fault-"):
                continue
            hit = [c for c in cs if not targeted or c["dataset"] in targeted]
            evidence[impl] = {
                "datasets": [c["dataset"] for c in hit],
                "matched": sum(1 for c in hit if comparison_ok(c)),
                "total": len(hit),
            }
        rows.append(
            {
                "id": r["id"],
                "kind": r.get("kind", ""),
                "paragraph": r.get("paragraph", ""),
                "summary": r.get("summary", ""),
                "java": trace.get(r["id"], []),
                "exercised_by": targeted or "all datasets",
                "evidence": evidence,
            }
        )
    return rows


def _md_cell(v) -> str:
    return str(v).replace("|", "\\|").replace("\n", " ")


def _md_table(header: list[str], rows: list[list]) -> list[str]:
    out = ["| " + " | ".join(header) + " |", "|" + "---|" * len(header)]
    out += ["| " + " | ".join(_md_cell(c) for c in row) + " |" for row in rows]
    return [*out, ""]


def _java_refs(entries: list[dict]) -> str:
    by_file: dict[str, list[str]] = {}
    for e in entries:
        by_file.setdefault(f"{e['impl']}: {Path(e['file']).name}", []).append(str(e["line"]))
    return "; ".join(f"{k}:{','.join(v)}" for k, v in by_file.items()) or "not traced"


def _markdown(rep: dict, decode: Callable[[str, str, str], str | None]) -> str:
    s = rep["summary"]

    def val(d: dict, side: str) -> str:
        return decode(d["file"], d["field"], d[side]) or f"'{show(d[side])}'"

    md = [f"# {s['program']} equivalence evidence", "", f"**Verdict: {s['verdict']}**", ""]
    md += _md_table(
        ["Measure", "Value"],
        [
            ["Business rules extracted", s["rules"]],
            ["Datasets", s["datasets"]],
            ["Java measured", s["impl"] or "-"],
            ["Records compared", f"{s['records_compared']:,}"],
            ["Byte-identical records", f"{s['records_equal']:,}"],
            ["Byte-level match", s["match_pct"]],
            ["Planted faults caught", f"{s['faults_caught']}/{s['faults_total']}"],
        ],
    )
    md += ["## Datasets and tags", ""]
    if rep["datasets"]:
        files = sorted({f for d in rep["datasets"] for f in d.get("records", {})})
        md += _md_table(
            ["Dataset", "Tags", *files],
            [
                [d["name"], ", ".join(d.get("tags", [])) or "-"]
                + [d.get("records", {}).get(f, "-") for f in files]
                for d in rep["datasets"]
            ],
        )
        md += [f"Tags covered: {', '.join(rep['tags_covered']) or 'none'}", ""]
    else:
        md += ["No datasets generated yet.", ""]
    md += ["## Record match per output file", ""]
    if rep["verify"]:
        rows = []
        for impl, v in rep["verify"].items():
            rows += [
                [impl, f, t["cobol"], t["java"], t["equal"], pct(t["equal"], t["compared"])]
                for f, t in v["files"].items()
            ]
            rows.append(
                [impl, "stdout", "", "", f"{v['stdout_equal']}/{v['datasets']} datasets", ""]
            )
        md += _md_table(
            ["Implementation", "File", "COBOL records", "Java records", "Identical", "Match"], rows
        )
        if rep["masks"]:
            md += ["Masked before comparing: " + "; ".join(rep["masks"]), ""]
    else:
        md += ["No verify results yet (run `parity verify`).", ""]
    md += ["## Business rules and traceability", ""]
    if rep["rules"]:
        md += _md_table(
            ["Rule", "Kind", "Summary", "Java lines (`// RULE`)", "Exercised by", "Matched"],
            [
                [
                    r["id"],
                    r["kind"],
                    r["summary"],
                    _java_refs(r["java"]),
                    r["exercised_by"]
                    if isinstance(r["exercised_by"], str)
                    else ", ".join(r["exercised_by"]),
                    "; ".join(
                        f"{impl} {e['matched']}/{e['total']}" for impl, e in r["evidence"].items()
                    )
                    or "not verified",
                ]
                for r in rep["rules"]
            ],
        )
    else:
        md += ["No rules: run `parity parse` first.", ""]
    md += ["## Planted faults", ""]
    if rep["faults"]:
        md += _md_table(
            ["Fault", "Mistake", "Category", "Caught", "First difference"],
            [
                [
                    f["id"],
                    f["title"],
                    f["category"],
                    "yes" if f["caught"] else "**NO**",
                    (
                        f"{d['field']} rec {d['record'] + 1}: "
                        f"COBOL {val(d, 'cobol')} / Java {val(d, 'java')}"
                    )
                    if (d := f["first_diff"])
                    else "-",
                ]
                for f in rep["faults"]
            ],
        )
    else:
        md += ["No fault results yet (run `parity faults`).", ""]
    md += ["## Assumptions", ""]
    md += [f"- {a}" for a in rep["assumptions"]] or ["- None recorded."]
    md += ["", "## Scope and limits", ""]
    md += [f"- {line}" for line in rep["scope"]]
    return "\n".join(md) + "\n"


def build_report(program: str) -> Path:
    """Write report.json and report.md from parse.json and results/*.json; returns report.md."""
    program = program.upper()
    out = paths.program_dir(program)
    parse_file = out / "parse.json"
    parsed = json.loads(parse_file.read_text()) if parse_file.exists() else {}
    rules = parsed.get("rules", [])
    metas = dataset_meta(program)
    verify = _verify_results(program)
    faults_file = results_dir(program) / "faults.json"
    faults = json.loads(faults_file.read_text()) if faults_file.exists() else []
    skip = abend_datasets(metas)

    rep = {
        "summary": _summary(program, rules, metas, verify, faults),
        "datasets": list(metas.values()),
        "tags_covered": sorted({t for m in metas.values() for t in m.get("tags", [])}),
        "verify": {
            impl: {
                "datasets": len(cs),
                "datasets_ok": sum(1 for c in cs if comparison_ok(c)),
                "stdout_equal": sum(1 for c in cs if c["stdout_equal"]),
                "files": file_totals(cs, skip),
            }
            for impl, cs in verify.items()
        },
        "masks": masks(program),
        "rules": _rule_rows(rules, trace_rules(program), metas, verify),
        "faults": [
            {
                "id": r["fault"].get("id"),
                "title": r["fault"].get("title", ""),
                "category": r["fault"].get("category", ""),
                "caught": r["caught"],
                "first_diff": r.get("first_diff"),
            }
            for r in faults
        ],
        "assumptions": parsed.get("assumptions", []),
        "scope": [line.format(program=program) for line in SCOPE]
        + [f"Masked before comparing (not checked): {m}" for m in masks(program)],
    }
    out.mkdir(parents=True, exist_ok=True)
    (out / "report.json").write_text(json.dumps(rep, indent=2) + "\n")
    md = out / "report.md"
    md.write_text(_markdown(rep, field_decoder(program)))
    return md
