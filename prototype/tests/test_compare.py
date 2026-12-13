import shutil
from decimal import Decimal
from pathlib import Path

import pytest

from parity import cli, compare, gen, layout, paths, report, zoned
from parity.model import ParityError, RunResult

P = "CBACT04C"
TS = b"2026-12-13-10.11.12.340000"

# CVTRA05Y as package C lays it out (enough of it for these tests).
TRANSACT = [
    layout.Field("TRAN-ID", 0, 16, "alpha", 0, 0, False, 5, "X(16)"),
    layout.Field("TRAN-DESC", 32, 100, "alpha", 0, 0, False, 5, "X(100)"),
    layout.Field("TRAN-AMT", 132, 11, "zoned", 9, 2, True, 5, "S9(09)V99"),
    layout.Field("TRAN-ORIG-TS", 278, 26, "alpha", 0, 0, False, 5, "X(26)"),
    layout.Field("TRAN-PROC-TS", 304, 26, "alpha", 0, 0, False, 5, "X(26)"),
]


@pytest.fixture
def fake_layout(monkeypatch):
    def record_layout(program, file):
        if file == "transact":
            return TRANSACT
        raise ParityError("no layout")

    monkeypatch.setattr(layout, "record_layout", record_layout)


def tx(amount=b"0000000195s", ts=TS, ts2=None, tran_id=b"2022071800000001") -> bytes:
    rec = bytearray(350)  # low-values, like the COBOL TRAN-RECORD
    rec[0:16] = tran_id
    rec[132:143] = amount
    rec[278:304] = ts
    rec[304:330] = ts2 or ts
    return bytes(rec)


def acct(bal=b"00000001000{") -> bytes:
    return (b"00000000001Y" + bal).ljust(300, b" ")


def run(tmp: Path, side: str, transact: list[bytes], accts: list[bytes], stdout=b"A\nB\n", rc=0):
    d = tmp / side.replace(":", "-")
    d.mkdir(parents=True)
    (d / "transact.out").write_bytes(b"".join(transact))
    (d / "acct.out").write_bytes(b"".join(accts))
    (d / "stdout.txt").write_bytes(stdout)
    outputs = {"transact": d / "transact.out", "acctdata": d / "acct.out"}
    return RunResult(P, "ds", side, rc, 0.1, d, outputs, d / "stdout.txt")


def pair(tmp, cob_tx, jav_tx, cob_acct=None, jav_acct=None, **kw):
    cob_acct = cob_acct or [acct()]
    jav_acct = jav_acct or cob_acct
    cob_kw = {k[4:]: v for k, v in kw.items() if k.startswith("cob_")}
    jav_kw = {k[4:]: v for k, v in kw.items() if k.startswith("jav_")}
    c = run(tmp, "cobol", cob_tx, cob_acct, **cob_kw)
    j = run(tmp, "java:reference", jav_tx, jav_acct, **jav_kw)
    return compare.compare(P, c, j)


def test_identical_outputs_match(tmp_path, fake_layout):
    c = pair(tmp_path, [tx(), tx()], [tx(), tx()])
    assert c.ok and c.diffs == [] and c.impl == "reference" and c.dataset == "ds"
    assert c.files["transact"].records_equal == 2 and c.files["acctdata"].records_equal == 1


def test_masked_timestamps_are_ignored(tmp_path, fake_layout):
    other = b"1999-01-02-03.04.05.060000"
    c = pair(tmp_path, [tx()], [tx(ts=other)])
    assert c.ok


def test_unmasked_difference_names_the_field(tmp_path, fake_layout):
    c = pair(tmp_path, [tx(), tx()], [tx(), tx(amount=b"0000000195t")])
    assert not c.ok
    (d,) = c.diffs
    assert (d.file, d.record, d.field, d.offset, d.length) == ("transact", 1, "TRAN-AMT", 132, 11)
    assert zoned.decode(d.cobol, 2, True) == Decimal("-19.53")
    assert zoned.decode(d.java, 2, True) == Decimal("-19.54")
    assert c.files["transact"].records_equal == 1


def test_low_values_versus_spaces_in_desc(tmp_path, fake_layout):
    j = bytearray(tx())
    j[56:132] = b" " * 76
    (d,) = pair(tmp_path, [tx()], [bytes(j)]).diffs
    assert d.field == "TRAN-DESC" and d.cobol.endswith("\x00") and d.java.endswith(" ")


def test_bytes_without_layout_are_reported_as_ranges(tmp_path, fake_layout):
    c = pair(tmp_path, [tx()], [tx()], [acct()], [acct(b"00000001001{")])
    (d,) = c.diffs
    assert (d.file, d.field, d.offset, d.length) == ("acctdata", "bytes 22-22", 22, 1)


def test_bytes_outside_every_field_are_reported(tmp_path, fake_layout):
    j = bytearray(tx())
    j[340] = ord("X")  # FILLER: not in the fake layout
    (d,) = pair(tmp_path, [tx()], [bytes(j)]).diffs
    assert (d.field, d.offset, d.cobol, d.java) == ("bytes 340-340", 340, "\x00", "X")


