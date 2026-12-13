import json
import re
import shutil
from pathlib import Path

import pytest

from parity import paths
from parity.layout import map_lines, record_layout, tokenize
from parity.model import ParityError
from parity.parse import DEFAULT_FLAGS, _split_paragraphs, parse, parse_source

pytestmark = pytest.mark.skipif(
    shutil.which("cobc") is None, reason="GnuCOBOL (cobc) not installed"
)

FIX = Path(__file__).parent / "fixtures" / "parse"
CARDDEMO = paths.REPO / "spike" / "carddemo" / "app"
CPY = CARDDEMO / "cpy"
SRC = CARDDEMO / "cbl" / "CBACT04C.cbl"
BATCH = sorted((CARDDEMO / "cbl").glob("CB*.cbl"))
NOT_COMPILING = {"CBEXPORT", "CBIMPORT"}  # 'EXPORT-SEQUENCE-NUM' is not defined (cobc 3.2)

PARAGRAPHS = [
    "MAIN",
    "0000-TCATBALF-OPEN",
    "0100-XREFFILE-OPEN",
    "0200-DISCGRP-OPEN",
    "0300-ACCTFILE-OPEN",
    "0400-TRANFILE-OPEN",
    "1000-TCATBALF-GET-NEXT",
    "1050-UPDATE-ACCOUNT",
    "1100-GET-ACCT-DATA",
    "1110-GET-XREF-DATA",
    "1200-GET-INTEREST-RATE",
    "1200-A-GET-DEFAULT-INT-RATE",
    "1300-COMPUTE-INTEREST",
    "1300-B-WRITE-TX",
    "1400-COMPUTE-FEES",
    "9000-TCATBALF-CLOSE",
    "9100-XREFFILE-CLOSE",
    "9200-DISCGRP-CLOSE",
    "9300-ACCTFILE-CLOSE",
    "9400-TRANFILE-CLOSE",
    "Z-GET-DB2-FORMAT-TIMESTAMP",
    "9999-ABEND-PROGRAM",
    "9910-DISPLAY-IO-STATUS",
]


@pytest.fixture(scope="module")
def result(tmp_path_factory):
    with pytest.MonkeyPatch.context() as mp:
        mp.setattr(paths, "OUT", tmp_path_factory.mktemp("out"))
        r = parse("CBACT04C")
        written = json.loads((paths.program_dir("CBACT04C") / "parse.json").read_text())
    assert written == r
    return r


def source_lines(path: Path = SRC) -> list[str]:
    return path.read_text(errors="replace").splitlines()


def rule(result, kind: str, pattern: str) -> dict:
    hits = [r for r in result["rules"] if r["kind"] == kind and re.search(pattern, r["text"])]
    assert len(hits) == 1, (kind, pattern, [r["text"] for r in result["rules"]])
    return hits[0]


# ---------------------------------------------------------------- CBACT04C


def test_top_level_schema(result):
    assert result["program"] == "CBACT04C"
    assert result["source"] == "spike/carddemo/app/cbl/CBACT04C.cbl"
    assert result["lines"] == len(source_lines()) == 652
    for key in ("files", "records", "paragraphs", "call_graph", "rules", "assumptions"):
        assert key in result


def test_files(result):
    files = {f["select"]: f for f in result["files"]}
    assert list(files) == [
        "TCATBAL-FILE",
        "XREF-FILE",
        "ACCOUNT-FILE",
        "DISCGRP-FILE",
        "TRANSACT-FILE",
    ]
    want = {
        # select: (assign, organization, access, record_key, alternate_keys, open_mode, length)
        "TCATBAL-FILE": ("TCATBALF", "INDEXED", "SEQUENTIAL", "FD-TRAN-CAT-KEY", [], "INPUT", 50),
        "XREF-FILE": (
            "XREFFILE",
            "INDEXED",
            "RANDOM",
            "FD-XREF-CARD-NUM",
            ["FD-XREF-ACCT-ID"],
            "INPUT",
            50,
        ),
        "ACCOUNT-FILE": ("ACCTFILE", "INDEXED", "RANDOM", "FD-ACCT-ID", [], "I-O", 300),
        "DISCGRP-FILE": ("DISCGRP", "INDEXED", "RANDOM", "FD-DISCGRP-KEY", [], "INPUT", 50),
        "TRANSACT-FILE": ("TRANSACT", "SEQUENTIAL", "SEQUENTIAL", None, [], "OUTPUT", 350),
    }
    for name, (assign, org, access, key, alt, mode, length) in want.items():
        f = files[name]
        got = (f["assign"], f["organization"], f["access"], f["record_key"])
        assert got == (assign, org, access, key), name
        assert (f["alternate_keys"], f["open_mode"], f["length"]) == (alt, mode, length), name
    assert files["TCATBAL-FILE"]["status"] == "TCATBALF-STATUS"
    assert files["TCATBAL-FILE"]["fd_record"] == "FD-TRAN-CAT-BAL-RECORD"


