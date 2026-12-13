from __future__ import annotations

import json
import shutil
from dataclasses import dataclass
from decimal import Decimal
from pathlib import Path

import pytest

from parity import paths, report
from parity.model import Comparison, FieldDiff, FileStats, ParityError

PROGRAM = "CBACT04C"
REAL_PROTO = paths.PROTO


@pytest.fixture
def proto(tmp_path, monkeypatch):
    root = tmp_path / "proto"
    shutil.copytree(REAL_PROTO / "programs", root / "programs")
    monkeypatch.setattr(paths, "PROTO", root)
    monkeypatch.setattr(paths, "OUT", root / "out")
    paths.load_spec.cache_clear()
    yield root
    paths.load_spec.cache_clear()


@dataclass
class Money:
    amount: Decimal
    where: Path


def test_save_load_round_trip(proto):
    items = [
        Money(Decimal("-19.53"), Path("/tmp/x.out")),
        {"nested": [Money(Decimal("0"), Path("a"))]},
    ]
    path = report.save_results(PROGRAM, "verify-reference", items)
    assert path == paths.OUT / PROGRAM / "results" / "verify-reference.json"
    assert report.load_results(PROGRAM, "verify-reference") == [
        {"amount": "-19.53", "where": "/tmp/x.out"},
        {"nested": [{"amount": "0", "where": "a"}]},
    ]
    with pytest.raises(ParityError):
        report.load_results(PROGRAM, "nope")


def test_comparison_ok_matches_model():
    diff = FieldDiff("t", 0, "F", 0, 1, "a", "b")
    cases = [
        Comparison(PROGRAM, "edge", "reference", {"t": FileStats(2, 2, 2)}),
        Comparison(PROGRAM, "edge", "reference", {"t": FileStats(2, 1, 1)}),
        Comparison(PROGRAM, "edge", "reference", {"t": FileStats(2, 2, 2)}, stdout_equal=False),
        Comparison(PROGRAM, "edge", "reference", {"t": FileStats(2, 2, 2)}, diffs=[diff]),
        Comparison(PROGRAM, "edge", "reference", {"t": FileStats(2, 2, 2)}, rc_java=16),
    ]
    assert [c.ok for c in cases] == [True, False, False, False, False]
    for c in cases:
        assert report.comparison_ok(report.to_jsonable(c)) == c.ok


def test_pct_and_show():
    assert report.pct(9999, 10000) == "99.9%"  # never rounds up to a false 100%
    assert report.pct(5, 5) == "100.0%"
    assert report.pct(0, 0) == "n/a"
    assert report.show("Int. for a/c" + "\x00" * 76) == "Int. for a/c\\x00*76"
    assert report.show("x" * 50, 10) == "xxxxxxxxx…"
    assert report.show("caf\u00e9 \u20ac") == "caf\\xe9 \\u20ac"
    # long values that differ only at the end must not look identical after clipping
    a, b = "A" * 60 + "X", "A" * 60 + "Y"
    assert report.show_pair(a, b) == ("…AAAAX", "…AAAAY")
    assert report.show_pair("0012", "0013") == ("0012", "0013")


JAVA = """\
class Cbact04c {
  // RULE R1
  int a;
  // RULE R3, R1
  int b;
  // RULE R10
}
"""


def _comparison(dataset, equal=2, diffs=()):
    return Comparison(
        PROGRAM, dataset, "reference", {"transact": FileStats(2, 2, equal)}, diffs=list(diffs)
    )


