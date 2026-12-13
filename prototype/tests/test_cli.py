"""CLI tests against fake package modules (CONTRACTS §6 signatures), never the real ones."""

from __future__ import annotations

import json
import shutil
import sys
import types
from dataclasses import dataclass
from pathlib import Path

import pytest

from parity import cli, paths
from parity.model import (
    Comparison,
    Fault,
    FaultResult,
    FieldDiff,
    FileStats,
    ParityError,
    RunResult,
    Translation,
)

PROGRAM = "CBACT04C"
REAL_PROTO = paths.PROTO


@dataclass
class Field:
    name: str
    offset: int
    length: int
    kind: str
    int_digits: int
    scale: int
    signed: bool


PARSED = {
    "program": PROGRAM,
    "source": "spike/carddemo/app/cbl/CBACT04C.cbl",
    "lines": 652,
    "files": [
        {
            "select": "TCATBAL-FILE",
            "organization": "INDEXED",
            "access": "SEQUENTIAL",
            "record_key": "FD-TRAN-CAT-KEY",
            "alternate_keys": [],
            "open_mode": "INPUT",
        }
    ],
    "records": {"TRAN-CAT-BAL-RECORD": [{"name": "TRANCAT-ACCT-ID", "offset": 0, "length": 11}]},
    "paragraphs": [{"name": "1300-COMPUTE-INTEREST", "statements": [{"verb": "COMPUTE"}]}],
    "rules": [
        {"id": "R1", "kind": "compute", "paragraph": "1300-COMPUTE-INTEREST", "summary": "i = b*r"},
        {"id": "R6", "kind": "quirk", "paragraph": "MAIN", "summary": "last account not updated"},
    ],
    "assumptions": ["PARM-DATE is fixed"],
}
TRAN_AMT = FieldDiff("transact", 2, "TRAN-AMT", 94, 11, "0000000195s", "0000000195t")


class World:
    """Fake modules plus a temp prototype tree.

    `bad` datasets come back with a field diff, `java_rc` sets the Java exit code per dataset,
    `cache_hit` decides what the fake translate reports."""

    def __init__(self, root: Path, monkeypatch: pytest.MonkeyPatch):
        self.root, self.mp, self.bad, self.calls = root, monkeypatch, set(), []
        self.java_rc: dict[str, int] = {}
        self.cache_hit = True
        self.faults = [
            FaultResult(Fault("F1", "ROUNDED added", "rounding"), True, TRAN_AMT),
            FaultResult(Fault("F2", "last account fixed", "quirk-fixed"), True, None, "rc 0 vs 16"),
        ]
        self.install()

    def module(self, name: str, **funcs) -> None:
        if name == "compare":  # the CLI runs COBOL through compare.run_cobol (dataset guard)
            funcs.setdefault(
                "run_cobol", lambda program, ds: sys.modules["parity.cobol"].run(program, ds)
            )
        self.mp.setitem(sys.modules, f"parity.{name}", types.SimpleNamespace(**funcs))

    def make_datasets(self, names: dict[str, list[str]]) -> list[Path]:
        dirs = []
        for name, tags in names.items():
            d = paths.dataset_dir(PROGRAM, name)
            d.mkdir(parents=True, exist_ok=True)
            meta = {"name": name, "tags": tags, "records": {"tcatbal": 3, "acctdata": 2}}
            (d / "meta.json").write_text(json.dumps(meta))
            dirs.append(d)
        return dirs

    def run_result(self, dataset: str, side: str, rc: int = 0) -> RunResult:
        d = self.root / "runs" / dataset / side
        return RunResult(PROGRAM, dataset, side, rc, 0.1, d, {}, d / "stdout.txt")

    def compare(self, program, cob, jav) -> Comparison:
        files = {"transact": FileStats(3, 3, 3), "acct.out": FileStats(2, 2, 2)}
        diffs = []
        if cob.dataset in self.bad:
            files["transact"] = FileStats(3, 3, 2)
            diffs = [TRAN_AMT]
        return Comparison(program, cob.dataset, jav.side.split(":")[1], files, True, diffs=diffs)

    def translate(self, program, provider="claude", use_cache=True) -> Translation:
        """Contract: always writes out/<P>/impl/translated/<Class>.java."""
        self.calls.append(("translate", use_cache))
        src = paths.program_dir(program) / "impl" / "translated" / "Cbact04c.java"
        src.parent.mkdir(parents=True, exist_ok=True)
        src.write_text("class Cbact04c {\n  // RULE R1\n  // RULE R6\n}\n")
        hit = use_cache and self.cache_hit
        return Translation(src, hit, 0.2, "cache" if hit else provider, "claude-test")

    def install(self) -> None:
        def parse(program):
            out = paths.program_dir(program)
            out.mkdir(parents=True, exist_ok=True)
            (out / "parse.json").write_text(json.dumps(PARSED))
            return PARSED

        def generate(program, count=20, seed=1):
            names = {"edge": ["last-account", "trunc-boundary"]}
            names |= {f"seed-{i:03d}": [] for i in range(seed, seed + count)}
            return self.make_datasets(names)

        def java_run(program, dataset, impl="reference"):
            return self.run_result(dataset, f"java:{impl}", self.java_rc.get(dataset, 0))

        self.module("parse", parse=parse)
        self.module("gen", generate=generate)
        self.module(
            "cobol",
            build=lambda program: self.root / "bin",
            run=lambda program, dataset: self.run_result(dataset, "cobol"),
        )
        self.module(
            "javarun",
            build=lambda: self.root / "runtime.jar",
            compile_candidate=lambda program, impl, source: self.calls.append(("compile", impl)),
            run=java_run,
        )
        self.module("compare", compare=self.compare)
        self.module("translate", translate=self.translate)
        self.module(
            "faults",
            run_faults=lambda program: self.faults,
            apply=lambda program, fault_id: self.calls.append(("apply", fault_id)),
        )
        layout = [Field("TRAN-AMT", 94, 11, "zoned", 9, 2, True)]
        self.module("layout", record_layout=lambda program, file: layout)


