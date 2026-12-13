"""translate.py against a fake model and a fake verifier: no real model calls, no Java builds."""

from __future__ import annotations

import json
import re
import shutil
import subprocess

import pytest

from parity import gen, paths, report, translate
from parity.model import Comparison, FieldDiff, FileStats, ParityError

PROGRAM = "CBACT04C"

PARSE = {  # a small §8-shaped parse.json
    "program": PROGRAM,
    "files": [
        {"select": "TRANSACT-FILE", "assign": "TRANSACT", "organization": "SEQUENTIAL",
         "access": "SEQUENTIAL", "record_key": None, "alternate_keys": [],
         "status": "TRANFILE-STATUS", "fd_record": "FD-TRANFILE-REC", "length": 350,
         "open_mode": "OUTPUT"},
    ],
    "records": {
        "TRAN-RECORD": [
            {"level": 5, "name": "TRAN-ID", "pic": "X(16)", "usage": "DISPLAY", "offset": 0,
             "length": 16, "kind": "alpha", "int_digits": 0, "scale": 0, "signed": False},
            {"level": 5, "name": "TRAN-AMT", "pic": "S9(09)V99", "usage": "DISPLAY",
             "offset": 132, "length": 11, "kind": "zoned", "int_digits": 9, "scale": 2,
             "signed": True},
        ],
        "END-OF-FILE": [
            {"level": 1, "name": "END-OF-FILE", "pic": "X(01)", "usage": "DISPLAY", "offset": 0,
             "length": 1, "kind": "alpha", "int_digits": 0, "scale": 0, "signed": False,
             "value": "'N'"},
        ],
    },
    "rules": [
        {"id": "R7", "kind": "compute", "paragraph": "1300-COMPUTE-INTEREST", "line": 464,
         "text": "COMPUTE WS-MONTHLY-INT = (TRAN-CAT-BAL * DIS-INT-RATE) / 1200",
         "summary": "Computes the monthly interest", "semantics": "truncated, no ROUNDED"},
        {"id": "R11", "kind": "io", "paragraph": "1300-B-WRITE-TX", "line": 500,
         "text": "WRITE FD-TRANFILE-REC FROM TRAN-RECORD", "summary": "Writes TRAN-RECORD",
         "semantics": "MOVE WS-MONTHLY-INT TO TRAN-AMT"},
    ],
    "assumptions": ["line 614: reads the clock"],
}  # fmt: skip


def java(n: int) -> str:
    """A valid candidate, tagged with the model call that produced it."""
    return (
        "package com.cobolparity.app;\n\npublic final class Cbact04c {\n"
        f"  public static void main(String[] args) {{}} // round {n}\n}}\n"
    )


def answer(n: int = 0) -> str:
    return f"```java\n{java(n)}```\n"


class FakeLLM:
    def __init__(self):
        self.prompts: list[str] = []
        self.answers: list[str] | None = None

    def __call__(self, prompt: str) -> tuple[str, str]:
        self.prompts.append(prompt)
        n = len(self.prompts) - 1
        return (self.answers[n] if self.answers else answer(n)), "fake-model-used"


def cmp(dataset: str, ok: bool = True, **kw) -> Comparison:
    files = {"transact": FileStats(2, 2, 2 if ok else 1)}
    diffs = (
        [] if ok else [FieldDiff("transact", 1, "TRAN-AMT", 132, 11, "0000000195s", "0000000196s")]
    )
    return Comparison(PROGRAM, dataset, "translated", files=files, diffs=diffs, **kw)


@pytest.fixture
def env(tmp_path, monkeypatch):
    monkeypatch.setattr(translate, "CACHE", tmp_path / "cache")
    monkeypatch.setattr(paths, "OUT", tmp_path / "out")
    monkeypatch.setattr(translate, "_parse", lambda program: PARSE)
    monkeypatch.setattr(
        translate, "expanded_source", lambda *a: "        464 |    COMPUTE WS-MONTHLY-INT"
    )
    llm = FakeLLM()
    monkeypatch.setitem(translate.PROVIDERS, "claude", (llm, "fake-model"))
    monkeypatch.setattr(translate, "_verifier", lambda: None)
    return llm


