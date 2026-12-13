"""`parity`: the terminal tool (CONTRACTS §6; exit codes §9).

Other packages' modules are imported lazily through `api()`, so every command works as soon
as the modules it needs exist, and says so cleanly when they don't.
"""

from __future__ import annotations

import argparse
import importlib
import json
import time
from contextlib import contextmanager
from pathlib import Path
from types import SimpleNamespace

from rich.console import Console
from rich.text import Text

from parity import paths, report
from parity.model import ParityError
from parity.report import CROSS, TICK

OK, MISMATCH, ERROR = 0, 1, 2
DIFF_ROWS = 8  # field differences shown per dataset
DIFF_PANELS = 3  # datasets with differences shown in full
DEMO_STEPS = ("Parse", "Generate test data", "Translate", "Verify", "Planted faults", "Report")


def api(module: str, name: str):
    """`parity.<module>.<name>`, or a clean ParityError if that package hasn't landed yet."""
    try:
        mod = importlib.import_module(f"parity.{module}")
    except ModuleNotFoundError as e:
        if e.name != f"parity.{module}":
            raise  # a real dependency is missing inside an existing module
        raise ParityError(f"parity {module} is not available yet (parity/{module}.py)") from None
    fn = getattr(mod, name, None)
    if fn is None:
        raise ParityError(f"parity.{module}.{name} is not available yet")
    return fn


@contextmanager
def busy(con: Console, text: str):
    """A spinner on a terminal; in plain mode (CI, --no-color) a static line instead."""
    if con.is_terminal:
        with con.status(Text(text)) as status:
            yield status
    else:
        con.print(Text(text, style="muted"))
        yield SimpleNamespace(update=lambda *a, **k: None)


# ---------------------------------------------------------------- commands


def do_parse(con: Console, program: str, brief: bool = False) -> dict:
    with busy(con, f"Parsing {program}…"):
        data = api("parse", "parse")(program)
    paragraphs = data.get("paragraphs", [])
    rules = data.get("rules", [])
    con.print(
        report.kv_panel(
            f"{program} · {data.get('source', '')}",
            [
                ("Source lines", f"{data.get('lines', 0):,}"),
                ("Paragraphs", len(paragraphs)),
                ("Statements", sum(len(p.get("statements", [])) for p in paragraphs)),
                ("Files", len(data.get("files", []))),
                ("Record layouts", len(data.get("records", {}))),
                ("Business rules", len(rules)),
                ("Assumptions", len(data.get("assumptions", []))),
            ],
        )
    )
    if not brief:
        t = report.table("Select", "Organization", "Access", "Keys", "Open", title="Files")
        for f in data.get("files", []):
            keys = [f.get("record_key") or "", *f.get("alternate_keys", [])]
            t.add_row(
                f.get("select", ""),
                f.get("organization", ""),
                f.get("access", ""),
                ", ".join(k for k in keys if k) or "-",
                f.get("open_mode", ""),
            )
        con.print(t)
        t = report.table("Record", "Fields", "Bytes", title="Record layouts")
        t.columns[1].justify = t.columns[2].justify = "right"
        for name, fields in data.get("records", {}).items():
            size = max((f.get("offset", 0) + f.get("length", 0) for f in fields), default=0)
            t.add_row(name, str(len(fields)), str(size))
        con.print(t)
    t = report.table("Rule", "Kind", "Paragraph", "Summary", title="Business rules")
    for r in rules:
        quirk = r.get("kind") == "quirk"
        t.add_row(
            r.get("id", ""),
            Text(r.get("kind", ""), style="quirk" if quirk else "muted"),
            r.get("paragraph", ""),
            Text(r.get("summary", ""), style="quirk" if quirk else ""),
        )
    con.print(t)
    written = report.rel(paths.program_dir(program) / "parse.json")
    con.print(Text(f"parse.json → {written}", style="muted"))
    return data


