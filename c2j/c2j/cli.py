"""c2j: COBOL codebase -> Java project, in one command."""

from __future__ import annotations

import argparse
import re
import subprocess
import sys
import threading
import time
from collections import Counter
from pathlib import Path

from rich.console import Console, Group
from rich.live import Live
from rich.panel import Panel
from rich.table import Table

from c2j import __version__
from c2j.convert import build_project, convert, seed_data, smoke_and_heal
from c2j.llm import DEFAULT_MODEL, Claude, LLMError
from c2j.scan import scan

con = Console()
STYLE = {"ok": "green", "failed": "red", "cached": "cyan", "pending": "dim"}


def show_scan(cb, brief: bool = False) -> None:
    kinds = Counter(p.kind for p in cb.programs)
    con.print(Panel.fit(
        f"[bold]{cb.root}[/]\n"
        f"programs [bold]{len(cb.programs)}[/] ({', '.join(f'{v} {k}' for k, v in kinds.items())}) · "
        f"COBOL lines [bold]{sum(p.lines for p in cb.programs):,}[/] · copybooks [bold]{len(cb.copybooks)}[/] · "
        f"BMS maps [bold]{len(cb.maps)}[/] · JCL jobs [bold]{len(cb.jobs)}[/] · CICS transids [bold]{len(cb.transids)}[/]",
        title="Codebase", border_style="cyan"))
    if brief:
        return
    t = Table(title="Programs and boundaries", title_justify="left", expand=True)
    for c in ("Program", "Kind", "Lines", "Features", "Calls / XCTL / LINK", "Files (DD)"):
        t.add_column(c, overflow="fold")
    for p in cb.programs:
        t.add_row(p.id, p.kind, str(p.lines), ", ".join(p.features), ", ".join(p.calls),
                  ", ".join(p.files))
    con.print(t)


def cmd_scan(a) -> int:
    show_scan(scan(Path(a.repo)))
    return 0


def cmd_convert(a) -> int:
    repo, out = Path(a.repo), Path(a.out)
    if not repo.is_dir():
        con.print(f"[red]not a directory:[/] {repo}")
        return 2
    t0 = time.time()
    cb = scan(repo)
    show_scan(cb, a.brief)
    only = [x.strip().upper() for x in a.only.split(",")] if a.only else None
    try:
        llm = Claude(a.model, a.effort)
    except LLMError as e:
        con.print(f"[red]{e}[/]")
        return 2
    name = a.name or re.sub(r"[^a-z0-9-]+", "-", repo.resolve().name.lower()).strip("-") or "app"
    package = a.package or f"com.modernized.{re.sub(r'[^a-z0-9]', '', name)}.programs"
    how = ("sandboxed agent per program" if a.mode == "agent" else
           f"one-shot + {a.max_repairs} compile-repair rounds, failures escalate to the sandboxed agent")
    con.print(f"\n[bold]Converting[/] with Claude [cyan]{a.model}[/] via {llm.via} · {a.jobs} in parallel · "
              f"{how} · sandbox [cyan]{a.sandbox}[/] → [bold]{out}[/]\n")
    if a.data:
        out.mkdir(parents=True, exist_ok=True)
        seeded = [x for d in a.data for x in seed_data(cb, out, Path(d))]
        con.print(f"[bold]Seeded[/] {len(seeded)} JCL datasets from {', '.join(a.data)} into {out / 'data'} "
                  "(agents and the smoke test run programs on them)")
    status = {p.id: "pending" for p in cb.programs if not only or p.id in only}
    started: dict[str, float] = {}
    lock = threading.Lock()

    def log(pid, msg):
        with lock:
            status[pid] = msg
            started.setdefault(pid, time.time())

    done = []

    def on_done(r):
        with lock:
            done.append(r)

    def render():
        with lock:
            t = Table(expand=True, show_edge=False, pad_edge=False)
            for c in ("Program", "Kind", "Lines", "Status", "Time"):
                t.add_column(c)
            for p in cb.programs:
                if p.id not in status:
                    continue
                s = status[p.id]
                st = STYLE.get(s, "yellow")
                el = f"{time.time() - started[p.id]:.0f}s" if p.id in started and s not in ("ok", "failed", "cached") else ""
                r = next((x for x in done if x.program == p.id), None)
                if r:
                    el = f"{r.seconds:.0f}s"
                t.add_row(p.id, p.kind, str(p.lines), f"[{st}]{s}[/]", el)
            okn = sum(1 for r in done if r.status == "ok")
            head = f"[bold]{len(done)}/{len(status)}[/] done · [green]{okn} compiling[/] · elapsed {time.time() - t0:.0f}s"
            return Group(head, t)

    with Live(render(), console=con, refresh_per_second=2, transient=False) as live:
        stop = threading.Event()

        def tick():
            while not stop.is_set():
                live.update(render())
                time.sleep(0.5)

        th = threading.Thread(target=tick, daemon=True)
        th.start()
        results = convert(cb, out, package=package, name=name, llm=llm, jobs=a.jobs,
                          max_repairs=a.max_repairs, only=only, log=log, on_done=on_done,
                          mode=a.mode, sandbox=a.sandbox)
        stop.set()
        th.join()
        live.update(render())

    con.print("\n[bold]Building the Java project[/] (Maven)…")
    ok, msg = build_project(out)
    if ok:
        con.print(f"[green]✓[/] built {out / 'target/app.jar'}")
    else:
        con.print(f"[red]✗ build failed[/]\n{msg}")
    if ok and not a.no_smoke and any((out / "data").glob("*.txt")):
        con.print("\n[bold]Smoke test[/]: running every converted JCL job on the sample data "
                  "(crashing programs go back to the sandboxed agent)…")
        runs = smoke_and_heal(cb, out, package=package, name=name, llm=llm, jobs=a.jobs,
                              sandbox=a.sandbox, log=lambda p, m: con.print(f"  [yellow]{p}[/] {m}"))
        t = Table(title="JCL jobs on sample data", title_justify="left")
        for c in ("Job", "Steps", "rc", "Result"):
            t.add_column(c)
        col = {"ok": "green", "abend": "yellow", "crash": "red", "timeout": "red"}
        for r in runs:
            steps = " → ".join(s.program for s in cb.jobs[r.job])
            note = {"abend": "abend (COBOL logic: input not produced by a skipped utility step)",
                    "crash": "crash in " + ", ".join(r.crashed)}.get(r.status, r.status)
            t.add_row(r.job, steps, str(r.rc), f"[{col.get(r.status, 'white')}]{note}[/]")
        con.print(t)
        results = {k: v for k, v in __import__("json").loads((out / ".c2j/results.json").read_text()).items()}
        from c2j.convert import Result  # noqa: PLC0415

        results = {k: Result(**v) for k, v in results.items()}
        ok, msg = build_project(out)
    good = [r for r in results.values() if r.status == "ok"]
    bad = [r for r in results.values() if r.status != "ok"]
    con.print(Panel.fit(
        f"programs converted and compiling  [bold green]{len(good)}/{len(cb.programs)}[/]\n"
        f"Java lines written                 [bold]{sum(r.lines for r in good):,}[/]\n"
        f"project                            [bold]{out}[/]\n"
        f"report                             {out / 'CONVERSION_REPORT.md'}\n"
        f"time                               {time.time() - t0:.0f}s",
        title="Result", border_style="green" if ok and not bad else "yellow"))
    for r in bad:
        con.print(f"[red]✗ {r.program}[/]: {r.error.splitlines()[0] if r.error else r.status}")
    if ok:
        con.print(f"\nRun it:  [bold]java -jar {out / 'target/app.jar'} list[/]")
    return 0 if ok and not bad else 1


