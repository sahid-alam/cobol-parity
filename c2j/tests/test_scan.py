from pathlib import Path

from c2j.convert import extract_java
from c2j.scan import class_name, parse_jcl, scan

CBL = """       IDENTIFICATION DIVISION.
       PROGRAM-ID. HELLO.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT IN-FILE ASSIGN TO INFILE.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
           COPY WSREC.
       PROCEDURE DIVISION.
           CALL 'SUBPGM' USING WS-A.
           EXEC CICS XCTL PROGRAM('MENU') END-EXEC.
           STOP RUN.
"""


def test_scan(tmp_path: Path):
    (tmp_path / "cbl").mkdir()
    (tmp_path / "cpy").mkdir()
    (tmp_path / "jcl").mkdir()
    (tmp_path / "cbl/HELLO.cbl").write_text(CBL)
    (tmp_path / "cpy/WSREC.cpy").write_text("       01 WS-A PIC X(10).\n")
    (tmp_path / "jcl/RUN.jcl").write_text(
        "//RUNJOB JOB (X)\n//STEP1 EXEC PGM=HELLO,PARM='2022'\n//INFILE DD DSN=MY.DATA.FILE,\n//    DISP=SHR\n")
    cb = scan(tmp_path)
    (p,) = cb.programs
    assert p.id == "HELLO" and p.kind == "cics"
    assert p.calls == ["MENU", "SUBPGM"]
    assert p.files == ["INFILE"] and p.copybooks == ["WSREC"] and not p.missing_copybooks
    step = cb.jobs["RUNJOB"][0]
    assert (step.program, step.parm, step.dds) == ("HELLO", "2022", {"INFILE": "MY.DATA.FILE"})


def test_names_and_extract():
    assert class_name("CBACT04C") == "Cbact04c" and class_name("CO-SGN00C") == "CoSgn00c"
    code = extract_java("x\n```java\npackage a.b;\npublic final class Foo {}\n```\n", "c.d", "Foo")
    assert code.startswith("package c.d;")


def test_jcl_continuation():
    steps = parse_jcl("//J JOB\n//S EXEC PGM=X\n//A DD DSN=A.B,\n//      DISP=SHR\n//B DD DSN=C.D(+1)\n")
    assert steps[0].dds == {"A": "A.B", "B": "C.D"}