def fake_verifier(monkeypatch, results, compile_errors=()):
    """results: per verify call, a comparison list or an exception to raise (the last repeats);
    compile_errors: per compile call, whether javac fails."""
    calls = {"compile": 0, "verify": 0}
    errors = list(compile_errors)
    paths.dataset_dir(PROGRAM, "edge").mkdir(parents=True, exist_ok=True)

    def compile_candidate(program, impl, source):
        assert impl == "translated" and source.is_file()
        calls["compile"] += 1
        if errors and errors.pop(0):
            raise ParityError("Cbact04c.java:12: error: cannot find symbol Recrod")
        return source.parent / "classes"

    def verify(program, impl="reference", datasets=None):
        assert impl == "translated"
        calls["verify"] += 1
        result = results[min(calls["verify"], len(results)) - 1]
        if isinstance(result, Exception):
            raise result
        return result

    monkeypatch.setattr(translate, "_verifier", lambda: (compile_candidate, verify))
    return calls


def cdir():
    return translate.CACHE / PROGRAM


def entry(prompt: str) -> dict:
    key = translate.cache_key(prompt, "claude", "fake-model")
    return json.loads((cdir() / f"{key}.json").read_text())


def attempts() -> list[str]:
    return sorted(p.name for p in cdir().glob("*.*.json")) if cdir().exists() else []


# ---------------------------------------------------------------- context and prompt


def test_prompt_contains_layouts_rules_api_dialect_and_harness(env):
    prompt = translate.render_prompt(PROGRAM)
    assert "{{" not in prompt
    assert "TRAN-AMT" in prompt and "S9(09)V99" in prompt and "zoned 9.2 signed" in prompt
    assert "**R7**" in prompt and "// RULE <id>" in prompt and "reads the clock" in prompt
    assert "public final class Cbact04c" in prompt and "package com.cobolparity.app;" in prompt
    assert "### public final class CobRecord" in prompt  # generated API reference
    assert "GnuCOBOL 3.2 `-std=ibm` semantics (generic" in prompt  # dialect rules
    assert "`ACCTOUT`" in prompt and "`TCATBALF`" in prompt and "Exit code 0" in prompt
    assert "464 |    COMPUTE WS-MONTHLY-INT" in prompt
    assert str(paths.REPO) not in prompt  # no machine-specific paths: the cache must be portable
    assert "CONTRACTS" not in prompt and "fact " not in prompt


def test_runtime_api_is_generated_with_full_wrapped_signatures():
    api = translate.runtime_api()
    assert (
        "`public void moveZoned(int off, int len, int scale, boolean signed, CobRecord src, "
        "int srcOff, int srcLen, int srcScale, boolean srcSigned)`" in api
    )
    assert "`public static BigDecimal div(BigDecimal dividend, BigDecimal divisor)`" in api
    assert "public static void cee3abd(int abcode, AutoCloseable... open)" in api
    assert "private" not in api.replace("(private", "")  # only public members
    assert "Numeric stores: MOVE rules versus arithmetic rules" in api  # package-info
    assert "{@" not in api and "<p>" not in api


def test_prompt_is_deterministic_and_keyed(env):
    a, b = translate.render_prompt(PROGRAM), translate.render_prompt(PROGRAM)
    assert a == b
    key = translate.cache_key(a, "claude", "m1")
    assert key == translate.cache_key(b, "claude", "m1")
    assert key != translate.cache_key(a, "claude", "m2")
    assert key != translate.cache_key(a + " ", "claude", "m1")


needs_cobc = pytest.mark.skipif(shutil.which("cobc") is None, reason="needs GnuCOBOL")


@needs_cobc
def test_expanded_source_keeps_original_lines_and_drops_paths():
    spec = paths.load_spec(PROGRAM)
    src = translate.expanded_source(
        paths.resolve(spec["source"]), paths.resolve(spec["copybooks"]), spec["cobc_flags"]
    )
    assert "#line" not in src and "#area" not in src and str(paths.REPO) not in src
    line = next(ln for ln in src.splitlines() if ln.lstrip().startswith("194 |"))
    assert line.endswith("|              IF TRANCAT-ACCT-ID NOT= WS-LAST-ACCT-NUM")  # indented
    assert " CVTRA05Y:" in src and "TRAN-AMT" in src  # copybook expanded, labelled


