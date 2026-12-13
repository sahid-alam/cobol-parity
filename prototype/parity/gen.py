"""Test dataset generator (CONTRACTS.md section 4).

Writes `out/<P>/datasets/<name>/<file>.txt` (line sequential, one fixed-length record per line,
sorted by primary key) plus `meta.json`. Hand-made edge datasets carry their expected results
(hand-computed, not derived from a model) under `meta["expected"]`; random datasets are
reproducible from `random.Random(seed + i)`.
"""

from __future__ import annotations

import json
import random
import shutil
from decimal import Decimal
from math import gcd
from pathlib import Path

from parity import paths, zoned
from parity.model import ParityError

# ponytail: record layouts for CBACT04C's copybooks live here until parity.layout (package C)
# exists; record lengths and keys still come from the spec and are checked on write.
PROGRAM = "CBACT04C"


def _z(value, int_digits: int, scale: int = 0, signed: bool = False) -> str:
    """Zoned field. Generator input must fit exactly: silent truncation here would hide bugs."""
    v = Decimal(value)
    if abs(v) >= 10**int_digits or v != v.quantize(Decimal(1).scaleb(-scale)):
        raise ParityError(f"gen: {value} does not fit {int_digits}.{scale}")
    if v < 0 and not signed:
        raise ParityError(f"gen: negative {value} in unsigned field")
    return zoned.encode(v, int_digits, scale, signed)


def _x(text: str, n: int) -> str:
    if len(text) > n:
        raise ParityError(f"gen: {text!r} longer than {n}")
    return text.ljust(n)


def _tcatbal(acct: int, typ: str, cat: int, bal) -> str:  # CVTRA01Y
    return _z(acct, 11) + _x(typ, 2) + _z(cat, 4) + _z(bal, 9, 2, True) + _x("", 22)


def _xref(card: str, cust: int, acct: int) -> str:  # CVACT03Y
    return _x(card, 16) + _z(cust, 9) + _z(acct, 11) + _x("", 14)


def _disc(group: str, typ: str, cat: int, rate) -> str:  # CVTRA02Y
    return _x(group, 10) + _x(typ, 2) + _z(cat, 4) + _z(rate, 4, 2, True) + _x("", 28)


def _acct(
    acct: int,
    group: str,
    bal,
    cyc_credit,
    cyc_debit,
    *,
    status: str = "Y",
    limit="5000.00",
    cash="1000.00",
    dates=("2020-01-01", "2027-01-31", "2024-01-01"),
    zipcode: str = "56001",
) -> str:  # CVACT01Y
    return (
        _z(acct, 11)
        + _x(status, 1)
        + _z(bal, 10, 2, True)
        + _z(limit, 10, 2, True)
        + _z(cash, 10, 2, True)
        + "".join(_x(d, 10) for d in dates)
        + _z(cyc_credit, 10, 2, True)
        + _z(cyc_debit, 10, 2, True)
        + _x(zipcode, 10)
        + _x(group, 10)
        + _x("", 178)
    )


def _card(acct: int) -> str:
    """Edge card numbers descend as account ids ascend: card order != account order."""
    return f"{5000 - acct:04d}{acct:012d}"


def _write(program: str, name: str, files: dict[str, list[str]], meta: dict) -> Path:
    d = paths.dataset_dir(program, name)
    d.mkdir(parents=True)
    counts = {}
    for f in paths.load_spec(program)["files"]:
        if f["role"] == "output":
            continue
        off, length = f["key"]
        recs = sorted(files[f["name"]], key=lambda r: r[off : off + length])
        keys = [r[off : off + length] for r in recs]
        if len(set(keys)) != len(keys):
            raise ParityError(f"gen: {name}/{f['name']}: duplicate primary key")
        if any(len(r) != f["length"] for r in recs):
            raise ParityError(f"gen: {name}/{f['name']}: record length is not {f['length']}")
        (d / f"{f['name']}.txt").write_bytes("".join(r + "\n" for r in recs).encode("ascii"))
        counts[f["name"]] = len(recs)
    seed = meta.pop("seed", None)
    meta = {"name": name, "seed": seed, **meta, "records": counts}
    (d / "meta.json").write_text(json.dumps(meta, indent=2) + "\n")
    return d


