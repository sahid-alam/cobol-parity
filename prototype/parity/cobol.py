"""GnuCOBOL side: build the reference program and run it on a dataset (CONTRACTS.md section 6).

`build` compiles driver + program + extra_cobol into one executable, plus one executable per
loader/unloader, into `out/<P>/bin/`, and skips the work when nothing changed. `run` loads the
dataset's line-sequential files into fresh indexed files in a temp dir, runs the program with
the spec's DD environment names, unloads the in-out files and copies the outputs to the run dir.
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

STAMP = ".build-hash"
BUILD_TIMEOUT = 300  # seconds per cobc call
RUN_TIMEOUT = 60  # seconds per loader/program/unloader: fail fast instead of hanging


def _targets(spec: dict) -> dict[str, list[Path]]:
    """Executable name -> COBOL sources. The driver comes first: `cobc -x` makes it the main."""
    targets = {
        spec["program"]: [
            paths.resolve(spec["driver"]),
            paths.resolve(spec["source"]),
            *map(paths.resolve, spec.get("extra_cobol", [])),
        ]
    }
    for f in spec["files"]:
        for kind in ("loader", "unloader"):
            if kind in f:
                src = paths.resolve(f[kind])
                targets[src.stem] = [src]
    return targets


def _fingerprint(spec: dict, targets: dict[str, list[Path]], copybooks: Path) -> str:
    h = hashlib.sha256()
    version = subprocess.run(["cobc", "--version"], capture_output=True, text=True).stdout
    h.update(version.encode())
    h.update(repr(spec.get("cobc_flags", [])).encode())
    files = sorted({s for srcs in targets.values() for s in srcs})
    files += sorted(p for p in copybooks.iterdir() if p.is_file())
    for name, srcs in sorted(targets.items()):
        h.update(f"{name}={[str(s) for s in srcs]}\n".encode())
    for p in files:
        if not p.is_file():
            raise ParityError(f"COBOL source not found: {p}")
        h.update(f"{p}\n".encode())
        h.update(hashlib.sha256(p.read_bytes()).digest())
    return h.hexdigest()


def build(program: str) -> Path:
    """Compile into out/<P>/bin and return that dir; rebuilds only when a source changed."""
    if shutil.which("cobc") is None:
        raise ParityError("cobc (GnuCOBOL) not found on PATH")
    spec = paths.load_spec(program)
    copybooks = paths.resolve(spec["copybooks"])
    if not copybooks.is_dir():
        raise ParityError(f"copybook dir not found: {copybooks} (git submodule update --init?)")
    targets = _targets(spec)
    digest = _fingerprint(spec, targets, copybooks)
    bin_dir = paths.program_dir(program) / "bin"
    stamp = bin_dir / STAMP
    if (
        stamp.is_file()
        and stamp.read_text() == digest
        and all((bin_dir / name).is_file() for name in targets)
    ):
        return bin_dir
    bin_dir.mkdir(parents=True, exist_ok=True)
    stamp.unlink(missing_ok=True)
    flags = spec.get("cobc_flags", [])
    for name, srcs in targets.items():
        cmd = ["cobc", "-x", *flags, "-I", str(copybooks), "-o", name, *map(str, srcs)]
        try:
            proc = subprocess.run(
                cmd, cwd=bin_dir, capture_output=True, text=True, timeout=BUILD_TIMEOUT
            )
        except subprocess.TimeoutExpired as e:
            raise ParityError(f"cobc timed out after {BUILD_TIMEOUT}s on {name}") from e
        if proc.returncode != 0:
            raise ParityError(
                f"cobc failed for {name} (rc {proc.returncode}):\n{proc.stderr}{proc.stdout}"
            )
    stamp.write_text(digest)
    return bin_dir


def _exec(cmd: list[str], env: dict[str, str], cwd: Path) -> subprocess.CompletedProcess:
    # GnuCOBOL resolves ASSIGN names via DD_<name>, dd_<name>, then <name>: drop the first two.
    # Inherited COB_* runtime settings and the locale could change behaviour: drop/pin them.
    drop = ("DD_", "dd_", "COB_", "LC_", "LANG")
    full = {k: v for k, v in os.environ.items() if not k.startswith(drop)}
    full |= {"LC_ALL": "C"} | env
    try:
        return subprocess.run(cmd, env=full, cwd=cwd, capture_output=True, timeout=RUN_TIMEOUT)
    except subprocess.TimeoutExpired as e:
        raise ParityError(f"{Path(cmd[0]).name} timed out after {RUN_TIMEOUT}s") from e


def _helper(exe: Path, infile: Path, outfile: Path, tmp: Path) -> None:
    """Run a loader/unloader; they report bad writes (order, duplicates) only on stdout."""
    proc = _exec([str(exe)], {"INFILE": str(infile), "OUTFILE": str(outfile)}, tmp)
    out = proc.stdout.decode(errors="replace") + proc.stderr.decode(errors="replace")
    if proc.returncode != 0 or "WRITE FS=" in out:
        raise ParityError(f"{exe.name} failed on {infile.name} (rc {proc.returncode}):\n{out}")


def run(program: str, dataset: str) -> RunResult:
    """Run the COBOL program on one dataset; a non-zero rc (abend) is a result, not an error."""
    spec = paths.load_spec(program)
    bin_dir = build(program)
    src = paths.dataset_dir(program, dataset)
    if not src.is_dir():
        raise ParityError(f"no dataset {dataset!r} for {program} (run gen first)")
    out_dir = paths.run_dir(program, dataset, "cobol")
    shutil.rmtree(out_dir, ignore_errors=True)
    out_dir.mkdir(parents=True)
    outputs: dict[str, Path] = {}
    with tempfile.TemporaryDirectory(prefix="parity-cobol-") as t:
        tmp = Path(t)
        env, unload = {}, []
        for f in spec["files"]:
            if f["organization"] == "indexed":
                infile, idx = src / f"{f['name']}.txt", tmp / f"{f['name']}.idx"
                if not infile.is_file():
                    raise ParityError(f"dataset {dataset!r} has no {infile.name}")
                _helper(bin_dir / Path(f["loader"]).stem, infile, idx, tmp)
                env[f["dd"]] = str(idx)
                if "unloader" in f:
                    unload.append((f, idx))
            elif f["role"] == "output":
                env[f["dd"]] = str(tmp / f["output"])
            else:  # ponytail: sequential inputs not needed by any spec yet
                raise ParityError(f"{f['name']}: unsupported {f['organization']} {f['role']}")
        start = time.perf_counter()
        proc = _exec([str(bin_dir / spec["program"]), spec["parm_date"]], env, tmp)
        seconds = time.perf_counter() - start
        if proc.returncode < 0:
            err = proc.stderr.decode(errors="replace")
            raise ParityError(f"{spec['program']} killed by signal {-proc.returncode}:\n{err}")
        for f, idx in unload:
            _helper(bin_dir / Path(f["unloader"]).stem, idx, tmp / f["output"], tmp)
        for f in spec["files"]:
            if "output" in f:
                produced, dest = tmp / f["output"], out_dir / f["output"]
                # ponytail: an output the program never opened is reported as empty
                dest.write_bytes(produced.read_bytes() if produced.is_file() else b"")
                outputs[f["name"]] = dest
    stdout = out_dir / "stdout.txt"
    stdout.write_bytes(proc.stdout)
    (out_dir / "stderr.txt").write_bytes(proc.stderr)
    (out_dir / "rc.txt").write_text(f"{proc.returncode}\n")
    return RunResult(
        program=spec["program"],
        dataset=dataset,
        side="cobol",
        rc=proc.returncode,
        seconds=seconds,
        run_dir=out_dir,
        outputs=outputs,
        stdout=stdout,
    )
