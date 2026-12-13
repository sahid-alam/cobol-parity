import shutil

import pytest

from parity import faults, gen, javarun, paths
from parity.model import ParityError

P = "CBACT04C"
pytestmark = pytest.mark.skipif(
    not all(shutil.which(t) for t in ("java", "javac", "mvn")),
    reason="needs java, javac and mvn on PATH",
)


def test_build_is_cached():
    jar = javarun.build()
    assert jar == javarun.RUNTIME_JAR and jar.is_file() and javarun.APP_JAR.is_file()
    stamp, mtime = javarun.STAMP.read_text(), javarun.APP_JAR.stat().st_mtime_ns
    assert javarun.build() == jar
    assert javarun.STAMP.read_text() == stamp
    assert javarun.APP_JAR.stat().st_mtime_ns == mtime  # mvn did not run again


def test_build_reruns_when_the_stamp_is_stale(monkeypatch):
    javarun.build()
    calls = []
    real = javarun.subprocess.run
    monkeypatch.setattr(javarun.subprocess, "run", lambda *a, **k: calls.append(a) or real(*a, **k))
    javarun.STAMP.write_text("stale")
    javarun.build()
    assert len(calls) == 1 and "package" in calls[0][0]
    assert javarun.STAMP.read_text() == javarun._fingerprint()


def test_compile_candidate_error_path(tmp_path, monkeypatch):
    monkeypatch.setattr(paths, "OUT", tmp_path)
    good = tmp_path / "Cbact04c.java"
    good.write_text(faults.reference_source(P).read_text())
    classes = javarun.compile_candidate(P, "translated", good)
    assert (classes / "com/cobolparity/app/Cbact04c.class").is_file()

    bad = tmp_path / "bad" / "Cbact04c.java"
    bad.parent.mkdir()
    bad.write_text("package com.cobolparity.app;\npublic final class Cbact04c { int x = ; }\n")
    with pytest.raises(ParityError, match=r"javac failed[\s\S]*error"):
        javarun.compile_candidate(P, "translated", bad)
    assert not classes.exists()  # no stale classes from the earlier good compile

    other = tmp_path / "Other.java"
    other.write_text("package com.cobolparity.app;\npublic final class Other {}\n")
    with pytest.raises(ParityError, match=r"does not define com\.cobolparity\.app\.Cbact04c"):
        javarun.compile_candidate(P, "translated", other)
    with pytest.raises(ParityError, match="not found"):
        javarun.compile_candidate(P, "translated", tmp_path / "missing.java")


def test_run_writes_the_run_files(tmp_path, monkeypatch):
    monkeypatch.setattr(paths, "OUT", tmp_path)
    gen.generate(P, count=0)
    r = javarun.run(P, "edge-single")
    assert (r.side, r.rc, r.dataset) == ("java:reference", 0, "edge-single")
    assert r.run_dir == paths.run_dir(P, "edge-single", "java:reference")
    names = {p.name for p in r.run_dir.iterdir()}
    assert names == {"transact.out", "acct.out", "stdout.txt", "stderr.txt", "rc.txt"}
    assert (r.run_dir / "rc.txt").read_text() == "0\n"
    assert len(r.outputs["transact"].read_bytes()) == 350
    assert len(r.outputs["acctdata"].read_bytes()) == 300
    assert r.stdout.read_bytes().endswith(b"END OF EXECUTION OF PROGRAM CBACT04C\n")
    with pytest.raises(ParityError, match="no compiled Java"):
        javarun.run(P, "edge-single", "translated")
    with pytest.raises(ParityError, match="no dataset"):
        javarun.run(P, "nope")
