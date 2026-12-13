"""Java side: build the runtime and reference translation, compile candidates, run them on a
dataset (CONTRACTS.md sections 6-7).

`build` runs `mvn package` for runtime + app and skips it when no source changed. Candidates (an
AI translation, a planted fault) are one source file compiled with javac against the runtime jar
into `out/<P>/impl/<impl>/classes`. `run` starts one JVM per dataset with the spec's DD names
pointing at the dataset's line-sequential files, like the COBOL side's environment.
"""

from __future__ import annotations

import hashlib
import os
import shutil
import subprocess
import tempfile
import time
from pathlib import Path

from parity import paths
from parity.model import ParityError, RunResult

JAVA = paths.PROTO / "java"
RUNTIME_JAR = JAVA / "runtime" / "target" / "cobol-runtime-0.1.0.jar"
APP_JAR = JAVA / "app" / "target" / "cobol-app-0.1.0.jar"
# impl "c2j": the whole-repo converter's build (one jar, its own runtime), checked as a black box.
C2J_DEFAULT = paths.REPO / "examples" / "carddemo-java" / "target" / "app.jar"
C2J_JAR = Path(os.environ.get("PARITY_C2J_JAR", C2J_DEFAULT))
C2J_PACKAGE = "com.modernized.carddemo.programs"
STAMP = JAVA / "app" / "target" / ".parity-build-hash"
BUILD_TIMEOUT = 600  # mvn package, first run downloads plugins
COMPILE_TIMEOUT = 120
RUN_TIMEOUT = 60
# Startup flags only: they make a short-lived JVM start faster and change no program behaviour.
JVM_FLAGS = ["-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-Xshare:auto"]


def _tool(name: str) -> str:
    exe = shutil.which(name)
    if exe is None:
        raise ParityError(f"{name} not found on PATH (Java 21 and Maven are needed)")
    return exe


def _fingerprint() -> str:
    h = hashlib.sha256()
    files = sorted(
        p
        for p in JAVA.rglob("*")
        if p.is_file() and "target" not in p.relative_to(JAVA).parts and p.name != ".DS_Store"
    )
    for p in files:
        h.update(f"{p.relative_to(JAVA)}\n".encode())
        h.update(hashlib.sha256(p.read_bytes()).digest())
    return h.hexdigest()


def build() -> Path:
    """`mvn package` (tests skipped) of runtime + app; returns the runtime jar. Rebuilds only when a
    file under java/ changed or a jar is missing."""
    mvn = _tool("mvn")
    digest = _fingerprint()
    if (
        STAMP.is_file()
        and STAMP.read_text() == digest
        and RUNTIME_JAR.is_file()
        and APP_JAR.is_file()
    ):
        return RUNTIME_JAR
    STAMP.unlink(missing_ok=True)
    cmd = [mvn, "-B", "-q", "package", "-DskipTests"]
    try:
        proc = subprocess.run(cmd, cwd=JAVA, capture_output=True, text=True, timeout=BUILD_TIMEOUT)
    except subprocess.TimeoutExpired as e:
        raise ParityError(f"mvn package timed out after {BUILD_TIMEOUT}s") from e
    if proc.returncode != 0 or not RUNTIME_JAR.is_file() or not APP_JAR.is_file():
        raise ParityError(f"mvn package failed (rc {proc.returncode}):\n{proc.stdout}{proc.stderr}")
    STAMP.write_text(digest)
    return RUNTIME_JAR


def classes_dir(program: str, impl: str) -> Path:
    return paths.program_dir(program) / "impl" / impl / "classes"


def _main_class(program: str, impl: str = "reference") -> str:
    if impl == "c2j":  # c2j names each class after its program: CBACT04C -> Cbact04c
        return f"{C2J_PACKAGE}.{program.capitalize()}"
    return paths.load_spec(program)["java_main"]


def compile_candidate(program: str, impl: str, source: Path) -> Path:
    """javac one candidate source against the runtime jar into impl/<impl>/classes (wiped first,
    so a failed compile never leaves stale classes behind). Returns the classes dir."""
    if impl == "reference":
        raise ParityError("the reference is built by Maven, not compiled as a candidate")
    source = Path(source)
    if not source.is_file():
        raise ParityError(f"candidate source not found: {source}")
    jar = build()
    out = classes_dir(program, impl)
    shutil.rmtree(out, ignore_errors=True)
    out.mkdir(parents=True)
    cmd = [_tool("javac"), "--release", "21", "-encoding", "UTF-8", "-nowarn"]
    cmd += ["-cp", str(jar), "-d", str(out), str(source)]
    try:
        proc = subprocess.run(cmd, capture_output=True, text=True, timeout=COMPILE_TIMEOUT)
    except subprocess.TimeoutExpired as e:
        raise ParityError(f"javac timed out after {COMPILE_TIMEOUT}s on {source.name}") from e
    if proc.returncode != 0:
        shutil.rmtree(out, ignore_errors=True)
        raise ParityError(
            f"javac failed for {impl} ({source.name}, rc {proc.returncode}):\n"
            f"{proc.stderr}{proc.stdout}"
        )
    main = _main_class(program)
    if not (out / (main.replace(".", "/") + ".class")).is_file():
        shutil.rmtree(out, ignore_errors=True)
        raise ParityError(f"{source.name} compiled but does not define {main}")
    return out