def _expected(parm: str, txs: list[tuple[int, str]], accts: dict[int, tuple], rc: int = 0) -> dict:
    return {
        "rc": rc,
        "transactions": [
            {
                "tran_id": f"{parm}{i:06d}",
                "acct": f"{a:011d}",
                "card": _card(a),
                "amount": amt,
            }
            for i, (a, amt) in enumerate(txs, 1)
        ],
        "accounts": {
            f"{a:011d}": {"curr_bal": b, "cyc_credit": c, "cyc_debit": d}
            for a, (b, c, d) in accts.items()
        },
    }


def _from_tables(disc, accounts, tcat) -> dict[str, list[str]]:
    return {
        "discgrp": [_disc(*r) for r in disc],
        "acctdata": [_acct(*r) for r in accounts],
        "cardxref": [_xref(_card(r[0]), 900000000 + r[0], r[0]) for r in accounts],
        "tcatbal": [_tcatbal(*r) for r in tcat],
    }


# --- edge: one dataset, every row-level edge tag, expected results computed by hand -------------

EDGE_DISC = [
    ("DEFAULT", "01", 1, "24.00"),
    ("DEFAULT", "01", 2, "99.99"),
    ("DEFAULT", "01", 3, "30.00"),
    ("DEFAULT", "01", 4, "20.00"),
    ("DEFAULT", "02", 1, "12.00"),
    ("DEFAULT", "02", 2, "7.00"),
    ("DEFAULT", "02", 3, "8.00"),
    ("GRPA", "01", 1, "18.99"),
    ("GRPA", "01", 2, "0.00"),
    ("GRPA", "01", 4, "-5.00"),  # DIS-INT-RATE is signed
    ("GRPA", "02", 1, "15.00"),  # GRPA has no 01/0003 row: per-key DEFAULT fallback
    ("GRPA", "02", 2, "0.00"),
    ("GRPA", "02", 3, "3000.00"),  # with -400000000.00 -> monthly interest overflows to -0.00
    ("GRPB", "01", 1, "1200.00"),  # with GRPB 01/0002: interest of both signs, one overflowing
    ("GRPB", "01", 2, "9999.99"),
    ("GRPMAX", "01", 1, "9999.99"),
    ("GRPMAX", "01", 2, "9999.99"),
    ("GRPMAX", "01", 3, "9999.99"),
    ("GRPMAX", "02", 1, "9999.99"),
]
# (acct, group, curr_bal, cyc_credit, cyc_debit); GRPX is absent from DISCGRP.
EDGE_ACCOUNTS = [
    (1, "GRPA", "1000.00", "777.00", "-33.30"),
    (2, "GRPX", "-50.00", "100.00", "-200.00"),
    (3, "GRPMAX", "0.00", "1.00", "-1.00"),
    (4, "GRPA", "9999999990.00", "5.00", "-5.00"),
    (5, "GRPA", "123.45", "9.99", "-9.99"),
    (6, "GRPA", "42.00", "3.00", "-4.00"),
    (7, "GRPA", "10.00", "1.00", "-2.00"),
    (8, "GRPMAX", "-9666700000.36", "2.00", "-3.00"),
    (9, "GRPA", "-9999999990.00", "4.00", "-6.00"),
    (10, "GRPA", "77.00", "7.00", "-7.00"),
    (11, "GRPB", "100.00", "12.00", "-13.00"),
    (12, "GRPA", "500.00", "11.11", "-22.22"),
]
MAX_BAL = "999999999.99"
EDGE_TCAT = [
    (1, "01", 1, "1234.56"),
    (1, "01", 2, "500.00"),
    (1, "01", 3, "40.00"),
    (1, "02", 1, "100.00"),
    (2, "01", 1, "-1234.29"),
    (2, "02", 1, "250.00"),
    (3, "01", 1, MAX_BAL),
    (3, "01", 2, MAX_BAL),
    (3, "01", 3, MAX_BAL),
    (3, "02", 1, MAX_BAL),
    (4, "01", 1, "1200.00"),
    (5, "01", 1, "-0.01"),
    (5, "01", 2, "500.00"),
    (7, "01", 1, "400.00"),
    (7, "01", 4, "100.00"),
    (7, "02", 1, "135.20"),
    (8, "01", 1, "-" + MAX_BAL),
    (8, "01", 2, "-" + MAX_BAL),
    (8, "01", 3, "-" + MAX_BAL),
    (8, "02", 1, "-" + MAX_BAL),
    (9, "01", 1, "-1200.00"),
    (9, "02", 3, "-400000000.00"),
    (10, "01", 2, "500.00"),
    (10, "02", 2, "250.00"),
    (11, "01", 1, "500000000.00"),
    (11, "01", 2, "-" + MAX_BAL),
    (12, "01", 1, "100.05"),
]
OVF = "333324999.91"  # 999999999.99 * 9999.99 / 1200 = 8333324999.9166.. -> high digit dropped
EDGE_TX = [
    (1, "19.53"),
    (1, "1.00"),
    (1, "1.25"),
    (2, "-24.68"),
    (2, "2.50"),
    (3, OVF),
    (3, OVF),
    (3, OVF),
    (3, OVF),
    (4, "18.99"),
    (5, "0.00"),
    (7, "6.33"),
    (7, "-0.41"),
    (7, "1.69"),
    (8, "-" + OVF),
    (8, "-" + OVF),
    (8, "-" + OVF),
    (8, "-" + OVF),
    (9, "-18.99"),
    (9, "-0.00"),  # TRAN-AMT stored 00000000000p (MOVE keeps the sign, fact 14)
    (11, "500000000.00"),
    (11, "-" + OVF),
    (12, "1.58"),
]
EDGE_FINAL = {
    1: ("1021.78", "0.00", "0.00"),
    2: ("-72.18", "0.00", "0.00"),
    3: ("333299999.64", "0.00", "0.00"),
    4: ("8.99", "0.00", "0.00"),
    5: ("123.45", "0.00", "0.00"),
    6: ("42.00", "3.00", "-4.00"),
    7: ("17.61", "0.00", "0.00"),
    8: ("-0.00", "0.00", "0.00"),  # stored 00000000000p: negative zero (fact 4)
    9: ("-8.99", "0.00", "0.00"),
    10: ("77.00", "0.00", "0.00"),
    11: ("166675100.09", "0.00", "0.00"),
    12: ("500.00", "11.11", "-22.22"),
}
EDGE_CASES = [
    ("trunc-boundary", [1], "1234.56 x 18.99 / 1200 = 19.536912 -> 19.53 (no ROUNDED)"),
    ("trunc-boundary", [2], "-1234.29 x 24.00 / 1200 = -24.6858 -> -24.68 (toward zero)"),
    (
        "exact-cent",
        [7],
        "400.00 x 18.99 / 1200 = 6.33 and 135.20 x 15.00 / 1200 = 1.69"
        " exactly; binary floating point gives 6.3299.. and 1.6899.. -> 6.32 and 1.68",
    ),
    ("negative-rate", [7], "100.00 x -5.00 / 1200 = -0.41666 -> -0.41"),
    ("negative-balance", [2, 8, 9], "negative category balances give negative interest"),
    ("zero-rate", [1, 5, 10], "rate 0.00: no transaction written"),
    ("zero-rate-only", [10], "every row has rate 0.00: no transaction, account still updated"),
    ("default-fallback", [1], "GRPA has no 01/0003: DEFAULT 30.00 used, 40.00 -> 1.00"),
    ("default-fallback", [2], "GRPX not in DISCGRP: DEFAULT 24.00 and 12.00 used"),
    (
        "multi-category",
        [1, 2, 3, 5, 7, 8, 9, 10, 11],
        "several category rows per account, one total",
    ),
    ("overflow-monthly-int", [3], f"8333324999.9166.. into S9(9)V99 -> {OVF}"),
    ("overflow-monthly-int", [8], f"-8333324999.9166.. into S9(9)V99 -> -{OVF}"),
    ("overflow-total-int", [3], "4 x 333324999.91 = 1333299999.64 -> 333299999.64"),
    ("overflow-total-int", [8], "4 x -333324999.91 = -1333299999.64 -> -333299999.64"),
    ("overflow-balance", [4], "9999999990.00 + 18.99 into S9(10)V99 -> 8.99"),
    ("overflow-balance", [9], "-9999999990.00 + -18.99 into S9(10)V99 -> -8.99"),
    (
        "overflow-balance",
        [8],
        "-9666700000.36 + -333299999.64 = -10000000000.00 -> -0.00"
        " (stored 00000000000p: the sign survives)",
    ),
    (
        "negative-zero-move",
        [9],
        "-400000000.00 x 3000.00 / 1200 = -1000000000.00 -> WS-MONTHLY-INT -0.00 (00000000000p);"
        " MOVE to TRAN-AMT keeps the sign, decode-then-encode would drop it",
    ),
    (
        "overflow-mixed-sign",
        [11],
        f"500000000.00 + -{OVF} (the high digit of -8333324999.91 dropped first) ="
        " 166675000.09 total, balance 166675100.09; adding the untruncated monthly interest"
        " to WS-TOTAL-INT would give -833324999.91 (same-sign overflows hide that mistake)",
    ),
    ("trunc-to-zero", [5], "-0.01 x 18.99 / 1200 = -0.000158 -> 0.00, transaction still written"),
    (
        "cycle-reset",
        [1, 2, 3, 4, 5, 7, 8, 9, 10, 11],
        "updated accounts get cycle credit/debit 0.00",
    ),
    ("no-activity", [6], "account without category rows is not rewritten"),
    ("last-account", [12], "1.58 written but the account is never updated (fact 6)"),
]