@pytest.fixture
def world(tmp_path, monkeypatch, capsys):
    proto = tmp_path / "proto"
    shutil.copytree(REAL_PROTO / "programs", proto / "programs")
    monkeypatch.setattr(paths, "PROTO", proto)
    monkeypatch.setattr(paths, "OUT", proto / "out")
    paths.load_spec.cache_clear()
    for var in ("NO_COLOR", "FORCE_COLOR", "TTY_COMPATIBLE"):
        monkeypatch.delenv(var, raising=False)
    monkeypatch.setenv("COLUMNS", "100")
    w = World(tmp_path, monkeypatch)
    yield w
    paths.load_spec.cache_clear()


def run(capsys, *argv: str) -> tuple[int, str, str]:
    code = cli.main(list(argv))
    out, err = capsys.readouterr()
    return code, out, err


def summary() -> dict:
    return json.loads((paths.program_dir(PROGRAM) / "report.json").read_text())["summary"]


# ---------------------------------------------------------------- happy paths


def test_parse(world, capsys):
    code, out, _ = run(capsys, "parse", "cbact04c")
    assert code == 0
    for text in ("TCATBAL-FILE", "FD-TRAN-CAT-KEY", "TRAN-CAT-BAL-RECORD", "Business rules"):
        assert text in out
    assert "last account not updated" in out
    assert "out/CBACT04C/parse.json" in out


def test_gen(world, capsys):
    code, out, _ = run(capsys, "gen", PROGRAM, "--count", "2", "--seed", "7")
    assert code == 0
    assert "edge" in out and "last-account" in out and "seed-008" in out
    assert "3 datasets" in out


def test_translate_cache_states(world, capsys):
    code, out, _ = run(capsys, "translate", PROGRAM)
    assert code == 0
    assert "out/CBACT04C/impl/translated/Cbact04c.java" in out
    assert "hit" in out and "// RULE tags" in out and "claude-test" in out
    world.cache_hit = False
    assert "miss" in run(capsys, "translate", PROGRAM)[1]
    assert "bypassed" in run(capsys, "translate", PROGRAM, "--no-cache")[1]
    assert world.calls[-1] == ("translate", False)


