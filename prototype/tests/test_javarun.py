import shutil
import subprocess

import pytest

from parity import faults, gen, javarun, paths
from parity.model import ParityError

P = "CBACT04C"
JAVA_TOOLS = all(shutil.which(t) for t in ("java", "javac", "mvn"))
needs_java = pytest.mark.skipif(not JAVA_TOOLS, reason="needs java, javac and mvn on PATH")


# --- build caching, against a fake Maven tree (never touches java/*/target) ---------------------


@pytest.fixture
def fake_tree(tmp_path, monkeypatch):
    java = tmp_path / "java"
    (java / "runtime" / "src").mkdir(parents=True)
    (java / "pom.xml").write_text("<project/>")
    (java / "runtime" / "src" / "A.java").write_text("class A {}")
    target = java / "app" / "target"
    monkeypatch.setattr(javarun, "JAVA", java)
    monkeypatch.setattr(javarun, "RUNTIME_JAR", java / "runtime" / "target" / "rt.jar")
    monkeypatch.setattr(javarun, "APP_JAR", target / "app.jar")
    monkeypatch.setattr(javarun, "STAMP", target / ".parity-build-hash")
    monkeypatch.setattr(javarun, "_tool", lambda name: name)
    calls, result = [], {"rc": 0}

    def fake_mvn(cmd, **kw):
        calls.append(cmd)
        assert kw["cwd"] == java and cmd[-2:] == ["package", "-DskipTests"]
        if result["rc"] == 0:
            for jar in (javarun.RUNTIME_JAR, javarun.APP_JAR):
                jar.parent.mkdir(parents=True, exist_ok=True)
                jar.write_text("jar")
        return subprocess.CompletedProcess(cmd, result["rc"], "mvn says no", "")

    monkeypatch.setattr(javarun.subprocess, "run", fake_mvn)
    return java, calls, result


def test_build_runs_maven_only_when_sources_change(fake_tree):
    java, calls, _ = fake_tree
    assert javarun.build() == javarun.RUNTIME_JAR and len(calls) == 1
    assert javarun.build() == javarun.RUNTIME_JAR and len(calls) == 1  # cached
    (javarun.APP_JAR.parent / "other.class").write_text("x")  # target/ is not a source
    javarun.build()
    assert len(calls) == 1
    (java / "runtime" / "src" / "A.java").write_text("class A { int x; }")
    javarun.build()
    assert len(calls) == 2  # a source changed
    javarun.APP_JAR.unlink()
    javarun.build()
    assert len(calls) == 3  # a jar is missing


def test_build_failure_is_a_parity_error(fake_tree):
    *_, result = fake_tree
    result["rc"] = 1
    with pytest.raises(ParityError, match=r"mvn package failed[\s\S]*mvn says no"):
        javarun.build()
    assert not javarun.STAMP.exists()


# --- javac and runs (real JVM; the real jars are built once and then cached) --------------------


@needs_java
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


@pytest.fixture
def out(tmp_path, monkeypatch):
    monkeypatch.setattr(paths, "OUT", tmp_path)
    gen.generate(P, count=0)
    return tmp_path


@needs_java
def test_run_writes_the_run_files(out):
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


VANDAL = """package com.cobolparity.app;
import java.nio.file.*;
public final class Cbact04c {
  public static void main(String[] args) throws Exception {
    // an OPEN I-O reading: write the account file back in place
    Files.writeString(Path.of(System.getenv("ACCTFILE")), "vandalised\\n");
    Files.writeString(Path.of(System.getenv("TCATBALF")), "");
    System.out.println(Path.of(System.getenv("ACCTFILE")).toAbsolutePath());
  }
}
"""


@needs_java
def test_candidate_cannot_change_the_dataset(out, tmp_path):
    src = tmp_path / "vandal" / "Cbact04c.java"
    src.parent.mkdir()
    src.write_text(VANDAL)
    javarun.compile_candidate(P, "translated", src)
    before = javarun.dataset_digest(P, "edge")
    r = javarun.run(P, "edge", "translated")
    assert r.rc == 0
    assert javarun.dataset_digest(P, "edge") == before  # it only wrote to copies
    where = r.stdout.read_text().strip()
    assert str(paths.OUT) not in where  # the copies live outside out/


@needs_java
def test_hash_guard_fires_when_a_dataset_changes(out, monkeypatch):
    real = javarun.subprocess.run

    def run_then_tamper(*a, **kw):
        result = real(*a, **kw)
        acct = paths.dataset_dir(P, "edge-single") / "acctdata.txt"
        acct.write_bytes(acct.read_bytes().replace(b"GRPA", b"GRPZ"))
        return result

    monkeypatch.setattr(javarun.subprocess, "run", run_then_tamper)
    with pytest.raises(ParityError, match="changed the input files of dataset 'edge-single'"):
        javarun.run(P, "edge-single")