def test_records_agree_with_layout(result):
    """parse.json (whole program through cobc -E) and record_layout (copybook alone) are two
    independent paths to the same offsets."""
    keys = ("name", "offset", "length", "kind", "int_digits", "scale", "signed")
    for spec_file in paths.load_spec("CBACT04C")["files"]:
        parsed = [tuple(f[k] for k in keys) for f in result["records"][spec_file["record"]]]
        laid = [
            tuple(getattr(f, k) for k in keys) for f in record_layout("CBACT04C", spec_file["name"])
        ]
        assert parsed == laid, spec_file["name"]


def test_records_cover_redefines_88_and_binary(result):
    recs = result["records"]
    appl = recs["APPL-RESULT"][0]
    assert (appl["usage"], appl["kind"], appl["length"]) == ("COMP", "binary", 4)
    assert [c["name"] for c in appl["conditions"]] == ["APPL-AOK", "APPL-EOF"]
    redef = recs["FILLER@151"]  # 01 FILLER REDEFINES DB2-FORMAT-TS
    assert redef[0]["redefines"] == "DB2-FORMAT-TS"
    assert sum(f["length"] for f in redef) == 26
    assert recs["EXTERNAL-PARMS"][1]["name"] == "PARM-DATE"
    assert recs["EXTERNAL-PARMS"][1]["offset"] == 2  # after PARM-LENGTH S9(04) COMP


def test_paragraphs_and_line_numbers(result):
    paras = result["paragraphs"]
    assert [p["name"] for p in paras] == PARAGRAPHS
    lines = source_lines()
    for p in paras[1:]:
        assert lines[p["line"] - 1].strip() == p["name"] + ".", p["name"]
    assert paras[0]["line"] == 180 and "PROCEDURE DIVISION" in lines[179]
    by_name = {p["name"]: p for p in paras}
    assert by_name["1300-COMPUTE-INTEREST"]["performs"] == ["1300-B-WRITE-TX"]
    compute = [s for s in by_name["1300-COMPUTE-INTEREST"]["statements"] if s["verb"] == "COMPUTE"]
    assert compute[0]["line"] == 464
    assert compute[0]["text"] == "COMPUTE WS-MONTHLY-INT = (TRAN-CAT-BAL * DIS-INT-RATE) / 1200"


def test_every_statement_line_points_at_its_verb(result):
    lines = source_lines()
    n = 0
    for p in result["paragraphs"]:
        for s in p["statements"]:
            first = s["text"].split()[0]
            assert first in lines[s["line"] - 1].upper(), (p["name"], s)
            n += 1
    assert n > 200


def test_call_graph(result):
    edges = {tuple(e) for e in result["call_graph"]}
    assert ("MAIN", "0000-TCATBALF-OPEN") in edges
    assert ("MAIN", "1050-UPDATE-ACCOUNT") in edges
    assert ("1200-GET-INTEREST-RATE", "1200-A-GET-DEFAULT-INT-RATE") in edges
    assert ("1300-B-WRITE-TX", "Z-GET-DB2-FORMAT-TIMESTAMP") in edges
    names = {p["name"] for p in result["paragraphs"]}
    assert all(a in names and b in names for a, b in edges)