def do_gen(con: Console, program: str, count: int = 20, seed: int = 1, brief: bool = False):
    with busy(con, f"Generating {count} seeded datasets plus edge cases…"):
        dirs = [Path(d) for d in api("gen", "generate")(program, count=count, seed=seed)]
    metas = []
    for d in dirs:
        f = d / "meta.json"
        metas.append(json.loads(f.read_text()) if f.exists() else {"name": d.name})
    files = sorted({f for m in metas for f in m.get("records", {})})
    t = report.table("Dataset", "Tags", *files, title="Datasets")
    for col in t.columns[2:]:
        col.justify = "right"
    shown = metas[:3] if brief else metas
    for m in shown:
        recs = m.get("records", {})
        t.add_row(
            m.get("name", "?"),
            Text(", ".join(m.get("tags", [])) or "-", style="muted"),
            *(f"{recs.get(f, 0):,}" for f in files),
        )
    if len(metas) > len(shown):
        more = Text(f"… {len(metas) - len(shown)} more", style="muted")
        t.add_row(more, "", *([""] * len(files)))
    con.print(t)
    total = sum(sum(m.get("records", {}).values()) for m in metas)
    con.print(Text(f"{len(metas)} datasets · {total:,} input records · seed {seed}", "muted"))
    return metas


def do_translate(con: Console, program: str, provider: str = "claude", use_cache: bool = True):
    """Returns the `Translation` (CONTRACTS §5)."""
    translate = api("translate", "translate")
    with busy(con, f"Translating {program} to Java with {provider}…"):
        t = translate(program, provider=provider, use_cache=use_cache)
    src = Path(t.source)
    if t.cached:
        cached = Text(f"hit ({getattr(t, 'note', '') or 'replayed from cache'})", style="ok")
    elif use_cache:
        cached = Text("miss (translated live, now cached)", style="warn")
    else:
        cached = Text("bypassed (live translation)", style="warn")
    lines = src.read_text(errors="replace").splitlines() if src.exists() else []
    tags = sum(1 for line in lines if report.RULE_RE.search(line))
    con.print(
        report.kv_panel(
            "Translation",
            [
                ("Java source", report.rel(src)),
                ("Model", " · ".join(x for x in (t.provider, t.model) if x)),
                ("Cache", cached),
                ("Lines", f"{len(lines):,}"),
                ("// RULE tags", tags),
                ("Time", f"{t.seconds:.1f}s"),
            ],
        )
    )
    return t


def _records(c: dict) -> int:
    return sum(report.compared(s) for s in c["files"].values())


def _result_cell(c: dict) -> Text:
    if report.comparison_ok(c):
        return Text(f"{TICK} match", style="ok")
    if c["diffs"]:
        return Text(f"{CROSS} {report.plural(len(c['diffs']), 'field diff')}", style="bad")
    if c["rc_cobol"] != c["rc_java"]:
        return Text(f"{CROSS} rc {c['rc_cobol']} vs {c['rc_java']}", style="bad")
    if not c["stdout_equal"]:
        return Text(f"{CROSS} stdout differs", style="bad")
    return Text(f"{CROSS} record count", style="bad")


def _side_cell(run) -> Text:
    if run.rc == 0:
        return Text(f"{TICK} {run.seconds:.2f}s", style="ok")
    return Text(f"rc {run.rc} {run.seconds:.1f}s", style="warn")


