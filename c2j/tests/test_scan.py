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


def test_inline_cards_procs_and_members(tmp_path: Path):
    from c2j.scan import expand_procs

    steps = parse_jcl(
        "//J JOB\n//S1 EXEC PGM=SORT\n//SORTIN DD DSN=A.B,DISP=SHR\n//SORTOUT DD DSN=C.D(+1),\n"
        "//    DISP=(NEW,CATLG)\n//SYSIN DD *\n SORT FIELDS=(1,5,CH,A)\n/*\n"
        "//S2 EXEC PROC=P\n//X1.IN DD DSN=E.F\n")
    assert steps[0].inline["SYSIN"].strip() == "SORT FIELDS=(1,5,CH,A)"
    assert steps[0].creates == ["C.D"]
    proc = parse_jcl("//P PROC\n//X1 EXEC PGM=IDCAMS\n//IN DD DSN=NULLFILE\n//SYSIN DD DSN=&LIB(MEM)\n")
    out = expand_procs(steps, {"P": proc})
    assert (out[1].program, out[1].dds["IN"], out[1].members["SYSIN"]) == ("IDCAMS", "E.F", "MEM")