HINTS = ("WS-MONTHLY-INT", "TRAN-AMT must", "333324999.91", "19.536", "last account", '1200")')


@needs_cobc
def test_leakage_guard_real_prompt_has_no_answers_or_hints(tmp_path, monkeypatch):
    """The prompt may show the COBOL and the parser's findings, never the answers: no line of
    the reference Java, no dataset record, no expected value, no program-specific hint."""
    monkeypatch.setattr(paths, "OUT", tmp_path / "out")
    prompt = translate.render_prompt(PROGRAM)
    for rule in ("R1", "R3", "R7", "R11"):
        assert f"**{rule}**" in prompt  # the parser's findings are legitimate context

    # the parts we write (template, harness, dialect, runtime API) carry no program hints; the
    # COBOL listing and the parser's layouts and rules may name fields, never hint phrases
    ctx = translate.build_context(PROGRAM)
    template = (translate.PROMPTS / f"translate-{translate.PROMPT_VERSION}.md").read_text()
    for part in (template, ctx["dialect"], ctx["runtime_api"]):
        for hint in (*HINTS, "CBACT04C", "TRAN-", "ACCT-", "CardDemo", "CONTRACTS"):
            assert hint not in part, hint
    for hint in (*HINTS, "CardDemo", "CONTRACTS"):  # the harness names the spec's records
        assert hint not in ctx["harness"], hint
    for hint in HINTS[1:]:
        assert hint not in prompt, hint

    app = paths.PROTO / "java/app/src/main"
    for f in app.rglob("*.java"):
        for line in f.read_text().splitlines():
            s = line.strip()
            if len(s) >= 25 and not s.startswith(("package ", "import ", "*", "/*", "//")):
                assert s not in prompt, f"{f.name}: {s}"

    for d in gen.generate(PROGRAM, count=3, seed=1):
        for txt in d.glob("*.txt"):
            for line in txt.read_text(encoding="latin-1").splitlines():
                if line.strip():
                    assert line.rstrip() not in prompt, f"{d.name}/{txt.name}: {line}"
        values: list[str] = []

        def walk(v, out=values):
            if isinstance(v, dict):
                for x in v.values():
                    walk(x)
            elif isinstance(v, list):
                for x in v:
                    walk(x)
            elif isinstance(v, str) and len(v) >= 5:
                out.append(v)

        walk(json.loads((d / "meta.json").read_text()).get("expected", {}))
        for v in values:  # as a whole token: "-0.00" inside a generic "-0.001" is no leak
            assert not re.search(rf"(?<![\w.-]){re.escape(v)}(?![\w.])", prompt), v


# ---------------------------------------------------------------- code block extraction


def test_extract_single_block():
    code = translate.extract_java("Sure!\n" + answer(), "com.cobolparity.app", "Cbact04c")
    assert code == java(0)


@pytest.mark.parametrize(
    "text, msg",
    [
        ("no code here", "no fenced code block"),
        (answer() + "\n```java\nclass Helper {}\n```\n", "2 code blocks"),
        (answer().replace("Cbact04c", "Interest"), "public class Cbact04c"),
        (answer().replace("com.cobolparity.app", "com.example"), "package com.cobolparity.app"),
    ],
)
def test_extract_rejects(text, msg):
    with pytest.raises(ParityError, match=msg):
        translate.extract_java(text, "com.cobolparity.app", "Cbact04c")


# ---------------------------------------------------------------- cache


def test_unverified_entry_is_never_replayed(env):
    t = translate.translate(PROGRAM)  # no verifier: unverified
    assert not t.cached and t.provider == "claude" and t.model == "fake-model-used"
    assert t.note == "live: not verified (verifier not installed)"
    assert t.source == paths.program_dir(PROGRAM) / "impl/translated/Cbact04c.java"
    assert t.source.read_text() == java(0)
    meta = entry(env.prompts[0])
    assert meta["provider"] == "claude" and meta["model"] == "fake-model"
    assert meta["equivalent"] is None and meta["verified"] == "unavailable"
    key = meta["key"]
    assert (cdir() / f"{key}.prompt.md").read_text() == env.prompts[0]  # auditable
    assert not (cdir() / "latest.json").exists()

    translate.translate(PROGRAM)
    assert len(env.prompts) == 2  # not a hit: only verified entries replay
    with pytest.raises(ParityError, match="no verified cached translation"):
        translate.translate(PROGRAM, provider="cache")