def test_verify_all_match(world, capsys):
    world.make_datasets({"edge": ["last-account"], "seed-001": []})
    code, out, _ = run(capsys, "verify", PROGRAM)
    assert code == 0
    assert "edge" in out and "seed-001" in out and "match" in out
    assert "EQUIVALENT · reference" in out and "NOT EQUIVALENT" not in out
    assert "masked: transact bytes 278-329" in out
    assert "(wall-clock timestamps masked)" in out
    saved = json.loads((paths.program_dir(PROGRAM) / "results/verify-reference.json").read_text())
    assert [c["dataset"] for c in saved] == ["edge", "seed-001"]
    assert saved[0]["rc_cobol"] == saved[0]["rc_java"] == 0


def test_verify_mismatch_shows_field_diff(world, capsys):
    world.make_datasets({"edge": [], "seed-001": []})
    world.bad = {"edge"}
    code, out, _ = run(capsys, "verify", PROGRAM)
    assert code == 1
    assert "NOT EQUIVALENT" in out and "1 of 2 datasets differ" in out
    assert "TRAN-AMT" in out
    assert "-19.53" in out and "-19.54" in out  # decoded through the layout
    assert "0000000195s" in out  # raw bytes underneath
    assert "edge · 1 field difference" in out


def test_verify_rc_mismatch(world, capsys):
    world.make_datasets({"edge": [], "seed-001": []})
    world.java_rc = {"seed-001": 16}
    code, out, _ = run(capsys, "verify", PROGRAM)
    assert code == 1
    assert "rc 0 vs 16" in out and "exit code: COBOL 0, Java 16" in out
    assert "NOT EQUIVALENT" in out
    saved = json.loads((paths.program_dir(PROGRAM) / "results/verify-reference.json").read_text())
    assert (saved[1]["rc_cobol"], saved[1]["rc_java"]) == (0, 16)


def test_verify_diff_panel_is_limited(world, capsys):
    world.make_datasets({"edge": []})
    world.bad = {"edge"}
    original = world.compare

    def many(program, cob, jav):
        c = original(program, cob, jav)
        c.diffs = [TRAN_AMT] * 20
        return c

    world.module("compare", compare=many)
    code, out, _ = run(capsys, "verify", PROGRAM)
    assert code == 1
    assert "and 12 more field differences" in out


def test_verify_long_values_clip_around_the_difference(world, capsys):
    world.make_datasets({"edge": []})
    world.bad = {"edge"}
    original = world.compare
    cobol = "Int. for a/c 00000000001" + "\x00" * 20 + "A" * 40 + "X"
    java = cobol[:-1] + "Y"

    def long_alpha(program, cob, jav):
        c = original(program, cob, jav)
        c.diffs = [FieldDiff("transact", 0, "TRAN-DESC", 1, 100, cobol, java)]
        return c

    world.module("compare", compare=long_alpha)
    code, out, _ = run(capsys, "verify", PROGRAM)
    assert code == 1
    assert "AAAX'" in out and "AAAY'" in out


def test_verify_stdout_and_record_count_mismatch(world, capsys):
    world.make_datasets({"edge": [], "seed-001": []})
    original = world.compare

    def no_field_diffs(program, cob, jav):
        c = original(program, cob, jav)
        if cob.dataset == "edge":
            c.stdout_equal = False
        else:
            c.files["acct.out"] = FileStats(2, 1, 1)
        return c

    world.module("compare", compare=no_field_diffs)
    code, out, _ = run(capsys, "verify", PROGRAM)
    assert code == 1
    assert "stdout differs" in out and "record count" in out
    assert "acct.out: COBOL wrote 2 records, Java wrote 1" in out
    assert "Offset" not in out  # no empty field table when there are no field diffs


def test_verify_zero_records_is_not_green(world, capsys):
    world.make_datasets({"empty": ["empty-input"]})
    world.module(
        "compare",
        compare=lambda program, cob, jav: Comparison(program, cob.dataset, "reference", {}),
    )
    code, out, _ = run(capsys, "verify", PROGRAM)
    assert code == 0  # nothing differs ...
    assert "NO RECORDS COMPARED" in out and "✓  EQUIVALENT" not in out  # ... but nothing proven


