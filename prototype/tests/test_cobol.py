import json
import re
import shutil
import subprocess
from decimal import Decimal
from pathlib import Path

import pytest

from parity import cobol, gen, paths, zoned
from parity.model import ParityError

pytestmark = pytest.mark.skipif(
    shutil.which("cobc") is None, reason="GnuCOBOL (cobc) not on PATH: COBOL harness tests need it"
)

P = "CBACT04C"
PROBE = Path(__file__).parent / "fixtures" / "probe"
TS = re.compile(rb"\d{4}-\d\d-\d\d-\d\d\.\d\d\.\d\d\.\d\d0000")


@pytest.fixture(scope="module")
def env(tmp_path_factory):
    if not paths.resolve(paths.load_spec(P)["copybooks"]).is_dir():
        pytest.skip("CardDemo submodule missing: git submodule update --init")
    with pytest.MonkeyPatch.context() as mp:
        mp.setattr(paths, "OUT", tmp_path_factory.mktemp("out"))
        gen.generate(P, count=3, seed=1)
        yield cobol.build(P)


def records(path: Path, length: int) -> list[bytes]:
    data = path.read_bytes()
    assert len(data) % length == 0
    return [data[i : i + length] for i in range(0, len(data), length)]


def input_lines(dataset: str, name: str) -> list[bytes]:
    return (paths.dataset_dir(P, dataset) / f"{name}.txt").read_bytes().split(b"\n")[:-1]


def meta(dataset: str) -> dict:
    return json.loads((paths.dataset_dir(P, dataset) / "meta.json").read_text())


def amount(tx: bytes) -> Decimal:
    return zoned.decode(tx[132:143].decode(), 2, True)


def accounts(path: Path) -> dict[str, dict[str, str]]:
    out = {}
    for r in records(path, 300):
        s = r.decode()
        out[s[:11]] = {
            "curr_bal": str(zoned.decode(s[12:24], 2, True)),
            "cyc_credit": str(zoned.decode(s[78:90], 2, True)),
            "cyc_debit": str(zoned.decode(s[90:102], 2, True)),
        }
    return out


def transactions(path: Path) -> list[dict[str, str]]:
    return [
        {
            "tran_id": t[:16].decode(),
            "acct": t[45:56].decode(),
            "card": t[262:278].decode(),
            "amount": str(amount(t)),
        }
        for t in records(path, 350)
    ]


# --- build ------------------------------------------------------------------------------------


def test_build_produces_all_executables_and_caches(env):
    names = {"CBACT04C", "LD_tcatbal", "LD_cardxref", "LD_acctdata", "LD_discgrp", "UL_acctdata"}
    assert names <= {p.name for p in env.iterdir()}
    mtimes = {n: (env / n).stat().st_mtime_ns for n in names}
    assert cobol.build(P) == env
    assert {n: (env / n).stat().st_mtime_ns for n in names} == mtimes
    (env / "LD_discgrp").unlink()  # a missing binary forces a rebuild
    cobol.build(P)
    assert (env / "LD_discgrp").is_file()


@pytest.fixture
def toy(tmp_path, monkeypatch):
    """A tiny program spec in tmp, so source edits never touch the repo."""
    (tmp_path / "cpy").mkdir()
    (tmp_path / "cpy" / "MSG.cpy").write_text("       01 MSG PIC X(5) VALUE 'HELLO'.\n")
    (tmp_path / "DRV.cbl").write_text(
        "       IDENTIFICATION DIVISION.\n       PROGRAM-ID. DRV.\n"
        "       PROCEDURE DIVISION.\n           CALL 'SUB'\n           STOP RUN.\n"
    )
    sub = tmp_path / "SUB.cbl"
    sub.write_text(
        "       IDENTIFICATION DIVISION.\n       PROGRAM-ID. SUB.\n"
        "       DATA DIVISION.\n       WORKING-STORAGE SECTION.\n       COPY MSG.\n"
        "       PROCEDURE DIVISION.\n           DISPLAY MSG\n           GOBACK.\n"
    )
    spec = {
        "program": "TOY",
        "source": str(sub),
        "driver": str(tmp_path / "DRV.cbl"),
        "copybooks": str(tmp_path / "cpy"),
        "cobc_flags": ["-std=ibm"],
        "files": [],
    }
    monkeypatch.setattr(paths, "OUT", tmp_path / "out")
    monkeypatch.setattr(paths, "load_spec", lambda program: spec)
    return tmp_path