def test_verified_exact_hit_replays(env, monkeypatch):
    fake_verifier(monkeypatch, [[cmp("edge")]])
    translate.translate(PROGRAM)
    t = translate.translate(PROGRAM)
    assert t.cached and t.provider == "claude" and len(env.prompts) == 1
    assert t.note == "exact cache hit (verified for this prompt)"
    assert translate.translate(PROGRAM, provider="cache").cached
    translate.translate(PROGRAM, use_cache=False)
    assert len(env.prompts) == 2  # --no-cache always goes live


def test_unverified_exact_falls_back_to_verified_latest(env, monkeypatch):
    fake_verifier(monkeypatch, [[cmp("edge")]])
    translate.translate(PROGRAM)  # verified under prompt A
    monkeypatch.setattr(translate, "expanded_source", lambda *a: "  1 | CHANGED")
    monkeypatch.setattr(translate, "_verifier", lambda: None)
    t = translate.translate(PROGRAM)  # no entry for prompt B: A's verified one replays
    assert t.cached and len(env.prompts) == 1
    translate.translate(PROGRAM, use_cache=False)  # an unverified entry under prompt B
    assert len(env.prompts) == 2
    t = translate.translate(PROGRAM)  # B's exact entry is unverified: replay A's
    assert t.cached and len(env.prompts) == 2 and t.source.read_text() == java(0)
    assert t.note == "fallback to last verified translation (prompt changed since)"
    # replay needs neither the parser nor cobc
    monkeypatch.setattr(translate, "_parse", lambda p: (_ for _ in ()).throw(ParityError("x")))
    assert translate.translate(PROGRAM, provider="cache").cached


def test_unverified_exact_without_latest_goes_live(env, monkeypatch):
    fake_verifier(monkeypatch, [[cmp("edge", ok=False)]])
    translate.translate(PROGRAM, max_rounds=0)
    translate.translate(PROGRAM, max_rounds=0)
    assert len(env.prompts) == 2


def test_latest_requires_full_equivalence(env, monkeypatch):
    fake_verifier(monkeypatch, [[cmp("edge", ok=False), cmp("seed-001")]])
    translate.translate(PROGRAM, max_rounds=0)
    assert not (cdir() / "latest.json").exists()
    fake_verifier(monkeypatch, [[]])  # zero comparisons is never equivalent
    translate.translate(PROGRAM, max_rounds=0)
    assert not (cdir() / "latest.json").exists()


def test_latest_needs_provider_and_model(env, monkeypatch):
    fake_verifier(monkeypatch, [[cmp("edge")]])
    monkeypatch.setitem(translate.PROVIDERS, "claude", (env, ""))  # no model recorded
    translate.translate(PROGRAM)
    assert not (cdir() / "latest.json").exists()


def test_latest_pointing_at_an_unverified_entry_is_ignored(env, monkeypatch):
    translate.translate(PROGRAM)  # unverified
    (cdir() / "latest.json").write_text(json.dumps({"key": entry(env.prompts[0])["key"]}))
    monkeypatch.setattr(translate, "expanded_source", lambda *a: "  1 | CHANGED")
    with pytest.raises(ParityError, match="no verified cached translation"):
        translate.translate(PROGRAM, provider="cache")


def test_failed_rerun_never_replaces_the_verified_entry_and_history_is_kept(env, monkeypatch):
    fake_verifier(monkeypatch, [[cmp("edge")]])
    translate.translate(PROGRAM)  # verified: java(0)
    fake_verifier(monkeypatch, [[cmp("edge", ok=False)]])
    t = translate.translate(PROGRAM, use_cache=False, max_rounds=1)  # java(1), java(2) fail
    assert t.note == "live: NOT equivalent after 1 repair round"
    assert translate.translate(PROGRAM).source.read_text() == java(0)
    meta = entry(env.prompts[0])
    assert [h["equivalent"] for h in meta["history"]] == [True, False]
    assert len(attempts()) == 2  # the failed attempt is kept, not overwritten

    fake_verifier(monkeypatch, [[cmp("edge")]])
    translate.translate(PROGRAM, use_cache=False)  # java(3) verified: becomes the entry
    assert translate.translate(PROGRAM).source.read_text() == java(3)
    assert [h["equivalent"] for h in entry(env.prompts[0])["history"]] == [True, False, True]
    assert len(attempts()) == 3