def test_verify_abend_datasets_left_out_of_counts(world, capsys):
    world.make_datasets({"edge": [], "abend-io": ["abend-io-error"]})
    code, out, _ = run(capsys, "verify", PROGRAM)
    assert code == 0
    assert "1 abend datasets kept out" in out and "5 records byte-identical" in out
    code, out, _ = run(capsys, "verify", PROGRAM, "--dataset", "edge")
    assert "abend" not in out.split("Summary")[1]  # not counted when it did not run


def test_verify_dataset_filter_and_translated(world, capsys):
    world.make_datasets({"edge": [], "seed-001": []})
    code, out, _ = run(capsys, "verify", PROGRAM, "--impl", "translated", "--dataset", "edge")
    assert code == 0
    assert "seed-001" not in out
    assert ("compile", "translated") in world.calls
    assert (paths.program_dir(PROGRAM) / "results/verify-translated.json").exists()


def test_verify_fault_impl_applies_the_fault_first(world, capsys):
    world.make_datasets({"edge": []})
    code, _, _ = run(capsys, "verify", PROGRAM, "--impl", "fault-F1")
    assert code == 0
    assert ("apply", "F1") in world.calls


def test_verify_errors(world, capsys):
    code, _, err = run(capsys, "verify", PROGRAM)
    assert code == 2 and "parity gen" in err
    world.make_datasets({"edge": []})
    code, _, err = run(capsys, "verify", PROGRAM, "--dataset", "nope")
    assert code == 2 and "unknown dataset(s): nope" in err


def test_faults(world, capsys):
    code, out, _ = run(capsys, "faults", PROGRAM)
    assert code == 0
    assert "2/2 planted faults caught" in out
    assert "ROUNDED added" in out and "-19.53" in out and "-19.54" in out
    assert "rc 0 vs 16" in out  # FaultResult.detail when there is no field diff
    saved = json.loads((paths.program_dir(PROGRAM) / "results/faults.json").read_text())
    assert saved[0]["fault"]["id"] == "F1"


def test_faults_missed(world, capsys):
    world.faults[1].caught = False
    code, out, _ = run(capsys, "faults", PROGRAM)
    assert code == 1
    assert "1/2 planted faults caught" in out and "not caught: F2" in out


def test_markup_in_data_is_printed_literally(world, capsys):
    world.faults[0].fault.title = "[bold]x[/bold] and [/]"
    code, out, _ = run(capsys, "faults", PROGRAM)
    assert code == 0
    assert "[bold]x[/bold] and [/]" in out


# ---------------------------------------------------------------- report verdict


def test_report_equivalent_only_with_everything(world, capsys):
    world.make_datasets({"edge": ["last-account"], "seed-001": []})
    assert run(capsys, "verify", PROGRAM)[0] == 0
    code, out, _ = run(capsys, "report", PROGRAM)
    assert code == 1 and summary()["verdict"] == "INCOMPLETE"
    assert "translated Java not verified" in out

    assert run(capsys, "verify", PROGRAM, "--impl", "translated")[0] == 0
    run(capsys, "report", PROGRAM)
    assert summary()["verdict"] == "INCOMPLETE"
    assert "planted faults not run" in summary()["notes"]

    assert run(capsys, "faults", PROGRAM)[0] == 0
    code, out, _ = run(capsys, "report", PROGRAM)
    assert code == 0 and summary()["verdict"] == "EQUIVALENT"
    assert (summary()["datasets"], summary()["records_compared"]) == (2, 10)
    assert (paths.program_dir(PROGRAM) / "report.md").exists()