def test_required_rules(result):
    rules = result["rules"]
    assert [r["id"] for r in rules] == [f"R{i}" for i in range(1, len(rules) + 1)]
    assert [r["line"] for r in rules] == sorted(r["line"] for r in rules)
    kinds = {"compute", "condition", "fallback", "control-break", "io", "quirk"}
    assert {r["kind"] for r in rules} <= kinds
    for r in rules:
        assert (
            r["summary"]
            and r["semantics"]
            and r["paragraph"] in {p["name"] for p in result["paragraphs"]}
        )

    brk = rule(result, "control-break", r"TRANCAT-ACCT-ID")
    assert (brk["paragraph"], brk["line"]) == ("MAIN", 194)
    assert "WS-LAST-ACCT-NUM" in brk["summary"]
    assert "MOVE 0 TO WS-TOTAL-INT" in brk["semantics"]

    interest = rule(result, "compute", r"\(TRAN-CAT-BAL \* DIS-INT-RATE\) / 1200")
    assert (interest["paragraph"], interest["line"]) == ("1300-COMPUTE-INTEREST", 464)
    assert "truncated" in interest["semantics"] and "no ROUNDED" in interest["semantics"]
    assert "2 decimals" in interest["semantics"] and "no ON SIZE ERROR" in interest["semantics"]

    zero = rule(result, "condition", r"DIS-INT-RATE NOT = 0")
    assert "1300-COMPUTE-INTEREST" in zero["summary"] and "= 0" in zero["semantics"]

    default = rule(result, "fallback", r"DISCGRP-STATUS = '23'")
    assert "'DEFAULT'" in default["summary"] and "DISCGRP-FILE" in default["summary"]
    assert default["paragraph"] == "1200-GET-INTEREST-RATE"

    tran_id = rule(result, "compute", r"STRING PARM-DATE .*INTO TRAN-ID")
    assert "16 of 16" in tran_id["semantics"] and "WS-TRANID-SUFFIX" in tran_id["semantics"]
    desc = rule(result, "compute", r"STRING 'Int\. for a/c ' ACCT-ID .*INTO TRAN-DESC")
    assert "24 of 100" in desc["semantics"] and "76 bytes" in desc["semantics"]

    update = rule(result, "io", r"REWRITE FD-ACCTFILE-REC")
    for part in ("ADD WS-TOTAL-INT TO ACCT-CURR-BAL", "MOVE 0 TO ACCT-CURR-CYC-CREDIT",
                 "MOVE 0 TO ACCT-CURR-CYC-DEBIT", "ACCOUNT-FILE"):  # fmt: skip
        assert part in update["summary"]
    bal = rule(result, "compute", r"ADD WS-TOTAL-INT TO ACCT-CURR-BAL")
    assert "10 integer places" in bal["semantics"]
    rule(result, "io", r"WRITE FD-TRANFILE-REC FROM TRAN-RECORD")


def test_last_account_quirk(result):
    q = rule(result, "quirk", r"ELSE PERFORM 1050-UPDATE-ACCOUNT")
    assert (q["paragraph"], q["line"]) == ("MAIN", 219)
    assert source_lines()[218].strip() == "ELSE"
    assert "never" in q["summary"] and "last TRANCAT-ACCT-ID group" in q["summary"]
    assert "ADD WS-TOTAL-INT TO ACCT-CURR-BAL" in q["semantics"]
    assert sum(r["kind"] == "quirk" for r in result["rules"]) == 1


def test_boilerplate_is_counted_not_emitted(result):
    skipped = result["rules_skipped"]
    assert skipped["status_checks"] >= 10
    assert "0000-TCATBALF-OPEN" in skipped["boilerplate_paragraphs"]
    assert "9999-ABEND-PROGRAM" in skipped["boilerplate_paragraphs"]
    assert not any("APPL-RESULT" in r["text"] for r in result["rules"])
    assert all(r["kind"] == "fallback" for r in result["rules"] if "STATUS" in r["text"])


def test_assumptions(result):
    text = "\n".join(result["assumptions"])
    assert "CEE3ABD" in text and "CURRENT-DATE" in text


# ---------------------------------------------------------------- generic behaviour


