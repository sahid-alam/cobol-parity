"""Runtime smoke test of the converted application: run every JCL job on the seeded sample data (in a
scratch copy, so data/ is untouched) and attribute any Java exception to the program that threw it."""

from __future__ import annotations

import re
import shutil
import subprocess
import tempfile
from dataclasses import dataclass, field
from pathlib import Path

from c2j.scan import Codebase


@dataclass
class JobRun:
    job: str
    rc: int
    status: str  # ok | abend | crash | timeout | no-data
    crashed: list[str] = field(default_factory=list)  # program ids
    trace: str = ""
    tail: str = ""


def runnable_jobs(cb: Codebase, ok: set[str], data: Path) -> list[str]:
    jobs = []
    for job, steps in cb.jobs.items():
        if any(s.program in ok for s in steps):
            jobs.append(job)
    return jobs


def program_dds(cb: Codebase, prog: str, data: Path) -> dict[str, Path]:
    """DD -> seeded data file for the first JCL step that runs `prog` (inputs that exist only)."""
    for steps in cb.jobs.values():
        for s in steps:
            if s.program == prog:
                return {dd: data / f"{dsn}.txt" for dd, dsn in s.dds.items()
                        if (data / f"{dsn}.txt").exists()}
    return {}


def _order(cb: Codebase, jobs: list[str]) -> list[str]:
    """Batch-cycle order: a job that creates (DISP=NEW/MOD) or rewrites a dataset runs before jobs that
    only read it. Readers of nothing produced run first; ties keep the scan order."""
    produced = {j: {d for s in cb.jobs[j] for d in s.creates} for j in jobs}
    reads = {j: {d for s in cb.jobs[j] for d in s.dds.values()} - produced[j] for j in jobs}
    ordered, left = [], list(jobs)
    while left:
        ready = [j for j in left if not any(reads[j] & produced[o] for o in left if o != j)]
        nxt = ready[0] if ready else left[0]
        ordered.append(nxt)
        left.remove(nxt)
    return ordered


def _classify(text: str, rc: int, package: str, cls_to_prog: dict[str, str]) -> tuple[str, list[str], str]:
    crashed = []
    if re.search(r"Exception in thread|^\s+at ", text, re.M):
        for m in re.finditer(rf"at {re.escape(package)}\.(\w+)\.", text):
            pid = cls_to_prog.get(m[1])
            if pid and pid not in crashed:
                crashed.append(pid)
                break
        status = "crash"
    elif "ABEND" in text or rc >= 8:
        status = "abend"
    else:
        status = "ok"
    trace = "\n".join(ln for ln in text.splitlines()
                      if "Exception" in ln or ln.strip().startswith("at "))[:3000]
    return status, crashed, trace


def run_jobs(cb: Codebase, out: Path, package: str, ok: set[str], timeout: int = 90) -> list[JobRun]:
    """One batch cycle on a scratch copy of data/: every job in dependency order, then a second pass for
    jobs that abended (their input may have been produced by a later job in the first pass)."""
    jar = (out / "target/app.jar").resolve()
    cls_to_prog = {p.cls: p.id for p in cb.programs}
    order = _order(cb, runnable_jobs(cb, ok, out / "data"))
    results: dict[str, JobRun] = {}
    with tempfile.TemporaryDirectory(prefix="c2j-smoke-") as tmp:
        if (out / "data").exists():
            shutil.copytree(out / "data", Path(tmp) / "data")
        for attempt in range(2):
            for job in order:
                if attempt and results[job].status not in ("abend", "timeout"):
                    continue
                try:
                    proc = subprocess.run(["java", "-jar", str(jar), "job", job], cwd=tmp,
                                          capture_output=True, text=True, timeout=timeout)
                except subprocess.TimeoutExpired:
                    results[job] = JobRun(job, -1, "timeout")
                    continue
                text = "\n".join(ln for ln in (proc.stdout + proc.stderr).splitlines()
                                 if "Picked up" not in ln)
                status, crashed, trace = _classify(text, proc.returncode, package, cls_to_prog)
                results[job] = JobRun(job, proc.returncode, status, crashed, trace,
                                      "\n".join(text.splitlines()[-6:]))
    return [results[j] for j in order]
