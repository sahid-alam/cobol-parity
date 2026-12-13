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


DESC = "Int. for a/c 00000000001"
# fault -> (file, record, field, COBOL, Java) of the first difference on `edge`
FIRST_DIFF = {
    "F1": ("transact", 0, "TRAN-AMT", "00000001953", "00000001954"),
    "F2": ("transact", 11, "TRAN-AMT", "00000000633", "00000000632"),
    "F3": ("acctdata", 11, "ACCT-CURR-BAL", "000000050000", "000000050158"),
    "F4": ("transact", 20, "record count", "23", "20"),
    "F5": ("acctdata", 0, "ACCT-CURR-CYC-CREDIT", "000000000000", "000000077700"),
    "F6": ("acctdata", 2, "ACCT-CURR-BAL", "033329999964", "333329999964"),
    "F7": ("transact", 0, "TRAN-DESC", DESC + "\x00" * 76, DESC + " " * 76),
    "F8": ("transact", 19, "TRAN-AMT", "0000000000p", "00000000000"),
    "F9": ("transact", 3, "TRAN-AMT", "0000000246x", "00000002468"),
    "F10": ("transact", 23, "record count", "23", "27"),
    "F11": ("transact", 0, "TRAN-ID", "2022071800000001", "202207180000001\x00"),
    "F12": ("acctdata", 10, "ACCT-CURR-BAL", "016667510009", "08333248999q"),
}


def test_every_fault_is_caught(datasets):
    results = faults.run_faults(P)
    assert [r.fault.id for r in results] == [f.id for f in faults.FAULTS]
    assert sorted(FIRST_DIFF) == sorted(f.id for f in faults.FAULTS)
    for r in results:
        assert r.caught, r
        assert r.detail.startswith("caught on edge: "), r
        d = r.first_diff
        assert (d.file, d.record, d.field, d.cobol, d.java) == FIRST_DIFF[r.fault.id], r
    counts = {r.fault.id for r in results if r.first_diff.field == "record count"}
    assert counts == {"F4", "F10"}
    for fid in counts:  # a count mismatch leads the detail
        detail = next(r.detail for r in results if r.fault.id == fid)
        assert detail.startswith("caught on edge: transact records 23 vs ")


def test_edge_alone_catches_every_fault(datasets):
    results = faults.run_faults(P, ["edge"])
    assert [r.fault.id for r in results if not r.caught] == []
    assert all(r.detail.startswith("caught on edge") for r in results)
    # apply leaves a compiled candidate, so `parity verify --impl fault-<id>` can run it
    assert (paths.program_dir(P) / "impl" / "fault-F1" / "classes").is_dir()