def _edge(parm: str) -> dict:
    return {
        "files": _from_tables(EDGE_DISC, EDGE_ACCOUNTS, EDGE_TCAT),
        "tags": sorted({t for t, _, _ in EDGE_CASES}),
        "description": "Hand-made edge cases with hand-computed expected results.",
        "cases": [
            {"tag": t, "accounts": [f"{a:011d}" for a in accts], "note": n}
            for t, accts, n in EDGE_CASES
        ],
        "expected": _expected(parm, EDGE_TX, EDGE_FINAL),
    }


def _edge_single(parm: str) -> dict:
    return {
        "files": _from_tables(
            [("DEFAULT", "01", 1, "24.00"), ("GRPA", "01", 1, "18.99")],
            [(1, "GRPA", "200.00", "10.00", "-10.00")],
            [(1, "01", 1, "300.00")],
        ),
        "tags": ["single-record", "last-account", "trunc-boundary"],
        "description": "One category row: its account is also the last, so the transaction"
        " (300.00 x 18.99 / 1200 = 4.7475 -> 4.74) is written but the account is unchanged.",
        "expected": _expected(parm, [(1, "4.74")], {1: ("200.00", "10.00", "-10.00")}),
    }


def _edge_empty(parm: str) -> dict:
    accounts = [(1, "GRPA", "10.00", "1.00", "-1.00"), (2, "GRPA", "-20.00", "2.00", "-2.00")]
    return {
        "files": _from_tables([("DEFAULT", "01", 1, "24.00")], accounts, []),
        "tags": ["empty-input"],
        "description": "Empty TCATBAL: no transactions, every account unchanged.",
        "expected": _expected(parm, [], {a: (b, c, d) for a, _, b, c, d in accounts}),
    }