def test_synthetic_program_quirk_only_where_unreachable():
    r = parse_source(FIX / "QUIRKP.cbl", FIX)
    quirks = [x for x in r["rules"] if x["kind"] == "quirk"]
    assert len(quirks) == 1  # WS-STATE can be 'B', so its ELSE is live
    assert (quirks[0]["line"], quirks[0]["paragraph"]) == (42, "MAIN")
    assert "300-FINISH" in quirks[0]["text"]
    brk = [x for x in r["rules"] if x["kind"] == "control-break"]
    assert len(brk) == 1 and "ORD-CUST" in brk[0]["summary"]
    avg = next(x for x in r["rules"] if x["text"].startswith("COMPUTE WS-AVG"))
    assert "rounded half away from zero to 1 decimals" in avg["semantics"]
    assert "ON SIZE ERROR: target unchanged" in avg["semantics"]
    assert "sign is lost" in avg["semantics"]
    files = {f["select"]: f for f in r["files"]}
    assert files["ORDER-FILE"]["access"] == "DYNAMIC"
    assert files["ORDER-FILE"]["alternate_keys"] == ["FD-ORD-CUST"]
    assert files["OUT-FILE"]["open_mode"] == "OUTPUT"


def test_synthetic_program_format_handling():
    r = parse_source(FIX / "QUIRKP.cbl", FIX)
    assert r["records"]["WS-BANNER"][0]["value"] == "'ORDER SUMMARY REPORT FOR CUSTOMERS'"
    ord_rec = {f["name"]: f for f in r["records"]["ORD-REC"]}
    assert ord_rec["ORD-YYYY"]["redefines"] == "ORD-DATE" and ord_rec["ORD-YYYY"]["offset"] == 22
    assert (ord_rec["ORD-PACKED"]["kind"], ord_rec["ORD-PACKED"]["length"]) == ("packed", 5)
    assert (ord_rec["ORD-QTY"]["occurs"], ord_rec["ORD-QTY"]["offset"]) == (3, 37)
    lines = source_lines(FIX / "QUIRKP.cbl")
    for p in r["paragraphs"]:
        for s in p["statements"]:
            assert s["text"].split()[0] in lines[s["line"] - 1], s
    when = [s for p in r["paragraphs"] for s in p["statements"] if s["verb"] == "WHEN"]
    assert when[0]["text"] == "WHEN 'R' | 'S'"


@pytest.mark.parametrize("src", BATCH, ids=[p.stem for p in BATCH])
def test_other_carddemo_batch_programs(src):
    if src.stem in NOT_COMPILING:
        with pytest.raises(ParityError, match="does not compile"):
            parse_source(src, CPY)
        return
    r = parse_source(src, CPY)
    assert r["program"] == src.stem
    assert r["files"] and r["paragraphs"]
    lines = source_lines(src)
    for p in r["paragraphs"][1:]:
        assert lines[p["line"] - 1].split()[0].rstrip(".") == p["name"]
    for p in r["paragraphs"]:
        for s in p["statements"]:
            if "copybook" not in s:
                assert s["text"].split()[0] in lines[s["line"] - 1].upper(), (p["name"], s)
    if src.stem != "CBACT04C":
        assert not [x for x in r["rules"] if x["kind"] == "quirk"]


def test_missing_source_is_a_parity_error(tmp_path):
    with pytest.raises(ParityError):
        parse_source(tmp_path / "NOPE.cbl")


def test_no_quirk_when_flag_can_change_unseen():
    r = parse_source(FIX / "QUIRKL.cbl", FIX)
    assert not [x for x in r["rules"] if x["kind"] == "quirk"]
    notes = "\n".join(r["assumptions"])
    assert "LK-FLAG cannot be bounded" in notes and "WS-FLAG cannot be bounded" in notes


def test_paragraphs_found_without_area_a_markers():
    """Fallback for cobc builds that do not emit '#area_a'."""
    text = '#line 1 "/x/P.cbl"\n MOVE 1 TO A.\n 100-FIRST.\n EXIT.\n 200-B SECTION.\n GOBACK.\n'
    paras = _split_paragraphs(tokenize(map_lines(text)), 1)
    assert [(p["name"], p["line"]) for p in paras] == [
        ("MAIN", 1),
        ("100-FIRST", 2),
        ("200-B", 4),
    ]


