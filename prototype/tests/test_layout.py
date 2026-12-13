import re
import shutil
import subprocess
from collections import Counter
from decimal import Decimal
from pathlib import Path

import pytest

from parity import layout, paths, zoned
from parity.layout import (
    Field,
    ancestors,
    map_lines,
    parse_pic,
    record_layout,
    storage_size,
    tokenize,
)
from parity.model import ParityError

FIX = Path(__file__).parent / "fixtures"
needs_cobc = pytest.mark.skipif(
    shutil.which("cobc") is None, reason="GnuCOBOL (cobc) not installed"
)

# Hand-verified from the copybooks (CVTRA01Y, CVACT03Y, CVACT01Y, CVTRA02Y, CVTRA05Y):
# (name, offset, length, kind, int_digits, scale, signed)
EXPECTED = {
    "tcatbal": [
        ("TRANCAT-ACCT-ID", 0, 11, "zoned", 11, 0, False),
        ("TRANCAT-TYPE-CD", 11, 2, "alpha", 0, 0, False),
        ("TRANCAT-CD", 13, 4, "zoned", 4, 0, False),
        ("TRAN-CAT-BAL", 17, 11, "zoned", 9, 2, True),
        ("FILLER", 28, 22, "alpha", 0, 0, False),
    ],
    "cardxref": [
        ("XREF-CARD-NUM", 0, 16, "alpha", 0, 0, False),
        ("XREF-CUST-ID", 16, 9, "zoned", 9, 0, False),
        ("XREF-ACCT-ID", 25, 11, "zoned", 11, 0, False),
        ("FILLER", 36, 14, "alpha", 0, 0, False),
    ],
    "acctdata": [
        ("ACCT-ID", 0, 11, "zoned", 11, 0, False),
        ("ACCT-ACTIVE-STATUS", 11, 1, "alpha", 0, 0, False),
        ("ACCT-CURR-BAL", 12, 12, "zoned", 10, 2, True),
        ("ACCT-CREDIT-LIMIT", 24, 12, "zoned", 10, 2, True),
        ("ACCT-CASH-CREDIT-LIMIT", 36, 12, "zoned", 10, 2, True),
        ("ACCT-OPEN-DATE", 48, 10, "alpha", 0, 0, False),
        ("ACCT-EXPIRAION-DATE", 58, 10, "alpha", 0, 0, False),
        ("ACCT-REISSUE-DATE", 68, 10, "alpha", 0, 0, False),
        ("ACCT-CURR-CYC-CREDIT", 78, 12, "zoned", 10, 2, True),
        ("ACCT-CURR-CYC-DEBIT", 90, 12, "zoned", 10, 2, True),
        ("ACCT-ADDR-ZIP", 102, 10, "alpha", 0, 0, False),
        ("ACCT-GROUP-ID", 112, 10, "alpha", 0, 0, False),
        ("FILLER", 122, 178, "alpha", 0, 0, False),
    ],
    "discgrp": [
        ("DIS-ACCT-GROUP-ID", 0, 10, "alpha", 0, 0, False),
        ("DIS-TRAN-TYPE-CD", 10, 2, "alpha", 0, 0, False),
        ("DIS-TRAN-CAT-CD", 12, 4, "zoned", 4, 0, False),
        ("DIS-INT-RATE", 16, 6, "zoned", 4, 2, True),
        ("FILLER", 22, 28, "alpha", 0, 0, False),
    ],
    "transact": [
        ("TRAN-ID", 0, 16, "alpha", 0, 0, False),
        ("TRAN-TYPE-CD", 16, 2, "alpha", 0, 0, False),
        ("TRAN-CAT-CD", 18, 4, "zoned", 4, 0, False),
        ("TRAN-SOURCE", 22, 10, "alpha", 0, 0, False),
        ("TRAN-DESC", 32, 100, "alpha", 0, 0, False),
        ("TRAN-AMT", 132, 11, "zoned", 9, 2, True),
        ("TRAN-MERCHANT-ID", 143, 9, "zoned", 9, 0, False),
        ("TRAN-MERCHANT-NAME", 152, 50, "alpha", 0, 0, False),
        ("TRAN-MERCHANT-CITY", 202, 50, "alpha", 0, 0, False),
        ("TRAN-MERCHANT-ZIP", 252, 10, "alpha", 0, 0, False),
        ("TRAN-CARD-NUM", 262, 16, "alpha", 0, 0, False),
        ("TRAN-ORIG-TS", 278, 26, "alpha", 0, 0, False),
        ("TRAN-PROC-TS", 304, 26, "alpha", 0, 0, False),
        ("FILLER", 330, 20, "alpha", 0, 0, False),
    ],
}
LENGTHS = {"tcatbal": 50, "cardxref": 50, "acctdata": 300, "discgrp": 50, "transact": 350}