def test_record_count_mismatch(tmp_path, fake_layout):
    c = pair(tmp_path, [tx()], [tx(), tx()])
    assert not c.ok and c.diffs == []
    s = c.files["transact"]
    assert (s.records_cobol, s.records_java, s.records_equal) == (1, 2, 1)


def test_partial_record_is_a_difference(tmp_path, fake_layout):
    c = pair(tmp_path, [tx()], [tx()[:349]])
    assert not c.ok and c.files["transact"].records_java == 1
    assert c.files["transact"].records_equal == 0


def test_stdout_line_difference(tmp_path, fake_layout):
    c = pair(tmp_path, [], [], cob_stdout=b"A\nB\nC\n", jav_stdout=b"A\nX\n")
    assert not c.ok and not c.stdout_equal
    assert [(d.file, d.record, d.cobol, d.java) for d in c.diffs] == [
        ("stdout", 1, "B", "X"),
        ("stdout", 2, "C", ""),
    ]
    (d,) = pair(tmp_path / "2", [], [], cob_stdout=b"A\n", jav_stdout=b"A").diffs
    assert (d.record, d.cobol, d.java) == (0, "A", "A")  # only the final newline differs


def test_rc_mismatch(tmp_path, fake_layout):
    c = pair(tmp_path, [], [], cob_rc=16, jav_rc=0)
    assert (c.rc_cobol, c.rc_java, c.ok) == (16, 0, False)


@pytest.mark.parametrize(
    "bad",
    [
        b"2026-12-13T10:11:12.345678",  # ISO format
        b"2026-12-13-10.11.12.345678",  # microseconds instead of cc0000
        b"2026-13-45-10.11.12.340000",  # not a date
        b"\x00" * 26,  # never set
    ],
)
def test_malformed_java_timestamp_is_a_difference(tmp_path, fake_layout, bad):
    (d,) = pair(tmp_path, [tx()], [tx(ts2=bad)]).diffs
    assert (d.field, d.cobol, d.java) == ("TRAN-PROC-TS", TS.decode(), bad.decode("latin-1"))


def test_java_timestamps_must_be_equal_where_cobol_s_are(tmp_path, fake_layout):
    later = b"2026-12-13-10.11.12.350000"  # the clock read twice
    (d,) = pair(tmp_path, [tx()], [tx(ts2=later)]).diffs
    assert (d.field, d.java) == ("TRAN-PROC-TS", later.decode())
    # COBOL's own stamps differ: Java's may too
    assert pair(tmp_path / "2", [tx(ts2=later)], [tx(ts=b"1999-01-02-03.04.05.060000")]).ok


def test_unknown_dataset_is_an_error(tmp_path, monkeypatch):
    monkeypatch.setattr(paths, "OUT", tmp_path)
    with pytest.raises(ParityError, match="no datasets"):
        compare.verify(P)


# --- end to end: GnuCOBOL against the reference Java on every generated dataset ---------------

TOOLS = all(shutil.which(t) for t in ("cobc", "java", "javac", "mvn"))


@pytest.mark.skipif(not TOOLS, reason="needs cobc, java, javac and mvn on PATH")
def test_reference_matches_cobol_on_every_dataset(tmp_path, monkeypatch):
    if not paths.resolve(paths.load_spec(P)["copybooks"]).is_dir():
        pytest.skip("CardDemo submodule missing: git submodule update --init")
    monkeypatch.setattr(paths, "OUT", tmp_path)
    gen.generate(P, count=3, seed=1)
    comparisons = compare.verify(P)
    by_name = {c.dataset: c for c in comparisons}
    assert {"edge", "edge-single", "edge-empty", "abend-missing-default"} <= set(by_name)
    assert sorted(by_name) == paths.datasets(P)
    for c in comparisons:
        assert c.ok, (c.dataset, c.diffs[:3], c.files)
    abends = [compare.is_abend(P, c.dataset) for c in comparisons]
    assert abends == sorted(abends) and any(abends)  # abend datasets come last
    abend = by_name["abend-missing-default"]
    assert abend.rc_cobol == abend.rc_java == 16
    assert abend.files["transact"].records_java == 1 and abend.files["acctdata"].records_java == 2
    edge = by_name["edge"]
    assert edge.files["transact"].records_equal == len(gen.EDGE_TX) > 0
    assert edge.files["acctdata"].records_equal == len(gen.EDGE_ACCOUNTS)
    assert by_name["edge-empty"].files["transact"].records_cobol == 0


@pytest.mark.skipif(not TOOLS, reason="needs cobc, java, javac and mvn on PATH")
def test_cli_verify_end_to_end(tmp_path, monkeypatch, capsys):
    """The path judges run: `parity verify` with its own loop, results saved as JSON."""
    if not paths.resolve(paths.load_spec(P)["copybooks"]).is_dir():
        pytest.skip("CardDemo submodule missing: git submodule update --init")
    monkeypatch.setattr(paths, "OUT", tmp_path)
    gen.generate(P, count=2, seed=7)
    assert cli.main(["--no-color", "verify", P]) == 0
    assert "EQUIVALENT" in capsys.readouterr().out
    results = report.load_results(P, "verify-reference")
    assert sorted(r["dataset"] for r in results) == paths.datasets(P)
    assert all(report.comparison_ok(r) for r in results)
    assert sum(report.compared(s) for r in results for s in r["files"].values()) > 0