def test_changed_source_drops_the_stale_verdict(env):
    stale = report.results_dir(PROGRAM) / "verify-translated.json"
    stale.parent.mkdir(parents=True)
    stale.write_text("[]")
    translate.translate(PROGRAM)
    assert not stale.exists()
    stale.write_text("[]")
    translate._write_out(PROGRAM, java(0))  # same source: the verdict still stands
    assert stale.exists()


def test_unknown_provider(env):
    with pytest.raises(ParityError, match="unknown provider"):
        translate.translate(PROGRAM, provider="gpt")


# ---------------------------------------------------------------- repair loop


def test_repair_stops_on_success(env, monkeypatch):
    calls = fake_verifier(monkeypatch, [[cmp("edge", ok=False)], [cmp("edge")]])
    t = translate.translate(PROGRAM, max_rounds=3)
    assert len(env.prompts) == 2 and calls == {"compile": 2, "verify": 2}
    assert t.source.read_text() == java(1) and t.note == "live: equivalent after 1 repair round"
    meta = entry(env.prompts[0])
    assert [r["datasets_ok"] for r in meta["rounds"]] == [0, 1]
    assert meta["rounds"][0]["first_diff"]["field"] == "TRAN-AMT"
    assert meta["equivalent"] is True
    assert (cdir() / f"{meta['key']}.java").read_text() == java(1)


def test_repair_feeds_compile_errors_back(env, monkeypatch):
    fake_verifier(monkeypatch, [[cmp("edge")]], compile_errors=[True])
    translate.translate(PROGRAM)
    assert len(env.prompts) == 2
    second = env.prompts[1]
    assert second.startswith(env.prompts[0])  # stateless: the full task again
    assert "does not compile" in second and "cannot find symbol Recrod" in second
    assert java(0) in second  # the previous attempt


def test_repair_feeds_field_diffs_back(env, monkeypatch):
    run = paths.run_dir(PROGRAM, "abend-x", "java:translated")
    run.mkdir(parents=True)
    (run / "stderr.txt").write_text("Exception in main\n  at Cbact04c.p1300(Cbact04c.java:9)\n")
    bad = [cmp("edge", ok=False), cmp("seed-001"), cmp("abend-x", rc_cobol=16, rc_java=1)]
    fake_verifier(monkeypatch, [bad, [cmp("edge")]])
    translate.translate(PROGRAM)
    fb = env.prompts[1].split("## Repair round")[1]
    assert "1 of 3 datasets match" in fb
    assert "field TRAN-AMT (offset 132, length 11)" in fb
    assert "COBOL `0000000195s` vs Java `0000000196s`" in fb and "(rules R11)" in fb
    assert "exit code: COBOL 16, Java 1" in fb and "Cbact04c.java:9" in fb
    assert "seed-001" not in fb  # matching datasets not described
    assert "tags" not in fb  # dataset tags name the test cases: not sent


def test_repair_respects_max_rounds(env, monkeypatch):
    calls = fake_verifier(monkeypatch, [[cmp("edge", ok=False)]])
    translate.translate(PROGRAM, max_rounds=2)
    assert len(env.prompts) == 3 and calls["verify"] == 3  # first try + 2 repairs
    meta = entry(env.prompts[0])
    assert len(meta["rounds"]) == 3 and meta["equivalent"] is False
    assert not (cdir() / "latest.json").exists()
    assert "Repair round 2" in env.prompts[2]


def test_verifier_failure_is_fed_back_truncated(env, monkeypatch):
    long = "java translated timed out after 60s on edge\n" + "\n".join(f"l{i}" for i in range(99))
    fake_verifier(monkeypatch, [ParityError(long), [cmp("edge")]])
    translate.translate(PROGRAM)
    fb = env.prompts[1].split("## Repair round")[1]
    assert "timed out after 60s" in fb and "l18" in fb and "l50" not in fb