# ---------------------------------------------------------------- reviewer probes

REVIEW = FIX / "review"
NO_QUIRK = ["QALL", "QGRPV", "QINIT", "QNUMTR", "QREN", "QSECT", "QTHRU", "QTHRU88", "QTRUNC",
            "QVARY", "VCALL", "VINIT", "VMOVEG", "VNEGOR", "VREAD", "VSET88", "VSETF"]  # fmt: skip


def review(name: str, flags: tuple[str, ...] = DEFAULT_FLAGS) -> dict:
    return parse_source(REVIEW / f"{name}.cbl", REVIEW, flags)


@pytest.mark.parametrize("name", NO_QUIRK)
def test_reviewer_programs_claim_no_unreachable_branch(name):
    assert not [x for x in review(name)["rules"] if x["kind"] == "quirk"]


def test_unstructured_programs_skip_the_analysis_with_an_assumption():
    assert "skipped: the program uses SECTION" in "\n".join(review("QSECT")["assumptions"])
    assert "skipped: the program uses THRU" in "\n".join(review("QTHRU")["assumptions"])


def test_genuinely_dead_branch_is_still_found():
    assert [x["kind"] for x in review("LOWER")["rules"]] == ["quirk"]


def test_unsupported_programs_raise():
    with pytest.raises(ParityError, match="nested programs"):
        review("NESTED")
    with pytest.raises(ParityError, match="EXEC"):
        review("SQL")
    assert [p["name"] for p in review("FREE", (*DEFAULT_FLAGS, "-free"))["paragraphs"]] == [
        "MAIN-PARA",
        "OTHER-PARA",
    ]


def test_record_field_arithmetic_is_a_compute_rule_not_a_counter():
    assert rule(review("ADD25"), "compute", r"^ADD 25 TO OUT-FEE$")
    r = review("RMODE")
    assert "ROUNDED MODE IS NEAREST-EVEN" in rule(r, "compute", r"MODE IS")["semantics"]
    assert rule(r, "compute", r"^ADD 7 TO OUT-CNT$")


def test_binary_targets_make_no_truncation_claim():
    sem = rule(review("BINT"), "compute", r"OUT-QTY")["semantics"]
    assert "silently dropped" not in sem and "USAGE COMP" in sem


def test_procedure_copybook_statements_point_at_the_copy_line():
    stmts = [s for p in review("CPYR")["paragraphs"] for s in p["statements"]]
    copied = [s for s in stmts if "copybook" in s]
    # copybook name case follows the filesystem (macOS is case-insensitive, Linux is not)
    assert [(s["line"], s["copybook"].upper(), s["copybook_line"]) for s in copied] == [
        (13, "PCPY.CPY", 1),
        (13, "PCPY.CPY", 2),
    ]
    assert source_lines(REVIEW / "CPYR.cbl")[12].strip().startswith("COPY PCPY")


def test_unsupported_layouts_mark_offsets_unknown():
    r = review("PICS")
    for key in ("R1", "R2"):
        assert all(f.get("offset_unknown") and "offset" not in f for f in r["records"][key])
    assert "offset" in r["records"]["R3"][0]
    notes = "\n".join(r["assumptions"])
    assert "R1: offsets unknown" in notes and "R2: offsets unknown" in notes
    r = review("SIGNREC")  # SIGN only: sizes are right, the sign position is not modelled
    assert all(f.get("offset_unknown") for f in r["records"]["SL-REC"])
    assert "SL-REC: offsets unknown (SL-AMT: SIGN clause" in "\n".join(r["assumptions"])


def test_negated_or_condition_is_described_as_always_true():
    r = parse_source(FIX / "NEGOR.cbl", FIX)
    assert "always true" in rule(r, "condition", r"NOT = 'A' OR 'B'")["semantics"]
    assert (
        "IN-CODE = 'C' these actions are skipped" in rule(r, "condition", r"NOT = 'C'")["semantics"]
    )
    assert not [x for x in r["rules"] if x["kind"] == "fallback"]  # AT END only sets EOF