def _unframe(data: bytes, length: int, out_dir: Path, name: str) -> bytes:
    """c2j ends every fixed-length record with a newline; COBOL writes none. Strip them only when
    every record is exactly `length` bytes plus a newline, and record that we did, so the field
    diffs show content, not a one-byte shift. Any other layout is compared as written."""
    n, step = len(data), length + 1
    if n and n % step == 0 and all(data[i - 1] == 0x0A for i in range(step, n + 1, step)):
        note = f"{name}: {n // step} newline record terminators removed before comparing\n"
        with open(out_dir / "framing.txt", "a") as fh:
            fh.write(note)
        return b"".join(data[i : i + length] for i in range(0, n, step))
    return data


def _classpath(program: str, impl: str) -> str:
    if impl == "reference":
        return os.pathsep.join([str(RUNTIME_JAR), str(APP_JAR)])
    if impl == "c2j":
        if not C2J_JAR.is_file():
            raise ParityError(f"no c2j build at {C2J_JAR} (mvn package it, or set PARITY_C2J_JAR)")
        return str(C2J_JAR)
    classes = classes_dir(program, impl)
    if not classes.is_dir():
        raise ParityError(f"no compiled Java for impl {impl!r}: {classes} (compile it first)")
    return os.pathsep.join([str(RUNTIME_JAR), str(classes)])


def _env(extra: dict[str, str]) -> dict[str, str]:
    # Same hygiene as cobol.run (DD_/dd_ overrides, COB_ settings, locale), plus the variables a
    # JVM picks up on its own (extra options, a stray classpath).
    drop = ("DD_", "dd_", "COB_", "LC_", "LANG", "JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS")
    drop += ("JDK_JAVA_OPTIONS", "CLASSPATH")
    env = {k: v for k, v in os.environ.items() if not k.startswith(drop)}
    return env | {"LC_ALL": "C"} | extra


def dataset_digest(program: str, dataset: str) -> str:
    """Hash of every file in the dataset dir: a run must never change its inputs."""
    h = hashlib.sha256()
    for p in sorted(paths.dataset_dir(program, dataset).rglob("*")):
        if p.is_file():
            h.update(f"{p.name}\n".encode())
            h.update(hashlib.sha256(p.read_bytes()).digest())
    return h.hexdigest()


def check_unchanged(program: str, dataset: str, before: str, who: str) -> None:
    if dataset_digest(program, dataset) != before:
        raise ParityError(f"{who} changed the input files of dataset {dataset!r}: regenerate it")


def run(program: str, dataset: str, impl: str = "reference") -> RunResult:
    """Run one Java implementation on one dataset. A non-zero rc (abend, crash) is a result.

    Like cobol.run, the program only ever sees copies: inputs are copied into a fresh temp dir
    outside out/, the DD names point there, and the outputs are copied back to the run dir.
    """
    spec = paths.load_spec(program)
    build()
    src = paths.dataset_dir(program, dataset)
    if not src.is_dir():
        raise ParityError(f"no dataset {dataset!r} for {program} (run gen first)")
    side = f"java:{impl}"
    cmd = [_tool("java"), *JVM_FLAGS, "-cp", _classpath(program, impl), _main_class(program, impl)]
    cmd.append(spec["parm_date"])
    out_dir = paths.run_dir(program, dataset, side)
    shutil.rmtree(out_dir, ignore_errors=True)
    out_dir.mkdir(parents=True)
    before = dataset_digest(program, dataset)
    outputs: dict[str, Path] = {}
    with tempfile.TemporaryDirectory(prefix="parity-java-") as t:
        tmp = Path(t)
        env: dict[str, str] = {}
        for f in spec["files"]:
            if f["role"] in ("input", "in-out"):
                infile = src / f"{f['name']}.txt"
                if not infile.is_file():
                    raise ParityError(f"dataset {dataset!r} has no {infile.name}")
                env[f["dd"]] = str(shutil.copyfile(infile, tmp / infile.name))
            if "output" in f:
                env[f.get("java_output_env", f["dd"])] = str(tmp / f["output"])
        start = time.perf_counter()
        try:
            proc = subprocess.run(
                cmd, env=_env(env), cwd=tmp, capture_output=True, timeout=RUN_TIMEOUT
            )
        except subprocess.TimeoutExpired as e:
            raise ParityError(f"java {impl} timed out after {RUN_TIMEOUT}s on {dataset}") from e
        seconds = time.perf_counter() - start
        if proc.returncode < 0:
            err = proc.stderr.decode(errors="replace")
            raise ParityError(f"java {impl} killed by signal {-proc.returncode}:\n{err}")
        for f in spec["files"]:
            if "output" in f:
                produced, dest = tmp / f["output"], out_dir / f["output"]
                if impl == "c2j" and f["role"] == "in-out" and not produced.is_file():
                    # ponytail: c2j rewrites an in-out file in place, so that copy is its output
                    produced = tmp / f"{f['name']}.txt"
                # an output the program never opened is reported as empty, as in cobol.run
                data = produced.read_bytes() if produced.is_file() else b""
                if impl == "c2j":
                    data = _unframe(data, f["length"], out_dir, f["name"])
                dest.write_bytes(data)
                outputs[f["name"]] = dest
    check_unchanged(program, dataset, before, f"java {impl}")
    stdout = out_dir / "stdout.txt"
    stdout.write_bytes(proc.stdout)
    (out_dir / "stderr.txt").write_bytes(proc.stderr)
    (out_dir / "rc.txt").write_text(f"{proc.returncode}\n")
    return RunResult(
        program=spec["program"],
        dataset=dataset,
        side=side,
        rc=proc.returncode,
        seconds=seconds,
        run_dir=out_dir,
        outputs=outputs,
        stdout=stdout,
    )