def test_build_rebuilds_only_on_change(toy):
    exe = cobol.build("TOY") / "TOY"
    first = exe.stat().st_mtime_ns
    cobol.build("TOY")
    assert exe.stat().st_mtime_ns == first
    sub = toy / "SUB.cbl"
    sub.write_text(sub.read_text().replace("DISPLAY MSG", "DISPLAY MSG ' '"))
    cobol.build("TOY")
    second = exe.stat().st_mtime_ns
    assert second != first
    (toy / "cpy" / "MSG.cpy").write_text("       01 MSG PIC X(5) VALUE 'WORLD'.\n")
    cobol.build("TOY")
    assert exe.stat().st_mtime_ns != second


def test_build_failure_raises_with_compiler_output(toy):
    sub = toy / "SUB.cbl"
    good = sub.read_text()
    sub.write_text(good.replace("DISPLAY MSG", "DISPLAY NO-SUCH-FIELD"))
    with pytest.raises(ParityError, match="NO-SUCH-FIELD"):
        cobol.build("TOY")
    assert not (toy / "out" / "TOY" / "bin" / cobol.STAMP).exists()
    sub.write_text(good)
    assert (cobol.build("TOY") / "TOY").is_file()


# --- runs -------------------------------------------------------------------------------------


@pytest.mark.parametrize("dataset", ["edge", "edge-single", "edge-empty", "abend-missing-default"])
def test_hand_made_datasets_match_expected(env, dataset):
    expected = meta(dataset)["expected"]
    r = cobol.run(P, dataset)
    assert r.rc == expected["rc"]
    assert (r.run_dir / "rc.txt").read_text() == f"{expected['rc']}\n"
    assert transactions(r.outputs["transact"]) == expected["transactions"]
    assert accounts(r.outputs["acctdata"]) == expected["accounts"]


def test_run_layout(env):
    stale = paths.run_dir(P, "edge-single", "cobol") / "stale.txt"
    stale.parent.mkdir(parents=True, exist_ok=True)
    stale.write_text("x")
    r = cobol.run(P, "edge-single")
    assert r.side == "cobol" and r.dataset == "edge-single" and r.seconds > 0
    assert r.run_dir == paths.run_dir(P, "edge-single", "cobol")
    assert sorted(p.name for p in r.run_dir.iterdir()) == [
        "acct.out",
        "rc.txt",
        "stderr.txt",
        "stdout.txt",
        "transact.out",
    ]
    assert r.outputs == {"acctdata": r.run_dir / "acct.out", "transact": r.run_dir / "transact.out"}
    assert r.stdout == r.run_dir / "stdout.txt"


def test_edge_business_results(env):
    r = cobol.run(P, "edge")
    txs = records(r.outputs["transact"], 350)
    by_acct = {}
    for t in txs:
        by_acct.setdefault(int(t[45:56]), []).append(amount(t))
    ovf = Decimal("333324999.91")
    assert by_acct[1] == [Decimal("19.53"), Decimal("1.00"), Decimal("1.25")]  # rate 0: no tx
    assert by_acct[2] == [Decimal("-24.68"), Decimal("2.50")]  # negative truncates toward zero
    assert by_acct[3] == [ovf] * 4  # monthly-int high-order overflow
    assert by_acct[5] == [Decimal("0.00")]  # -0.000158: written, no zero-rate tx
    # exact cents (a double gives 6.3299.. / 1.6899..) and a negative rate
    assert by_acct[7] == [Decimal("6.33"), Decimal("-0.41"), Decimal("1.69")]
    assert by_acct[8] == [-ovf] * 4  # negative monthly-int overflow
    assert by_acct[9] == [Decimal("-18.99"), Decimal("-0.00")]
    assert by_acct[9][1].is_signed()  # -1000000000.00 overflows to 00000000000p (fact 14)
    assert by_acct[11] == [Decimal("500000000.00"), -ovf]  # mixed signs, one overflowing
    assert by_acct[12] == [Decimal("1.58")]  # last account: interest is still written
    assert 6 not in by_acct and 10 not in by_acct  # no activity / every rate 0.00
    assert txs[10][132:143] == b"00000000000"  # truncated -0.00 is stored without a sign
    assert [t[:16] for t in txs] == [f"2022071800{i:06d}".encode() for i in range(1, 24)]

    final = {r_[:11]: r_ for r_ in records(r.outputs["acctdata"], 300)}
    before = {line[:11]: line for line in input_lines("edge", "acctdata")}
    assert final[b"00000000012"] == before[b"00000000012"]  # last account: byte-identical
    assert final[b"00000000006"] == before[b"00000000006"]  # no activity: byte-identical
    bal = {int(k): v[12:24] for k, v in final.items()}
    assert bal[3] == b"033329999964"  # 333299999.64
    assert bal[4] == b"000000000899"  # 8.99
    assert bal[8] == b"00000000000p"  # -10000000000.00 -> negative zero, the sign survives
    assert bal[9] == b"00000000089y"  # -8.99
    assert bal[10] == before[b"00000000010"][12:24]  # +0.00 added
    assert bal[11] == b"016667510009"  # 166675100.09; untruncated monthly-int would give -8333..
    for acct in (1, 2, 3, 4, 5, 7, 8, 9, 10, 11):
        key = f"{acct:011d}".encode()
        new, old = final[key], before[key]
        assert new[78:102] == b"0" * 24  # cycle credit and debit zeroed
        assert new[:12] + new[24:78] + new[102:] == old[:12] + old[24:78] + old[102:]