def test_build_report(proto):
    out = paths.program_dir(PROGRAM)
    src = proto / "java/app/src/main/java/com/cobolparity/app/Cbact04c.java"
    src.parent.mkdir(parents=True)
    src.write_text(JAVA)
    cand = out / "impl" / "translated" / "Cbact04c.java"
    cand.parent.mkdir(parents=True)
    cand.write_text("// RULE R3\n")
    planted = out / "impl" / "fault-F1" / "Cbact04c.java"
    planted.parent.mkdir(parents=True)
    planted.write_text("// RULE R3\n")  # a planted fault is not traceability evidence
    rules = [
        {"id": "R1", "kind": "compute", "paragraph": "P1", "summary": "interest | truncated"},
        {"id": "R3", "kind": "quirk", "paragraph": "MAIN", "summary": "last account skipped"},
        {"id": "R10", "kind": "io", "paragraph": "P9", "summary": "write tx"},
        {"id": "R4", "kind": "fallback", "paragraph": "P2", "summary": "DEFAULT reread"},
    ]
    out.mkdir(parents=True, exist_ok=True)
    (out / "parse.json").write_text(json.dumps({"rules": rules, "assumptions": ["PARM fixed"]}))
    for name, tags in {"edge": ["last-account"], "seed-001": [], "abend-x": ["abend-io"]}.items():
        d = paths.dataset_dir(PROGRAM, name)
        d.mkdir(parents=True)
        meta = {"name": name, "tags": tags, "records": {"tcatbal": 2}}
        (d / "meta.json").write_text(json.dumps(meta))
    diff = FieldDiff("transact", 1, "TRAN-AMT", 94, 11, "0000000195s", "0000000195t")
    report.save_results(
        PROGRAM,
        "verify-reference",
        [_comparison("edge"), _comparison("seed-001", 1, [diff]), _comparison("abend-x", 0)],
    )
    report.save_results(
        PROGRAM,
        "faults",
        [{"fault": {"id": "F1", "title": "ROUNDED", "category": "rounding"}, "caught": True}],
    )

    md_path = report.build_report(PROGRAM)
    md = md_path.read_text()
    rep = json.loads((out / "report.json").read_text())

    for section in (
        "## Datasets and tags",
        "## Record match per output file",
        "## Business rules and traceability",
        "## Planted faults",
        "## Assumptions",
        "## Scope and limits",
    ):
        assert section in md
    assert "GnuCOBOL" in md and "TRAN-ORIG-TS" in md and "PARM fixed" in md
    assert "interest \\| truncated" in md  # pipes escaped in markdown tables

    s = rep["summary"]
    assert (s["verdict"], s["impl"], s["datasets"]) == ("NOT EQUIVALENT", "reference", 3)
    assert "translated Java not verified" in s["notes"]
    assert (s["records_compared"], s["records_equal"]) == (4, 3)  # abend-x left out
    assert (s["faults_caught"], s["faults_total"]) == (1, 1)

    by_id = {r["id"]: r for r in rep["rules"]}
    java = Path("java/app/src/main/java/com/cobolparity/app/Cbact04c.java")
    assert by_id["R1"]["java"] == [
        {"impl": "reference", "file": str(java), "line": 2},
        {"impl": "reference", "file": str(java), "line": 4},
    ]  # R10 on line 6 is not R1
    assert {(e["impl"], e["line"]) for e in by_id["R3"]["java"]} == {
        ("reference", 4),
        ("translated", 1),
    }
    assert by_id["R10"]["java"][0]["line"] == 6
    # R3 is a quirk rule: the last-account dataset exercises it, and it matched
    assert by_id["R3"]["exercised_by"] == ["edge"]
    assert by_id["R3"]["evidence"]["reference"] == {"datasets": ["edge"], "matched": 1, "total": 1}
    assert by_id["R10"]["exercised_by"] == "all datasets"
    assert by_id["R10"]["evidence"]["reference"]["total"] == 3
    # a fallback rule with no default-fallback dataset is not credited to the others
    assert by_id["R4"]["exercised_by"] == "no targeting dataset"
    assert by_id["R4"]["evidence"]["reference"] == {"datasets": [], "matched": 0, "total": 0}
    assert "Cbact04c.java:2,4" in md


def test_build_report_with_nothing(proto):
    md = report.build_report(PROGRAM).read_text()
    rep = json.loads((paths.program_dir(PROGRAM) / "report.json").read_text())
    assert rep["summary"]["verdict"] == "INCOMPLETE"
    assert rep["summary"]["match_pct"] == "n/a"
    assert "run `parity parse` first" in md