def cmd_run(a) -> int:
    jar = Path(a.project) / "target/app.jar"
    if not jar.exists():
        ok, msg = build_project(Path(a.project))
        if not ok:
            con.print(msg)
            return 2
    return subprocess.call(["java", "-jar", str(jar.resolve()), *a.args], cwd=a.project)


def main(argv=None) -> int:
    ap = argparse.ArgumentParser(prog="c2j", description="Convert a COBOL codebase into a runnable Java project with Claude.")
    ap.add_argument("--version", action="version", version=__version__)
    sub = ap.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("scan", help="inventory a COBOL codebase: programs, boundaries, copybooks, JCL")
    s.add_argument("repo")
    s.set_defaults(fn=cmd_scan)
    c = sub.add_parser("convert", help="convert the whole codebase to a Maven project")
    c.add_argument("repo", help="directory with the COBOL codebase")
    c.add_argument("-o", "--out", required=True, help="output Java project directory")
    c.add_argument("-j", "--jobs", type=int, default=8, help="programs translated in parallel (default 8)")
    c.add_argument("--model", default=DEFAULT_MODEL)
    c.add_argument("--effort", default="medium", help="claude CLI effort: low|medium|high")
    c.add_argument("--max-repairs", type=int, default=2, help="compile-fix rounds per program")
    c.add_argument("--only", help="comma-separated program ids (others are kept from earlier runs)")
    c.add_argument("--package", help="Java package for programs")
    c.add_argument("--name", help="project/artifact name")
    c.add_argument("--data", action="append", help="directory of sample data files to seed data/<DSN>.txt "
                   "for JCL jobs (repeatable; a file named <DSN>.txt matches exactly)")
    c.add_argument("--mode", choices=["fast", "agent"], default="fast",
                   help="fast: one-shot + repair, escalate failures to the agent; agent: sandboxed agent for every program")
    c.add_argument("--sandbox", choices=["local", "docker"], default="local",
                   help="where the agent's compile/run checks execute (docker: throwaway container, no network)")
    c.add_argument("--no-smoke", action="store_true", help="skip running the JCL jobs after the build")
    c.add_argument("--brief", action="store_true", help="codebase summary only, no per-program table")
    c.set_defaults(fn=cmd_convert)
    r = sub.add_parser("run", help="run the converted app: list | run PROG | job JOB | cics PROG")
    r.add_argument("project")
    r.add_argument("args", nargs=argparse.REMAINDER)
    r.set_defaults(fn=cmd_run)
    a = ap.parse_args(argv)
    return a.fn(a)


if __name__ == "__main__":
    sys.exit(main())