def test_transaction_record_format(env):
    r = cobol.run(P, "edge")
    for t in records(r.outputs["transact"], 350):
        acct = t[45:56]
        assert t[16:32] == b"010005System    "
        assert t[32:132] == b"Int. for a/c " + acct + b"\x00" * 76  # fact 5: STRING tail
        assert t[143:262] == b"000000000" + b" " * 110
        assert TS.fullmatch(t[278:304]) and t[304:330] == t[278:304]
        assert t[330:] == b"\x00" * 20  # fact 5: FILLER low-values


def expected_stdout(dataset: str) -> bytes:
    """DISPLAY of every TCATBAL record, plus the two fallback lines for each DEFAULT lookup."""
    groups = {line[:11]: line[112:122] for line in input_lines(dataset, "acctdata")}
    disc = {line[:16] for line in input_lines(dataset, "discgrp")}
    out = [b"START OF EXECUTION OF PROGRAM CBACT04C"]
    for line in input_lines(dataset, "tcatbal"):
        out.append(line)
        if groups[line[:11]] + line[11:17] not in disc:
            out += [b"DISCLOSURE GROUP RECORD MISSING", b"TRY WITH DEFAULT GROUP CODE"]
    out.append(b"END OF EXECUTION OF PROGRAM CBACT04C")
    return b"".join(line + b"\n" for line in out)


@pytest.mark.parametrize("dataset", ["edge", "edge-single", "edge-empty", "seed-001"])
def test_stdout_is_exactly_the_program_display_output(env, dataset):
    r = cobol.run(P, dataset)
    assert r.stdout.read_bytes() == expected_stdout(dataset)


def test_edge_stdout_has_three_fallbacks(env):
    r = cobol.run(P, "edge")
    assert r.stdout.read_bytes().count(b"TRY WITH DEFAULT GROUP CODE\n") == 3


def test_empty_input(env):
    r = cobol.run(P, "edge-empty")
    assert r.rc == 0
    assert r.outputs["transact"].read_bytes() == b""
    assert r.outputs["acctdata"].read_bytes() == b"".join(input_lines("edge-empty", "acctdata"))


def test_abend_output(env):
    r = cobol.run(P, "abend-missing-default")
    assert r.rc == 16
    out = r.stdout.read_bytes()
    assert out.endswith(gen.ABEND_STDOUT_TAIL.encode())
    assert out.endswith(b"ABENDING PROGRAM\nABEND +0000000999\n")
    assert b"END OF EXECUTION" not in out
    assert len(records(r.outputs["transact"], 350)) == 1


@pytest.mark.parametrize("dataset", ["seed-001", "seed-002", "seed-003"])
def test_random_datasets_run_clean(env, dataset):
    r = cobol.run(P, dataset)
    assert r.rc == 0
    accts = input_lines(dataset, "acctdata")
    final = records(r.outputs["acctdata"], 300)
    assert [a[:11] for a in final] == [a[:11] for a in accts]
    rate = {
        line[:16]: zoned.decode(line[16:22].decode(), 2, True)
        for line in input_lines(dataset, "discgrp")
    }
    groups = {a[:11]: a[112:122] for a in accts}
    tcat = input_lines(dataset, "tcatbal")
    eff = [rate.get(groups[t[:11]] + t[11:17], rate.get(b"DEFAULT   " + t[11:17])) for t in tcat]
    assert len(records(r.outputs["transact"], 350)) == sum(1 for x in eff if x != 0)


