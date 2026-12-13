"""translate.py against a fake model and a fake verifier: no real model calls, no Java builds."""

from __future__ import annotations

import json
import shutil
import subprocess

import pytest

from parity import paths, translate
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
    def __init__(self, answers=None):
        self.prompts: list[str] = []
        self.answers = answers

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
    """results: list (per verify call) of comparison lists; compile_errors: per compile call."""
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


def cache_files(name: str = "") -> list[str]:
    d = translate.CACHE / PROGRAM
    return sorted(p.name for p in d.glob(f"*{name}")) if d.exists() else []


# ---------------------------------------------------------------- context and prompt


def test_prompt_contains_layouts_rules_api_and_contract(env):
    prompt = translate.render_prompt(PROGRAM)
    assert "{{" not in prompt
    assert "TRAN-AMT" in prompt and "S9(09)V99" in prompt and "zoned 9.2 signed" in prompt
    assert "**R7**" in prompt and "// RULE <id>" in prompt and "reads the clock" in prompt
    assert "public final class Cbact04c" in prompt and "package com.cobolparity.app;" in prompt
    assert "### public final class CobRecord" in prompt  # generated API reference
    assert "Last-account quirk" in prompt  # §2 facts
    assert "`ACCTOUT`" in prompt and "`TCATBALF`" in prompt  # harness from the spec
    assert "Runtime library (B), minimum API" not in prompt  # stale §7 bullets left out
    assert "464 |    COMPUTE WS-MONTHLY-INT" in prompt
    assert str(paths.REPO) not in prompt  # no machine-specific paths: the cache must be portable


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


@pytest.mark.skipif(shutil.which("cobc") is None, reason="needs GnuCOBOL")
def test_expanded_source_keeps_original_lines_and_drops_paths():
    spec = paths.load_spec(PROGRAM)
    src = translate.expanded_source(
        paths.resolve(spec["source"]), paths.resolve(spec["copybooks"]), spec["cobc_flags"]
    )
    assert "#line" not in src and "#area" not in src and str(paths.REPO) not in src
    line = next(ln for ln in src.splitlines() if ln.lstrip().startswith("194 |"))
    assert line.endswith("|              IF TRANCAT-ACCT-ID NOT= WS-LAST-ACCT-NUM")  # indented
    assert " CVTRA05Y:" in src and "TRAN-AMT" in src  # copybook expanded, labelled


@pytest.mark.skipif(shutil.which("cobc") is None, reason="needs GnuCOBOL")
def test_real_prompt_from_the_real_parser(tmp_path, monkeypatch):
    monkeypatch.setattr(paths, "OUT", tmp_path / "out")
    prompt = translate.render_prompt(PROGRAM)
    for rule in ("R1", "R3", "R7", "R11"):
        assert f"**{rule}**" in prompt
    assert "ACCT-CURR-BAL" in prompt and "{{" not in prompt and str(paths.REPO) not in prompt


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


def test_miss_then_hit_replays_without_calling_the_model(env):
    t = translate.translate(PROGRAM)
    assert not t.cached and t.provider == "claude" and t.model == "fake-model-used"
    assert t.source == paths.program_dir(PROGRAM) / "impl/translated/Cbact04c.java"
    assert t.source.read_text() == java(0)
    assert len(env.prompts) == 1
    key = translate.cache_key(env.prompts[0], "claude", "fake-model")
    meta = json.loads((translate.CACHE / PROGRAM / f"{key}.json").read_text())
    assert meta["provider"] == "claude" and meta["model"] == "fake-model"
    assert meta["verified"].startswith("unavailable") and meta["equivalent"] is None
    assert not (translate.CACHE / PROGRAM / "latest.json").exists()

    t.source.unlink()
    again = translate.translate(PROGRAM)
    assert again.cached and again.provider == "claude" and again.source.read_text() == java(0)
    assert len(env.prompts) == 1  # replayed

    translate.translate(PROGRAM, use_cache=False)
    assert len(env.prompts) == 2  # --no-cache always goes live


def test_cache_provider_replays_or_fails(env, monkeypatch):
    with pytest.raises(ParityError, match="no cached translation"):
        translate.translate(PROGRAM, provider="cache")
    translate.translate(PROGRAM)
    t = translate.translate(PROGRAM, provider="cache")
    assert t.cached and t.provider == "claude" and len(env.prompts) == 1


def test_unknown_provider(env):
    with pytest.raises(ParityError, match="unknown provider"):
        translate.translate(PROGRAM, provider="gpt")


def test_latest_only_on_full_equivalence_and_replays_after_prompt_change(env, monkeypatch):
    fake_verifier(monkeypatch, [[cmp("edge", ok=False), cmp("seed-001")]])
    translate.translate(PROGRAM, max_rounds=0)
    assert "latest.json" not in cache_files()

    fake_verifier(monkeypatch, [[cmp("edge"), cmp("seed-001")]])
    translate.translate(PROGRAM, use_cache=False)
    latest = json.loads((translate.CACHE / PROGRAM / "latest.json").read_text())
    good = json.loads((translate.CACHE / PROGRAM / f"{latest['key']}.json").read_text())
    assert good["equivalent"] is True and good["rounds"][-1]["datasets_ok"] == 2

    # the prompt changes (new parser output): no exact entry, latest.json replays; no model call
    monkeypatch.setattr(translate, "expanded_source", lambda *a: "  1 | CHANGED")
    calls = len(env.prompts)
    t = translate.translate(PROGRAM)
    assert t.cached and len(env.prompts) == calls
    # and replay works with no parser at all
    monkeypatch.setattr(translate, "_parse", lambda p: (_ for _ in ()).throw(ParityError("x")))
    assert translate.translate(PROGRAM, provider="cache").cached