def test_malformed_first_answer_is_kept_and_repaired(env, monkeypatch):
    env.answers = ["Sorry, here is an outline only.", answer(1)]
    fake_verifier(monkeypatch, [[cmp("edge")]])
    t = translate.translate(PROGRAM)
    assert t.source.read_text() == java(1)
    fb = env.prompts[1].split("## Repair round")[1]
    assert "Your answer was rejected:** model answer has no fenced code block" in fb
    assert "Sorry, here is an outline only." in fb  # the previous answer, shown back
    answers = list(cdir().glob("*.answer.md"))
    assert [a.read_text() for a in answers] == ["Sorry, here is an outline only."]
    assert "answer_error" in entry(env.prompts[0])["rounds"][0]


def test_malformed_answer_without_repair_is_saved_then_raises(env):
    env.answers = ["no code"]
    with pytest.raises(ParityError, match="no valid Java"):
        translate.translate(PROGRAM)
    assert len(list(cdir().glob("*.answer.md"))) == 1


def test_malformed_repair_answer_keeps_the_last_source(env, monkeypatch):
    env.answers = [answer(0), "I could not do it.", answer(2)]
    fake_verifier(monkeypatch, [[cmp("edge", ok=False)], [cmp("edge")]])
    t = translate.translate(PROGRAM)
    assert java(0) in env.prompts[2] and "rejected" in env.prompts[2]
    assert t.source.read_text() == java(2)


def test_repair_needs_datasets_before_any_model_call(env, monkeypatch):
    fake_verifier(monkeypatch, [[cmp("edge")]])
    shutil.rmtree(paths.program_dir(PROGRAM) / "datasets")
    with pytest.raises(ParityError, match="parity gen"):
        translate.translate(PROGRAM)
    assert env.prompts == []


def test_repair_disabled(env, monkeypatch):
    calls = fake_verifier(monkeypatch, [[cmp("edge", ok=False)]])
    t = translate.translate(PROGRAM, repair=False)
    assert len(env.prompts) == 1 and calls["compile"] == 0 and t.note == "live: not verified"


# ---------------------------------------------------------------- the claude provider


def completed(stdout: str, rc: int = 0) -> subprocess.CompletedProcess:
    return subprocess.CompletedProcess([], rc, stdout=stdout, stderr="boom" if rc else "")


def test_claude_call_parses_json_and_records_the_model(monkeypatch):
    seen = {}

    def run(cmd, **kw):
        seen.update(cmd=cmd, **kw)
        usage = {"claude-haiku-x": {"outputTokens": 20}, "claude-opus-x": {"outputTokens": 900}}
        return completed(json.dumps({"is_error": False, "result": "TEXT", "modelUsage": usage}))

    monkeypatch.setattr(translate.subprocess, "run", run)
    assert translate._call_claude("PROMPT") == ("TEXT", "claude-opus-x")
    assert seen["input"] == "PROMPT" and seen["timeout"] == translate.CLAUDE_TIMEOUT
    cmd = seen["cmd"]
    assert cmd[:2] == ["claude", "-p"] and cmd[cmd.index("--model") + 1] == translate.CLAUDE_MODEL
    assert cmd[cmd.index("--tools") + 1] == "" and "--safe-mode" in cmd


@pytest.mark.parametrize(
    "outcome, msg",
    [
        (subprocess.TimeoutExpired("claude", 600), "timed out"),
        (FileNotFoundError(), "not found"),
        (completed("", rc=1), "claude failed"),
        (completed("not json"), "no JSON"),
        (completed(json.dumps({"is_error": True, "result": "rate limited"})), "rate limited"),
    ],
)
def test_claude_call_failures_are_parity_errors(monkeypatch, outcome, msg):
    def run(cmd, **kw):
        if isinstance(outcome, BaseException):
            raise outcome
        return outcome

    monkeypatch.setattr(translate.subprocess, "run", run)
    with pytest.raises(ParityError, match=msg):
        translate._call_claude("PROMPT")


def test_timeout_during_translate_is_a_parity_error(env, monkeypatch):
    def slow(prompt):
        raise ParityError("claude timed out after 600s")

    monkeypatch.setitem(translate.PROVIDERS, "claude", (slow, "fake-model"))
    with pytest.raises(ParityError, match="timed out"):
        translate.translate(PROGRAM)
    assert list(cdir().glob("*.java")) == []