ABEND_STDOUT_TAIL = (
    "DISCLOSURE GROUP RECORD MISSING\n"
    "TRY WITH DEFAULT GROUP CODE\n"
    "ERROR READING DEFAULT DISCLOSURE GROUP\n"
    "FILE STATUS IS: NNNN0023\n"
    "ABENDING PROGRAM\n"
    "ABEND +0000000999\n"
)


def _abend_missing_default(parm: str) -> dict:
    expected = _expected(
        parm,
        [(1, "19.53")],
        {1: ("1019.53", "0.00", "0.00"), 2: ("-50.00", "100.00", "-200.00")},
        rc=16,
    )
    expected["stdout_tail"] = ABEND_STDOUT_TAIL
    return {
        "files": _from_tables(
            [("DEFAULT", "01", 1, "24.00"), ("GRPA", "01", 1, "18.99"), ("GRPA", "01", 2, "5.00")],
            [EDGE_ACCOUNTS[0], EDGE_ACCOUNTS[1]],
            [(1, "01", 1, "1234.56"), (2, "01", 2, "100.00")],
        ),
        "tags": ["abend-missing-default"],
        "description": "No DEFAULT row for 01/0002: the program abends (rc 16) on account 2,"
        " after writing account 1's transaction and rewriting account 1.",
        "expected": expected,
    }


# --- random datasets --------------------------------------------------------------------------

GROUPS = ["GRPA", "GRPB", "GRPC", "GRPD"]
ABSENT_GROUPS = ["GRPX", "GRPY"]  # never in DISCGRP: every lookup falls back to DEFAULT
PAIRS = [(t, c) for t in ("01", "02", "03") for c in range(1, 6)]


def _cents(rng: random.Random, lo: int, hi: int) -> Decimal:
    return Decimal(rng.randint(lo, hi)).scaleb(-2)