def do_verify(
    con: Console,
    program: str,
    impl: str = "reference",
    only: list[str] | None = None,
    brief: bool = False,
    source: Path | None = None,
) -> list:
    """`source`: the translated Java to verify (default: the cached translation)."""
    names = paths.datasets(program)
    if not names:
        raise ParityError(f"no datasets for {program}: run `parity gen {program}` first")
    if only:
        unknown = sorted(set(only) - set(names))
        if unknown:
            raise ParityError(f"unknown dataset(s): {', '.join(unknown)}")
        names = [n for n in names if n in only]
    cobol_build, cobol_run = api("cobol", "build"), api("compare", "run_cobol")
    java_build, java_run = api("javarun", "build"), api("javarun", "run")
    compare = api("compare", "compare")

    with busy(con, "Building COBOL (GnuCOBOL) and Java (Maven)…"):
        cobol_build(program)
        java_build()
        if impl == "translated":
            # replay only: verify never makes a silent live AI call
            source = source or api("translate", "translate")(program, provider="cache").source
            api("javarun", "compile_candidate")(program, impl, Path(source))
        elif impl.startswith("fault-"):
            api("faults", "apply")(program, impl.removeprefix("fault-"))
    con.print(Text(f"{TICK} built COBOL reference and Java ({impl})", style="ok"))

    metas = report.dataset_meta(program)
    skip = report.abend_datasets(metas) & set(names)
    comparisons, rows = [], []
    with busy(con, f"Running COBOL and Java ({impl}) on {len(names)} datasets…") as status:
        if not brief:
            head = ("Dataset", "COBOL", "Java", "Records", "Result", "Tags")
            con.print(report.progress_row(*head, header=True))
        for i, name in enumerate(names, 1):
            step = f"[{i}/{len(names)}] {name}"
            status.update(Text(f"{step}: running COBOL…"))
            cob = cobol_run(program, name)
            status.update(Text(f"{step}: running Java ({impl})…"))
            jav = java_run(program, name, impl)
            status.update(Text(f"{step}: comparing…"))
            cmp = compare(program, cob, jav)
            cmp.rc_cobol, cmp.rc_java = cob.rc, jav.rc  # the runs are the source of truth
            comparisons.append(cmp)
            c = report.to_jsonable(cmp)
            rows.append(c)
            if not brief:
                tags = ", ".join(metas.get(name, {}).get("tags", []))
                con.print(
                    report.progress_row(
                        name,
                        _side_cell(cob),
                        _side_cell(jav),
                        f"{_records(c):,}",
                        _result_cell(c),
                        Text(tags, style="muted"),
                    )
                )
    path = report.save_results(program, f"verify-{impl}", comparisons)

    stdout_ok = sum(1 for c in rows if c["stdout_equal"])
    con.print()
    line = f"Summary · {impl} · {len(rows)} datasets · stdout identical in {stdout_ok}/{len(rows)}"
    if skip:
        line += f" · {len(skip)} abend datasets kept out of the record counts"
    con.print(Text(line, style="head"))
    con.print(report.summary_table(rows, skip))
    masked = report.masks(program)
    for m in masked:
        con.print(Text(f"masked: {m}", style="muted"))
    bad = [c for c in rows if not report.comparison_ok(c)]
    decode = report.field_decoder(program)
    for c in bad[:DIFF_PANELS]:
        con.print(report.diff_panel(c, decode, DIFF_ROWS))
    if len(bad) > DIFF_PANELS:
        con.print(Text(f"… {len(bad) - DIFF_PANELS} more datasets with differences", "muted"))

    totals = report.file_totals(rows, skip).values()
    n_cmp, n_eq = sum(t["compared"] for t in totals), sum(t["equal"] for t in totals)
    how = "outputs, stdout and exit codes compared byte for byte"
    if masked:
        how += " (" + ", ".join(m.rsplit(": ", 1)[-1] for m in masked) + " masked)"
    if bad:
        n_diffs = sum(len(c["diffs"]) for c in bad)
        con.print(
            report.verdict(
                False,
                f"NOT EQUIVALENT · {impl}: {len(bad)} of {len(rows)} datasets differ",
                f"{report.plural(n_diffs, 'field difference')} · "
                f"{report.pct(n_eq, n_cmp)} of records identical",
            )
        )
    elif n_cmp == 0:
        con.print(
            report.verdict(None, f"NO RECORDS COMPARED · {impl}: nothing to prove equivalence", how)
        )
    else:
        con.print(
            report.verdict(
                True,
                f"EQUIVALENT · {impl}: {len(rows)}/{len(rows)} datasets, "
                f"{n_eq:,} records byte-identical",
                how,
            )
        )
    con.print(Text(f"results → {report.rel(path)}", style="muted"))
    return comparisons


def do_faults(con: Console, program: str) -> list:
    run_faults = api("faults", "run_faults")
    with busy(con, "Planting typical AI mistakes and re-verifying each one…"):
        results = run_faults(program)
    if not results:
        raise ParityError("no planted faults defined")
    path = report.save_results(program, "faults", results)
    rows = report.to_jsonable(results)
    con.print(report.faults_table(rows, report.field_decoder(program)))
    caught = sum(1 for r in rows if r["caught"])
    missed = [r["fault"].get("id", "?") for r in rows if not r["caught"]]
    con.print(
        report.verdict(
            not missed,
            f"{caught}/{len(rows)} planted faults caught",
            f"not caught: {', '.join(missed)}"
            if missed
            else "every planted mistake changed the observable behaviour",
        )
    )
    con.print(Text(f"results → {report.rel(path)}", style="muted"))
    return results


def do_report(con: Console, program: str, brief: bool = False) -> dict:
    with busy(con, "Building the evidence report…"):
        md = report.build_report(program)
    data = json.loads((md.parent / "report.json").read_text())
    if not brief:
        con.print(report.scoreboard(data["summary"]))
    con.print(Text(f"report → {report.rel(md)}  ·  {report.rel(md.with_suffix('.json'))}", "muted"))
    return data


