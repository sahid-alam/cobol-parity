import shutil

import pytest

from parity import faults, gen, paths
from parity.model import ParityError

P = "CBACT04C"
TOOLS = all(shutil.which(t) for t in ("cobc", "java", "javac", "mvn"))


def test_suite_shape():
    ids = [f.id for f in faults.FAULTS]
    assert len(ids) >= 8 and len(set(ids)) == len(ids)
    assert all(f.title and f.category and f.description for f in faults.FAULTS)


@pytest.mark.parametrize("fault", faults.FAULTS, ids=lambda f: f.id)
def test_every_fault_applies_exactly_once(fault):
    ref = faults.reference_source(P).read_text()
    out = faults.patched(fault.id, ref)
    assert out != ref
    for anchor, _ in faults._SUITE[fault.id][1]:
        assert ref.count(anchor) == 1


def test_missing_or_repeated_anchor_fails_loudly():
    ref = faults.reference_source(P).read_text()
    with pytest.raises(ParityError, match="found 0 times"):
        faults.patched("F7", ref.replace("tranDesc.string(", "tranDesc.strung("))
    with pytest.raises(ParityError, match="found 2 times"):
        faults.patched("F8", ref + "// tranAmt.moveZoned(wsMonthlyInt);\n")
    with pytest.raises(ParityError, match="unknown fault"):
        faults.patched("F99", ref)
    with pytest.raises(ParityError, match="no planted faults"):
        faults.apply("OTHER", "F1")


@pytest.fixture(scope="module")
def datasets(tmp_path_factory):
    if not TOOLS:
        pytest.skip("needs cobc, java, javac and mvn on PATH")
    if not paths.resolve(paths.load_spec(P)["copybooks"]).is_dir():
        pytest.skip("CardDemo submodule missing: git submodule update --init")
    with pytest.MonkeyPatch.context() as mp:
        mp.setattr(paths, "OUT", tmp_path_factory.mktemp("out"))
        gen.generate(P, count=2, seed=1)
        yield


def test_every_fault_is_caught(datasets):
    results = faults.run_faults(P)
    assert [r.fault.id for r in results] == [f.id for f in faults.FAULTS]
    for r in results:
        assert r.caught, r
        assert r.first_diff is not None, r  # every planted mistake shows a field difference
        assert r.detail.startswith("caught on ")
    by_id = {r.fault.id: r.first_diff for r in results}
    assert (by_id["F1"].field, by_id["F1"].cobol, by_id["F1"].java) == (
        "TRAN-AMT",
        "00000001953",
        "00000001954",
    )
    assert (by_id["F8"].field, by_id["F8"].cobol, by_id["F8"].java) == (
        "TRAN-AMT",
        "0000000000p",
        "00000000000",
    )
    assert by_id["F3"].field == "ACCT-CURR-BAL" and by_id["F3"].file == "acctdata"


def test_edge_alone_catches_every_fault(datasets):
    results = faults.run_faults(P, ["edge"])
    assert [r.fault.id for r in results if not r.caught] == []
    assert all(r.detail.startswith("caught on edge") for r in results)
    # apply leaves a compiled candidate, so `parity verify --impl fault-<id>` can run it
    assert (paths.program_dir(P) / "impl" / "fault-F1" / "classes").is_dir()