def test_report_partial_and_stale_verify(world, capsys):
    world.make_datasets({"edge": [], "seed-001": []})
    run(capsys, "faults", PROGRAM)
    run(capsys, "verify", PROGRAM, "--impl", "translated", "--dataset", "edge")
    code, _, _ = run(capsys, "report", PROGRAM)
    assert code == 1 and summary()["verdict"] == "INCOMPLETE"
    assert summary()["datasets"] == 1
    assert "1 dataset on disk not verified (translated)" in summary()["notes"]

    run(capsys, "verify", PROGRAM, "--impl", "translated")
    shutil.rmtree(paths.dataset_dir(PROGRAM, "seed-001"))
    code, _, _ = run(capsys, "report", PROGRAM)
    assert code == 1 and summary()["verdict"] == "INCOMPLETE"
    assert "stale results: 1 dataset no longer on disk" in summary()["notes"]


def test_report_mismatch_is_not_equivalent(world, capsys):
    world.make_datasets({"edge": []})
    world.java_rc = {"edge": 16}
    run(capsys, "verify", PROGRAM, "--impl", "translated")
    run(capsys, "faults", PROGRAM)
    code, _, _ = run(capsys, "report", PROGRAM)
    assert code == 1 and summary()["verdict"] == "NOT EQUIVALENT"


def test_demo(world, capsys):
    code, out, _ = run(capsys, "demo", PROGRAM)
    assert code == 0
    steps = ["1/6  Parse", "2/6  Generate", "3/6  Translate", "4/6  Verify", "5/6  Planted"]
    steps.append("6/6  Report")
    positions = [out.index(s) for s in steps]
    assert positions == sorted(positions)
    s = summary()
    assert (s["verdict"], s["impl"], s["datasets"], s["match_pct"]) == (
        "EQUIVALENT",
        "translated",
        21,
        "100.0%",
    )
    assert (s["faults_caught"], s["faults_total"]) == (2, 2)
    assert "Byte-level match" in out and "Time taken" in out
    assert ("translate", True) in world.calls


def test_demo_live_and_mismatch(world, capsys):
    world.bad = {"seed-003"}
    code, _out, _ = run(capsys, "demo", PROGRAM, "--live")
    assert code == 1
    # one live translation, and verify checks that same source rather than the cache
    assert [c for c in world.calls if c[0] == "translate"] == [("translate", False)]
    assert ("compile", "translated") in world.calls
    assert summary()["verdict"] == "NOT EQUIVALENT"


# ---------------------------------------------------------------- errors


def test_missing_module(world, capsys, monkeypatch):
    monkeypatch.setitem(sys.modules, "parity.parse", None)
    code, out, err = run(capsys, "parse", PROGRAM)
    assert code == 2
    assert "not available yet" in err
    assert "Traceback" not in out + err
    assert len(err.strip().splitlines()) == 1


def test_parity_error_is_one_line(world, capsys):
    def boom(program):
        raise ParityError("cobc failed: boom")

    world.module("parse", parse=boom)
    code, _out, err = run(capsys, "parse", PROGRAM)
    assert code == 2
    assert err.strip() == "error: cobc failed: boom"
    code, _, err = run(capsys, "parse", PROGRAM, "-v")
    assert code == 2 and "Traceback" in err


def test_unexpected_error_hides_traceback(world, capsys):
    world.module("parse", parse=lambda program: 1 / 0)
    code, _out, err = run(capsys, "parse", PROGRAM)
    assert code == 2
    assert "ZeroDivisionError" in err and "-v" in err and "Traceback" not in err


def test_unknown_program(world, capsys):
    code, _, err = run(capsys, "parse", "NOPE")
    assert code == 2 and "no program spec" in err


# ---------------------------------------------------------------- colour


def test_no_color_has_no_ansi(world, capsys, monkeypatch):
    world.make_datasets({"edge": []})
    world.bad = {"edge"}
    monkeypatch.setenv("FORCE_COLOR", "1")
    _, coloured, _ = run(capsys, "verify", PROGRAM)
    assert "\x1b[" in coloured  # the check below is not vacuous
    for argv in (["--no-color", "verify", PROGRAM], ["verify", PROGRAM, "--no-color"]):
        code, out, _ = run(capsys, *argv)
        assert code == 1
        assert "\x1b" not in out and "TRAN-AMT" in out
    monkeypatch.setenv("NO_COLOR", "1")
    assert "\x1b" not in run(capsys, "verify", PROGRAM)[1]
