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
from parity.model import Comparison, FieldDiff, FileStats, ParityError, RunResult

PROGRAM = "CBACT04C"
REAL_PROTO = paths.PROTO


@dataclass
class Fault:
    id: str
    title: str
    category: str
    patch: object


@dataclass
class FaultResult:
    fault: Fault
    caught: bool
    first_diff: FieldDiff | None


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
    """Fake modules plus a temp prototype tree; `bad` datasets come back with a field diff."""

    def __init__(self, root: Path, monkeypatch: pytest.MonkeyPatch):
        self.root, self.mp, self.bad, self.calls = root, monkeypatch, set(), []
        self.faults = [
            FaultResult(Fault("F1", "ROUNDED added", "rounding", None), True, TRAN_AMT),
            FaultResult(Fault("F2", "last account fixed", "quirk fixed", None), True, None),
        ]
        self.install()

    def module(self, name: str, **funcs) -> None:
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

    def run_result(self, dataset: str, side: str) -> RunResult:
        d = self.root / "runs" / dataset / side
        return RunResult(PROGRAM, dataset, side, 0, 0.1, d, {}, d / "stdout.txt")

    def compare(self, program, cob, jav) -> Comparison:
        files = {"transact": FileStats(3, 3, 3), "acct.out": FileStats(2, 2, 2)}
        diffs = []
        if cob.dataset in self.bad:
            files["transact"] = FileStats(3, 3, 2)
            diffs = [TRAN_AMT]
        return Comparison(program, cob.dataset, jav.side.split(":")[1], files, True, diffs)

    def translate(self, program, provider="claude", use_cache=True) -> Path:
        self.calls.append(("translate", use_cache))
        src = paths.program_dir(program) / "impl" / "translated" / "Cbact04c.java"
        src.parent.mkdir(parents=True, exist_ok=True)
        src.write_text("class Cbact04c {\n  // RULE R1\n  // RULE R6\n}\n")
        return src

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
            run=lambda program, dataset, impl="reference": self.run_result(dataset, f"java:{impl}"),
        )
        self.module("compare", compare=self.compare)
        self.module("translate", translate=self.translate)
        self.module("faults", run_faults=lambda program: self.faults)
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
    assert "Cbact04c.java" in out and "miss" in out and "// RULE tags" in out
    cache = paths.PROTO / "cache" / PROGRAM
    cache.mkdir(parents=True)
    (cache / "reply.txt").write_text("cached")
    assert "hit" in run(capsys, "translate", PROGRAM)[1]
    assert "bypassed" in run(capsys, "translate", PROGRAM, "--no-cache")[1]
    assert world.calls[-1] == ("translate", False)


def test_verify_all_match(world, capsys):
    world.make_datasets({"edge": ["last-account"], "seed-001": []})
    code, out, _ = run(capsys, "verify", PROGRAM)
    assert code == 0
    assert "edge" in out and "seed-001" in out and "match" in out
    assert "EQUIVALENT" in out and "NOT EQUIVALENT" not in out
    assert "masked: transact bytes 278-329" in out
    saved = json.loads((paths.program_dir(PROGRAM) / "results/verify-reference.json").read_text())
    assert [c["dataset"] for c in saved] == ["edge", "seed-001"]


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


def test_verify_dataset_filter_and_translated(world, capsys):
    world.make_datasets({"edge": [], "seed-001": []})
    code, out, _ = run(capsys, "verify", PROGRAM, "--impl", "translated", "--dataset", "edge")
    assert code == 0
    assert "seed-001" not in out
    assert ("compile", "translated") in world.calls
    assert (paths.program_dir(PROGRAM) / "results/verify-translated.json").exists()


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
    saved = json.loads((paths.program_dir(PROGRAM) / "results/faults.json").read_text())
    assert saved[0]["fault"]["id"] == "F1"


def test_faults_missed(world, capsys):
    world.faults[1].caught = False
    code, out, _ = run(capsys, "faults", PROGRAM)
    assert code == 1
    assert "1/2 planted faults caught" in out and "not caught: F2" in out


def test_report(world, capsys):
    world.make_datasets({"edge": ["last-account"]})
    assert run(capsys, "verify", PROGRAM)[0] == 0
    code, out, _ = run(capsys, "report", PROGRAM)
    assert code == 0
    assert "scoreboard" in out and "Records compared" in out
    assert (paths.program_dir(PROGRAM) / "report.md").exists()


def test_demo(world, capsys):
    code, out, _ = run(capsys, "demo", PROGRAM)
    assert code == 0
    steps = ["1/6  Parse", "2/6  Generate", "3/6  Translate", "4/6  Verify", "5/6  Planted"]
    steps.append("6/6  Report")
    positions = [out.index(s) for s in steps]
    assert positions == sorted(positions)
    assert "Byte-level match" in out and "100.0%" in out and "2/2" in out
    assert "Time taken" in out and "EQUIVALENT" in out
    assert ("translate", True) in world.calls


def test_demo_live_and_mismatch(world, capsys):
    world.bad = {"seed-003"}
    code, out, _ = run(capsys, "demo", PROGRAM, "--live")
    assert code == 1
    # one live translation, and verify checks that same source rather than the cache
    assert [c for c in world.calls if c[0] == "translate"] == [("translate", False)]
    assert ("compile", "translated") in world.calls
    assert "NOT EQUIVALENT" in out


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