def do_demo(con: Console, program: str, live: bool = False) -> int:
    start = time.perf_counter()
    n = len(DEMO_STEPS)

    def step(i: int) -> None:
        con.print()
        con.print(report.step_header(i, n, DEMO_STEPS[i - 1]))

    step(1)
    do_parse(con, program, brief=True)
    step(2)
    do_gen(con, program, brief=True)
    step(3)
    translation = do_translate(con, program, use_cache=not live)
    step(4)
    comparisons = do_verify(con, program, "reference", brief=True)
    comparisons += do_verify(con, program, "translated", brief=True, source=translation.source)
    step(5)
    faults = do_faults(con, program)
    step(6)
    data = do_report(con, program, brief=True)
    con.print()
    con.print(report.scoreboard(data["summary"], time.perf_counter() - start))
    return max(_code(comparisons, faults), _verdict_code(data))


def _code(comparisons: list, faults: list = ()) -> int:
    bad = any(not c.ok for c in comparisons) or any(not f.caught for f in faults)
    return MISMATCH if bad else OK


def _verdict_code(data: dict) -> int:
    """CONTRACTS §9: anything but EQUIVALENT (INCOMPLETE included) exits 1."""
    return OK if data["summary"]["verdict"] == "EQUIVALENT" else MISMATCH


# ---------------------------------------------------------------- argparse


def _globals(p: argparse.ArgumentParser, default) -> None:
    p.add_argument("--no-color", action="store_true", default=default, help="plain text output")
    p.add_argument("-v", "--verbose", action="store_true", default=default, help="tracebacks")


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(
        prog="parity", description="Convert COBOL to Java and prove they behave the same."
    )
    _globals(p, False)
    common = argparse.ArgumentParser(add_help=False)
    _globals(common, argparse.SUPPRESS)  # so `parity verify X --no-color` works too
    sub = p.add_subparsers(dest="command", required=True, metavar="COMMAND")

    def cmd(name: str, help: str) -> argparse.ArgumentParser:
        s = sub.add_parser(name, help=help, parents=[common])
        s.add_argument("program", type=str.upper, help="program name, e.g. CBACT04C")
        return s

    cmd("parse", "extract files, layouts and business rules")
    s = cmd("gen", "generate seeded test datasets (edge cases included)")
    s.add_argument("--count", type=int, default=20, help="random datasets (default 20)")
    s.add_argument("--seed", type=int, default=1, help="first seed (default 1)")
    s = cmd("translate", "translate the program to Java with an AI model")
    s.add_argument("--provider", default="claude")
    s.add_argument("--no-cache", action="store_true", help="always translate live")
    s = cmd("verify", "run COBOL and Java on every dataset and compare every byte")
    s.add_argument("--impl", default="reference", help="reference | translated | c2j | fault-<id>")
    s.add_argument("--dataset", nargs="+", action="extend", metavar="NAME", help="only these")
    cmd("faults", "plant typical AI mistakes and prove each one is caught")
    cmd("report", "build the evidence report (markdown + JSON)")
    s = cmd("demo", "the whole flow, step by step, for the pitch")
    s.add_argument("--live", action="store_true", help="translate live instead of from cache")
    return p


def run(con: Console, args: argparse.Namespace) -> int:
    paths.load_spec(args.program)  # a clean error for an unknown program
    match args.command:
        case "parse":
            do_parse(con, args.program)
        case "gen":
            do_gen(con, args.program, args.count, args.seed)
        case "translate":
            do_translate(con, args.program, args.provider, use_cache=not args.no_cache)
        case "verify":
            return _code(do_verify(con, args.program, args.impl, args.dataset))
        case "faults":
            return _code([], do_faults(con, args.program))
        case "report":
            return _verdict_code(do_report(con, args.program))
        case "demo":
            return do_demo(con, args.program, args.live)
    return OK


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    con = report.make_console(args.no_color)
    err = report.make_console(args.no_color, stderr=True)
    try:
        return run(con, args)
    except ParityError as e:
        if args.verbose:
            err.print_exception()
        err.print(Text(f"error: {e}", style="bad"))
        return ERROR
    except KeyboardInterrupt:
        err.print(Text("interrupted", style="warn"))
        return 130
    except Exception as e:
        if args.verbose:
            err.print_exception()
        else:
            msg = f"error: unexpected {type(e).__name__}: {e} (run with -v for the traceback)"
            err.print(Text(msg, style="bad"))
        return ERROR


if __name__ == "__main__":
    raise SystemExit(main())