def test_unknown_dataset(env):
    with pytest.raises(ParityError, match="no dataset"):
        cobol.run(P, "nope")


def test_loader_rejects_unsorted_input(env):
    ds = paths.dataset_dir(P, "unsorted")
    shutil.copytree(paths.dataset_dir(P, "edge"), ds)
    lines = input_lines("unsorted", "acctdata")
    (ds / "acctdata.txt").write_bytes(b"".join(x + b"\n" for x in reversed(lines)))
    try:
        with pytest.raises(ParityError, match="WRITE FS="):
            cobol.run(P, "unsorted")
    finally:
        shutil.rmtree(ds)


def test_probe_fixture_reproduces(env):
    ds = paths.dataset_dir(P, "probe")
    ds.mkdir(parents=True)
    for f in PROBE.glob("*.txt"):
        shutil.copy(f, ds / f.name)
    try:
        r = cobol.run(P, "probe")
    finally:
        shutil.rmtree(ds)
    assert r.rc == 0
    assert r.outputs["acctdata"].read_bytes() == (PROBE / "acct.out").read_bytes()
    got = records(r.outputs["transact"], 350)
    want = records(PROBE / "transact.out", 350)
    assert len(got) == len(want) == 5
    for g, w in zip(got, want, strict=True):
        assert g[:278] + g[330:] == w[:278] + w[330:]
        assert TS.fullmatch(g[278:304])


def test_loader_rejects_second_card_for_an_account(env):
    """CBACT04C's alternate key has no WITH DUPLICATES: one card per account is enforced."""
    ds = paths.dataset_dir(P, "dup-card")
    shutil.copytree(paths.dataset_dir(P, "edge"), ds)
    xref = input_lines("dup-card", "cardxref")
    extra = b"9999" + xref[0][4:]  # new card number (sorts last), same account
    (ds / "cardxref.txt").write_bytes(b"".join(x + b"\n" for x in [*xref, extra]))
    try:
        # GnuCOBOL 3.2 BDB reports a duplicate unique alternate key on a sequential WRITE as 21
        with pytest.raises(ParityError, match=r"WRITE FS=2[12] 9999"):
            cobol.run(P, "dup-card")
    finally:
        shutil.rmtree(ds)


def test_unloader_fails_fast_on_a_corrupt_index(env, tmp_path, monkeypatch):
    monkeypatch.setattr(cobol, "RUN_TIMEOUT", 20)  # a regression must not hang the suite
    bad = tmp_path / "acctdata.idx"
    bad.write_bytes(b"not an index" * 100)
    with pytest.raises(ParityError, match="UL_acctdata failed"):
        cobol._helper(env / "UL_acctdata", bad, tmp_path / "acct.out", tmp_path)
    with pytest.raises(ParityError, match="OPEN FS="):
        cobol._helper(env / "UL_acctdata", tmp_path / "missing", tmp_path / "acct.out", tmp_path)


def test_run_timeout_is_a_parity_error(env, monkeypatch):
    monkeypatch.setattr(cobol, "RUN_TIMEOUT", 0.0001)
    with pytest.raises(ParityError, match="timed out"):
        cobol.run(P, "edge-single")


def test_program_killed_by_signal_is_a_parity_error(env, monkeypatch):
    real = cobol._exec

    def fake(cmd, env_, cwd):
        if Path(cmd[0]).name == P:
            return subprocess.CompletedProcess(cmd, -9, b"", b"")
        return real(cmd, env_, cwd)

    monkeypatch.setattr(cobol, "_exec", fake)
    with pytest.raises(ParityError, match="signal 9"):
        cobol.run(P, "edge-single")


def test_runtime_environment_is_pinned(env, monkeypatch):
    monkeypatch.setenv("DD_TCATBALF", "/nonexistent/tcatbal")  # would win over TCATBALF
    monkeypatch.setenv("COB_FILE_PATH", "/nonexistent")
    assert cobol.run(P, "edge-single").rc == 0