def test_zero_comparisons_is_never_equivalent(env, monkeypatch):
    fake_verifier(monkeypatch, [[]])
    translate.translate(PROGRAM, max_rounds=0)
    assert "latest.json" not in cache_files()


# ---------------------------------------------------------------- repair loop


def test_repair_stops_on_success(env, monkeypatch):
    calls = fake_verifier(monkeypatch, [[cmp("edge", ok=False)], [cmp("edge")]])
    t = translate.translate(PROGRAM, max_rounds=3)
    assert len(env.prompts) == 2 and calls == {"compile": 2, "verify": 2}
    assert t.source.read_text() == java(1)  # the repaired source is the result
    key = translate.cache_key(env.prompts[0], "claude", "fake-model")
    meta = json.loads((translate.CACHE / PROGRAM / f"{key}.json").read_text())
    assert [r["datasets_ok"] for r in meta["rounds"]] == [0, 1]
    assert meta["rounds"][0]["first_diff"]["field"] == "TRAN-AMT"
    assert meta["equivalent"] is True
    assert (translate.CACHE / PROGRAM / f"{key}.java").read_text() == java(1)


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
    fb = env.prompts[1]
    assert "1 of 3 datasets match" in fb
    assert "field TRAN-AMT (offset 132, length 11)" in fb
    assert "COBOL `0000000195s` vs Java `0000000196s`" in fb and "(rules R11)" in fb
    assert "exit code: COBOL 16, Java 1" in fb and "Cbact04c.java:9" in fb
    assert "seed-001" not in fb.split("## Repair round")[1]  # matching datasets not described


def test_repair_respects_max_rounds(env, monkeypatch):
    calls = fake_verifier(monkeypatch, [[cmp("edge", ok=False)]])
    translate.translate(PROGRAM, max_rounds=2)
    assert len(env.prompts) == 3 and calls["verify"] == 3  # first try + 2 repairs
    key = translate.cache_key(env.prompts[0], "claude", "fake-model")
    meta = json.loads((translate.CACHE / PROGRAM / f"{key}.json").read_text())
    assert len(meta["rounds"]) == 3 and meta["equivalent"] is False
    assert "latest.json" not in cache_files()
    assert "Repair round 2" in env.prompts[2]


def test_failed_live_rerun_never_replaces_the_verified_entry(env, monkeypatch):
    fake_verifier(monkeypatch, [[cmp("edge")]])
    translate.translate(PROGRAM)  # verified: java(0)
    fake_verifier(monkeypatch, [[cmp("edge", ok=False)]])
    translate.translate(PROGRAM, use_cache=False, max_rounds=1)  # java(1), java(2): both fail
    t = translate.translate(PROGRAM)
    assert t.cached and t.source.read_text() == java(0)
    assert len(cache_files(".java")) == 2  # the verified entry plus the failed attempt

    fake_verifier(monkeypatch, [[cmp("edge")]])
    translate.translate(PROGRAM, use_cache=False)  # java(3) verified: promoted over java(0)
    assert translate.translate(PROGRAM).source.read_text() == java(3)
    assert len(cache_files(".java")) == 2


def test_latest_pointing_at_an_unverified_entry_is_ignored(env, monkeypatch):
    translate.translate(PROGRAM)  # unverified (no verifier)
    key = cache_files(".java")[0].removesuffix(".java")
    (translate.CACHE / PROGRAM / "latest.json").write_text(json.dumps({"key": key}))
    monkeypatch.setattr(translate, "expanded_source", lambda *a: "  1 | CHANGED")
    with pytest.raises(ParityError, match="no cached translation"):
        translate.translate(PROGRAM, provider="cache")


def test_verifier_failure_and_malformed_answer_are_fed_back(env, monkeypatch):
    env.answers = [answer(0), "I could not do it.", answer(2)]
    hang = ParityError("java translated timed out after 60s on edge")
    fake_verifier(monkeypatch, [hang, [cmp("edge", ok=False)], [cmp("edge")]])
    t = translate.translate(PROGRAM)
    assert "timed out after 60s" in env.prompts[1]
    assert "Your last answer was rejected (model answer has no fenced code block)" in env.prompts[2]
    assert java(0) in env.prompts[2]  # the malformed answer kept the previous source
    assert t.source.read_text() == java(2)
    key = translate.cache_key(env.prompts[0], "claude", "fake-model")
    rounds = json.loads((translate.CACHE / PROGRAM / f"{key}.json").read_text())["rounds"]
    assert [r["round"] for r in rounds] == [0, 1, 2] and "answer_error" in rounds[1]


def test_repair_needs_datasets(env, monkeypatch):
    fake_verifier(monkeypatch, [[cmp("edge")]])
    shutil.rmtree(paths.program_dir(PROGRAM) / "datasets")
    with pytest.raises(ParityError, match="parity gen"):
        translate.translate(PROGRAM)
    assert len(cache_files(".java")) == 1  # the paid generation is kept


def test_repair_disabled(env, monkeypatch):
    calls = fake_verifier(monkeypatch, [[cmp("edge", ok=False)]])
    translate.translate(PROGRAM, repair=False)
    assert len(env.prompts) == 1 and calls["compile"] == 0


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
    assert cmd[cmd.index("--tools") + 1] == ""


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
    assert cache_files(".java") == []