def _rate(rng: random.Random) -> Decimal:
    r = rng.random()
    if r < 0.12:
        return Decimal("0.00")
    if r < 0.17:
        return rng.choice([Decimal("9999.99"), _cents(rng, 100000, 999999)])
    if r < 0.20:
        return -_cents(rng, 1, 2000)  # DIS-INT-RATE is signed
    return _cents(rng, 100, 3500)


def _cat_bal(rng: random.Random, rate: Decimal) -> Decimal:
    r = rng.random()
    if r < 0.12:
        # bal x rate / 1200 is a whole number of cents: exact decimal arithmetic keeps it,
        # binary floating point often lands just below and truncates a cent too low.
        rc = int(abs(rate) * 100)
        step = 120000 // gcd(rc, 120000) if rc else 1
        return Decimal(step * rng.randint(1, 50) * rng.choice((1, 1, 1, -1))).scaleb(-2)
    if r < 0.35:
        return -_cents(rng, 1, 500000)
    if r < 0.38:
        return _cents(rng, 10**10, 10**11 - 1)  # up to 999999999.99: monthly-int overflow
    return _cents(rng, 0, 2000000)


def _acct_bal(rng: random.Random) -> Decimal:
    r = rng.random()
    if r < 0.2:
        return -_cents(rng, 0, 1000000)
    if r < 0.23:
        return _cents(rng, 10**12 - 10**6, 10**12 - 1)  # near S9(10)V99 max: balance overflow
    return _cents(rng, 0, 5000000)


def _date(rng: random.Random) -> str:
    return f"{rng.randint(2010, 2027)}-{rng.randint(1, 12):02d}-{rng.randint(1, 28):02d}"


def _random(seed: int) -> dict:
    rng = random.Random(seed)
    disc = [("DEFAULT", t, c, _rate(rng)) for t, c in PAIRS]  # DEFAULT covers every pair
    for g in GROUPS:
        disc += [(g, t, c, _rate(rng)) for t, c in PAIRS if rng.random() < 0.7]
    n = rng.randint(10, 60)
    ids = sorted(rng.sample(range(1, 10**11), n))
    cards = rng.sample(range(4 * 10**15, 5 * 10**15), n)
    active = [i == 0 or rng.random() >= 0.1 for i in range(n)]
    rates = {(g, t, c): rate for g, t, c, rate in disc}
    files = {
        "discgrp": [_disc(*r) for r in disc],
        "acctdata": [],
        "cardxref": [],
        "tcatbal": [],
    }
    for acct, card, act in zip(ids, cards, active, strict=True):
        group = rng.choice(GROUPS * 3 + ABSENT_GROUPS)
        files["acctdata"].append(
            _acct(
                acct,
                group,
                _acct_bal(rng),
                _cents(rng, 1, 500000),
                -_cents(rng, 1, 500000),
                status=rng.choice("YYYN"),
                limit=_cents(rng, 0, 10**8),
                cash=_cents(rng, 0, 10**7),
                dates=(_date(rng), _date(rng), _date(rng)),
                zipcode=f"{rng.randint(0, 99999):05d}",
            )
        )
        files["cardxref"].append(_xref(str(card), rng.randint(1, 10**9 - 1), acct))
        if act:
            for t, c in sorted(rng.sample(PAIRS, rng.randint(1, 5))):
                rate = rates.get((group, t, c), rates[("DEFAULT", t, c)])
                files["tcatbal"].append(_tcatbal(acct, t, c, _cat_bal(rng, rate)))
    return {
        "files": files,
        "seed": seed,
        "tags": ["random"],
        "description": f"Random dataset, random.Random({seed}).",
    }


def generate(program: str, count: int = 20, seed: int = 1) -> list[Path]:
    """Regenerate every dataset of `program`; same arguments give byte-identical files."""
    if program.upper() != PROGRAM:
        raise ParityError(f"gen: no data generator for {program}")
    program = program.upper()
    parm = paths.load_spec(program)["parm_date"]
    for stale in ("datasets", "runs"):  # runs of the old datasets would be misleading
        shutil.rmtree(paths.program_dir(program) / stale, ignore_errors=True)
    built = {
        "edge": _edge(parm),
        "edge-single": _edge_single(parm),
        "edge-empty": _edge_empty(parm),
        "abend-missing-default": _abend_missing_default(parm),
    }
    built |= {f"seed-{i:03d}": _random(seed + i) for i in range(1, count + 1)}
    return [_write(program, name, ds.pop("files"), ds) for name, ds in built.items()]