# ---------------------------------------------------------------- pure functions (no cobc)


@pytest.mark.parametrize(
    ("pic", "category", "int_digits", "scale", "signed", "size"),
    [
        ("X(16)", "alpha", 0, 0, False, 16),
        ("XX", "alpha", 0, 0, False, 2),
        ("X", "alpha", 0, 0, False, 1),
        ("9(11)", "numeric", 11, 0, False, 11),
        ("999", "numeric", 3, 0, False, 3),
        ("S9(09)V99", "numeric", 9, 2, True, 11),
        ("S9(10)V99", "numeric", 10, 2, True, 12),
        ("V9(3)", "numeric", 0, 3, False, 3),
        ("s9(4)v9(2)", "numeric", 4, 2, True, 6),
        ("-ZZZ,ZZZ,ZZZ.ZZ", "edited", 0, 0, False, 15),
        ("ZZ,ZZ9.9", "edited", 0, 0, False, 8),
    ],
)
def test_parse_pic(pic, category, int_digits, scale, signed, size):
    p = parse_pic(pic)
    assert (p.category, p.int_digits, p.scale, p.signed, p.size) == (
        category,
        int_digits,
        scale,
        signed,
        size,
    )


@pytest.mark.parametrize(
    ("pic", "usage", "size"),
    [
        ("S9(9)V99", "DISPLAY", 11),
        ("S9(9)V99", "COMP-3", 6),  # 11 digits // 2 + 1
        ("9(4)", "COMP-3", 3),
        ("S9(4)", "COMP", 2),
        ("S9(9)", "COMP", 4),
        ("9(10)", "COMP", 8),
        ("9(18)", "COMP-5", 8),
    ],
)
def test_storage_size(pic, usage, size):
    assert storage_size(parse_pic(pic), usage) == size


def test_parse_pic_rejects_scaling_and_junk():
    with pytest.raises(ParityError):
        parse_pic("9(3)PP")
    with pytest.raises(ParityError):
        parse_pic("X(")


def test_map_lines_follows_line_directives():
    text = "\n".join(
        [
            '#line 1 "/x/MAIN.cbl"',
            "#area_a",
            "",  # line 1 (blank, comment removed)
            " ID DIVISION.",  # line 2, area A
            '#line 1 "/x/CPY.cpy"',
            " 01 A PIC X.",  # copybook line 1, included at main line 3
            '#line 3 "/x/MAIN.cbl"',
            "",  # line 3: rest of the COPY line
            " MOVE 1 TO A.",  # line 4
        ]
    )
    lines = map_lines(text)
    assert [(sl.file, sl.line, sl.src_line, sl.area_a) for sl in lines] == [
        ("/x/MAIN.cbl", 2, 2, True),
        ("/x/CPY.cpy", 1, 3, False),
        ("/x/MAIN.cbl", 4, 4, False),
    ]


def test_tokenize_literals_periods_and_operators():
    lines = map_lines(
        '#line 1 "/x/M.cbl"\n'
        " DISPLAY 'IT''S A \"TEST\"'  X'00'. MOVE A, B TO C.\n"
        " IF K NOT= P NEXT SENTENCE.\n"
        " 05 F PIC -ZZZ,ZZ9.99. 05 G PIC 9(3)V99 VALUE 1.5.\n"
    )
    assert [t.text for t in tokenize(lines)] == [
        "DISPLAY", "'IT''S A \"TEST\"'", "X'00'", ".", "MOVE", "A", "B", "TO", "C", ".",
        "IF", "K", "NOT=", "P", "NEXT", "SENTENCE", ".",
        "05", "F", "PIC", "-ZZZ,ZZ9.99", ".", "05", "G", "PIC", "9(3)V99", "VALUE", "1.5", ".",
    ]  # fmt: skip


# ---------------------------------------------------------------- copybooks through cobc


@needs_cobc
@pytest.mark.parametrize("file", list(EXPECTED))
def test_record_layout_matches_hand_verified(file):
    fields = record_layout("CBACT04C", file)
    got = [(f.name, f.offset, f.length, f.kind, f.int_digits, f.scale, f.signed) for f in fields]
    assert got == EXPECTED[file]
    assert sum(f.length for f in fields) == LENGTHS[file]
    assert all(isinstance(f, Field) and f.pic for f in fields)


@needs_cobc
def test_record_layout_spot_checks():
    tran = {f.name: f for f in record_layout("cbact04c", "transact")}
    amt = tran["TRAN-AMT"]
    assert (amt.offset, amt.length, amt.signed, amt.scale, amt.pic) == (
        132,
        11,
        True,
        2,
        "S9(09)V99",
    )
    ts = tran["TRAN-ORIG-TS"]
    assert (ts.offset, ts.offset + ts.length) == (278, 304)
    acct = {f.name: f for f in record_layout("CBACT04C", "acctdata")}
    assert (acct["ACCT-CURR-BAL"].offset, acct["ACCT-CURR-BAL"].length) == (12, 12)


def _decode(rec: bytes, f: Field):
    raw = rec[f.offset : f.offset + f.length].decode("latin-1")
    return zoned.decode(raw, f.scale, f.signed) if f.kind == "zoned" else raw


@needs_cobc
def test_layout_decodes_real_gnucobol_output():
    """Offsets checked against bytes CBACT04C wrote under GnuCOBOL (tests/fixtures/probe)."""
    fields = record_layout("CBACT04C", "transact")
    data = (FIX / "probe" / "transact.out").read_bytes()
    assert len(data) % 350 == 0
    rec = {f.name: _decode(data[:350], f) for f in fields if f.name != "FILLER"}
    assert rec["TRAN-ID"] == "2022071800000001"
    assert rec["TRAN-TYPE-CD"] == "01" and rec["TRAN-CAT-CD"] == Decimal(5)
    assert rec["TRAN-SOURCE"] == "System    "
    assert rec["TRAN-DESC"].startswith("Int. for a/c 00000000001\0")
    assert rec["TRAN-AMT"] == Decimal("19.53")
    assert re.fullmatch(r"\d{4}-\d\d-\d\d-\d\d\.\d\d\.\d\d\.\d{6}", rec["TRAN-ORIG-TS"])
    assert data[330:350] == b"\0" * 20
    acct = {f.name: f for f in record_layout("CBACT04C", "acctdata")}
    first = (FIX / "probe" / "acct.out").read_bytes()[:300]
    assert _decode(first, acct["ACCT-ID"]) == Decimal(1)
    assert _decode(first, acct["ACCT-GROUP-ID"]).rstrip() == "GRPA"


@needs_cobc
def test_strict_layout_rejects_unsupported_items():
    lines = layout.preprocess(FIX / "parse" / "QREC.cpy", FIX / "parse")
    roots, _ = layout.parse_data(tokenize(lines))
    by_name = {r.name: r for r in roots}
    with pytest.raises(ParityError, match="REDEFINES/OCCURS"):
        layout.strict_fields(by_name["ORD-REC"])
    with pytest.raises(ParityError, match="edited PIC"):
        layout.strict_fields(by_name["OUT-LINE"])
    # the tolerant tree still sizes everything: 8+6+1+7+8+5+2+3*3
    assert by_name["ORD-REC"].length == 46


@needs_cobc
def test_record_layout_checks_spec_length(monkeypatch):
    spec = {"copybooks": "spike/carddemo/app/cpy", "cobc_flags": ["-std=ibm"]}
    bad = {"copybook": "CVTRA02Y", "record": "DIS-GROUP-RECORD", "length": 49}
    monkeypatch.setattr(layout, "load_spec", lambda program: spec)
    monkeypatch.setattr(layout, "spec_file", lambda program, file: bad)
    with pytest.raises(ParityError, match="50 bytes, spec says 49"):
        record_layout("FAKE", "discgrp")


def test_missing_copybook_is_a_parity_error(tmp_path):
    with pytest.raises(ParityError, match="not found"):
        layout.find_copybook(tmp_path, "NOPE")


# ---------------------------------------------------------------- measured against GnuCOBOL


def _wrap(stmt: str) -> list[str]:
    out, line = [], "           "
    for w in stmt.split():
        if len(line) + len(w) + 1 > 71:
            out.append(line)
            line = "             "
        line += w + " "
    return [*out, line]


def measure(src: Path, copybooks: Path | None, tmp: Path) -> tuple[dict, dict]:
    """Offsets/lengths layout.py computes vs. what GnuCOBOL allocates, for every addressable
    item of every WORKING-STORAGE/FILE record whose offsets layout.py claims to know."""
    toks = tokenize(layout.preprocess(src, copybooks))
    us = [t.u for t in toks]
    data = next(k for k in range(len(us)) if us[k : k + 2] == ["DATA", "DIVISION"])
    proc = next(k for k in range(len(us)) if us[k : k + 2] == ["PROCEDURE", "DIVISION"])
    roots, _ = layout.parse_data(toks[data + 2 : proc])
    root_names = Counter(r.name for r in roots)
    expect, body = {}, []
    for r in roots:
        if r.section not in ("WORKING-STORAGE", "FILE") or root_names[r.name] > 1:
            continue
        if r.name == "FILLER" or any(it.problems for it in r.walk()):
            continue
        dup = Counter(it.name for it in r.walk())
        for it in r.walk():
            if it.name == "FILLER" or dup[it.name] > 1 or any(a.occurs for a in ancestors(it)):
                continue
            q = it.name if it is r else f"{it.name} OF {r.name}"
            n = len(expect)
            expect[f"{r.name}.{it.name}"] = (it.offset - r.offset, it.length)
            for stmt in (
                f"SET ZZP0 TO ADDRESS OF {r.name}",
                f"SET ZZP1 TO ADDRESS OF {q}",
                "COMPUTE ZZOFF = ZZP1N - ZZP0N",
                f"MOVE FUNCTION BYTE-LENGTH({q}) TO ZZLEN",
                f"DISPLAY '{n}' ' ' ZZOFF ' ' ZZLEN",
            ):
                body += _wrap(stmt)
    text = src.read_text().splitlines()
    ws = next(t.src_line for t in toks if t.u == "WORKING-STORAGE")
    decls = [
        "       01 ZZP0 USAGE POINTER.",
        "       01 ZZP0N REDEFINES ZZP0 PIC S9(18) COMP-5.",
        "       01 ZZP1 USAGE POINTER.",
        "       01 ZZP1N REDEFINES ZZP1 PIC S9(18) COMP-5.",
        "       01 ZZOFF PIC 9(9).",
        "       01 ZZLEN PIC 9(9).",
    ]
    prog = [*text[:ws], *decls, *text[ws : toks[proc].src_line - 1]]
    prog += ["       PROCEDURE DIVISION.", *body, "           STOP RUN."]
    probe = tmp / "PROBE.cbl"
    probe.write_text("\n".join(prog) + "\n")
    inc = ["-I", str(copybooks)] if copybooks else []
    res = subprocess.run(
        ["cobc", "-x", "-std=ibm", *inc, "-o", str(tmp / "probe"), str(probe)],
        capture_output=True,
        text=True,
    )
    assert res.returncode == 0, res.stderr
    out = subprocess.run([str(tmp / "probe")], check=True, capture_output=True, text=True)
    names = list(expect)
    got = {}
    for line in out.stdout.splitlines():
        n, off, ln = line.split()
        got[names[int(n)]] = (int(off), int(ln))
    return expect, got


CARDDEMO = paths.REPO / "spike" / "carddemo" / "app"


@needs_cobc
@pytest.mark.parametrize(
    ("src", "copybooks", "minimum"),
    [
        (FIX / "parse" / "SIZES.cbl", None, 35),
        (FIX / "parse" / "QUIRKP.cbl", FIX / "parse", 20),
        (FIX / "parse" / "review" / "PICS.cbl", None, 3),
        (CARDDEMO / "cbl" / "CBACT04C.cbl", CARDDEMO / "cpy", 80),
    ],
    ids=["SIZES", "QUIRKP", "PICS", "CBACT04C"],
)
def test_layout_matches_gnucobol_allocation(src, copybooks, minimum, tmp_path):
    expect, got = measure(src, copybooks, tmp_path)
    assert len(expect) >= minimum
    assert got == expect


@needs_cobc
def test_unsupported_items_make_offsets_unknown():
    pics = FIX / "parse" / "review" / "PICS.cbl"
    roots, _ = layout.parse_data(tokenize(layout.preprocess(pics)))
    by = {r.name: r for r in roots}
    problems = " | ".join(p for it in by["R1"].walk() for p in it.problems)
    for what in ("COMP-6", "COMP-X", "SYNC", "'P'", "national", "BINARY-LONG"):
        assert what in problems, what
    assert any("larger item" in p for it in by["R2"].walk() for p in it.problems)
    assert not any(it.problems for it in by["R3"].walk())
    with pytest.raises(ParityError):
        layout.strict_fields(by["R1"])
    sl_cpy = FIX / "parse" / "review" / "SL.cpy"
    sl = layout.parse_data(tokenize(layout.preprocess(sl_cpy)))[0][0]
    sizes = [(it.name, it.length) for it in sl.children]
    assert sizes == [("SL-AMT", 5), ("SL-AMT2", 4), ("SL-X", 4)]
    with pytest.raises(ParityError, match="SIGN clause"):
        layout.strict_fields(sl)
