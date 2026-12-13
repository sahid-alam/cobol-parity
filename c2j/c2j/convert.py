"""Convert a scanned COBOL codebase into one Maven project: AI per program, compile, repair, assemble."""

from __future__ import annotations

import base64
import json
import re
import shutil
import subprocess
import time
from collections.abc import Callable
from concurrent.futures import ThreadPoolExecutor, as_completed
from dataclasses import asdict, dataclass, field
from pathlib import Path

from c2j.llm import Claude, LLMError
from c2j.scan import Codebase, Program, _text

HERE = Path(__file__).parent
SCAFFOLD = HERE / "scaffold" / "java"
PROMPT = (HERE / "prompts" / "program.md").read_text()
FENCE = re.compile(r"```[ \t]*(?:java)?[ \t]*\n(.*?)^```", re.M | re.S)
MAX_COPYBOOK_CHARS = 120_000

KIND_RULES = {
    "batch": "Batch program (run from JCL). Implement `public int run(String[] args)`: args[0] is the "
    "JCL PARM if present (map it onto the LINKAGE PARM area if the program has PROCEDURE DIVISION USING). "
    "Return the RETURN-CODE (0 normally). STOP RUN / GOBACK end run(). Also add "
    "`public static void main(String[] a) { System.exit(new {cls}().run(a)); }`.",
    "subprogram": "Called subprogram. Implement `public int call(CobRecord... using)`: using[i] is the "
    "i-th item of PROCEDURE DIVISION USING, mapped by byte offset onto its LINKAGE layout; write results "
    "back into those bytes. GOBACK returns RETURN-CODE. If it can also run from JCL, implement run() too.",
    "cics": "CICS online program. Implement `public void handle(CicsContext cics)`: one task. "
    "DFHCOMMAREA = cics.commarea() (EIBCALEN = cics.eibcalen()), EIBAID = cics.eibaid() "
    "('ENTER','PF3','CLEAR',...). SEND MAP / RECEIVE MAP use field-name maps keyed by the symbolic map "
    "field names WITHOUT the I/O/L/A suffix (e.g. USERIDI -> \"USERID\"). EXEC CICS RETURN TRANSID(...) "
    "COMMAREA(...) -> cics.returnTo(transid, bytes) then return; XCTL -> cics.xctl(program, bytes) then "
    "return; READ/WRITE/REWRITE/DELETE/STARTBR/READNEXT/READPREV/ENDBR -> the CicsContext methods, "
    "RESP codes as the constants on CicsContext. HANDLE CONDITION/ABEND become checks of those RESP codes.",
}


@dataclass
class Result:
    program: str
    cls: str
    kind: str
    status: str = "pending"  # ok | failed | skipped
    rounds: int = 0
    seconds: float = 0.0
    lines: int = 0
    sha: str = ""
    error: str = ""
    notes: list[str] = field(default_factory=list)


# ----------------------------------------------------------------- context


def _public_sigs(path: Path) -> list[str]:
    out = []
    for line in path.read_text().splitlines():
        s = line.strip()
        if s.startswith(("public ", "int ", "void ", "byte[] ", "String ", "Map<")) and "(" in s:
            out.append(s.rstrip("{;").strip())
    return out


def runtime_api() -> str:
    out = []
    for p in sorted((SCAFFOLD / "com/cobolparity/runtime").glob("*.java")):
        if p.name == "package-info.java":
            continue
        sigs = [s for s in _public_sigs(p) if not s.startswith("public final class")]
        out.append(f"- {p.stem}: " + "; ".join(sigs))
    return "\n".join(out)


def cics_api() -> str:
    return "; ".join(_public_sigs(SCAFFOLD / "com/cobolparity/platform/CicsContext.java")) + (
        "; constants NORMAL=0, NOTFND=13, DUPREC=14, DUPKEY=15, INVREQ=16, ENDFILE=20, LENGERR=22, MAPFAIL=36.")


def _copybook_closure(cb: Codebase, names: list[str]) -> list[tuple[str, str]]:
    seen, todo, out = set(), list(names), []
    while todo:
        n = todo.pop(0)
        if n in seen:
            continue
        seen.add(n)
        path = cb.copybooks.get(n) or cb.maps.get(n)
        if not path:
            continue
        text = _text(Path(path))
        out.append((n, text))
        todo += [m.upper() for m in re.findall(r"\bCOPY\s+['\"]?([A-Z0-9-]+)", text, re.I)]
    return out


def build_prompt(cb: Codebase, prog: Program, package: str, inline: bool = True) -> str:
    cps, total = [], 0
    for name, text in _copybook_closure(cb, prog.copybooks):
        block = f"### {name}\n```cobol\n{text}\n```\n"
        if total + len(block) > MAX_COPYBOOK_CHARS:
            cps.append(f"### {name}\n(omitted for size)\n")
            continue
        total += len(block)
        cps.append(block)
    if prog.missing_copybooks:
        cps.append("Not available in the codebase (vendor copybooks, infer the layout): "
                   + ", ".join(prog.missing_copybooks))
    known = ", ".join(f"{p.id}" for p in cb.programs)
    prompt = PROMPT
    if not inline:
        prompt = prompt.replace(
            "- Answer with ONE fenced ```java code block containing the complete file, and nothing else.",
            f"- Write the complete file to out/{prog.cls}.java and make ./check.sh print CHECK OK.")
    return (prompt.replace("{kind_rules}", KIND_RULES[prog.kind])
            .replace("{program_id}", prog.id).replace("{kind}", prog.kind)
            .replace("{features}", ", ".join(prog.features) or "none")
            .replace("{package}", package).replace("{cls}", prog.cls)
            .replace("{known_programs}", known).replace("{cics_api}", cics_api())
            .replace("{runtime_api}", runtime_api())
            .replace("{path}", str(Path(prog.path).relative_to(cb.root)))
            .replace("{source}", _text(Path(prog.path)) if inline else "(see the cobol/ directory)")
            .replace("{copybooks}", ("\n".join(cps) or "(none)") if inline else "(see the copybooks/ directory)"))


def extract_java(answer: str, package: str, cls: str) -> str:
    blocks = FENCE.findall(answer)
    code = max(blocks, key=len) if blocks else answer
    code = code.strip() + "\n"
    if not re.search(rf"\bclass\s+{re.escape(cls)}\b", code):
        raise LLMError(f"answer does not declare class {cls}")
    code = re.sub(r"^\s*package\s+[\w.]+\s*;", f"package {package};", code, count=1, flags=re.M)
    if not code.lstrip().startswith("package"):
        code = f"package {package};\n\n" + code
    return code


# ----------------------------------------------------------------- build


def javac(files: list[Path], classpath: Path | None, dest: Path) -> tuple[bool, str]:
    dest.mkdir(parents=True, exist_ok=True)
    cmd = ["javac", "--release", "21", "-nowarn", "-encoding", "UTF-8", "-d", str(dest)]
    if classpath:
        cmd += ["-cp", str(classpath)]
    proc = subprocess.run(cmd + [str(f) for f in files], capture_output=True, text=True)
    return proc.returncode == 0, (proc.stdout + proc.stderr)


def build_platform(out: Path) -> Path:
    dest = out / ".c2j" / "platform-classes"
    if dest.exists():
        shutil.rmtree(dest)
    ok, err = javac(sorted(SCAFFOLD.rglob("*.java")), None, dest)
    if not ok:
        raise RuntimeError(f"platform does not compile:\n{err}")
    return dest


def _errors(text: str, n: int = 60) -> str:
    lines = [ln for ln in text.splitlines() if "Picked up" not in ln]
    return "\n".join(lines[:n])


# ----------------------------------------------------------------- per program


def convert_program(cb: Codebase, prog: Program, out: Path, package: str, llm: Claude,
                    platform: Path, max_repairs: int, log: Callable[[str, str], None]) -> Result:
    res = Result(prog.id, prog.cls, prog.kind, sha=prog.sha)
    t0 = time.time()
    src_dir = out / "src/main/java" / package.replace(".", "/")
    src_dir.mkdir(parents=True, exist_ok=True)
    target = src_dir / f"{prog.cls}.java"
    work = out / ".c2j" / "work" / prog.id
    work.mkdir(parents=True, exist_ok=True)
    prompt = build_prompt(cb, prog, package)
    (work / "prompt.md").write_text(prompt)
    code, err = None, ""
    for rnd in range(max_repairs + 1):
        res.rounds = rnd + 1
        try:
            if code is None:
                log(prog.id, "translating")
                answer = llm.complete(prompt)
            else:
                log(prog.id, f"repairing (round {rnd})")
                answer = llm.complete(
                    prompt + "\n\n## Your previous answer does not compile\n\n```java\n" + code
                    + "\n```\n\njavac errors:\n```\n" + _errors(err)
                    + "\n```\n\nFix every error and answer again with the complete corrected file "
                    "in ONE ```java block.")
            code = extract_java(answer, package, prog.cls)
        except LLMError as e:
            err = str(e)
            log(prog.id, f"model error: {err[:80]}")
            code = None
            continue
        (work / f"round{rnd}.java").write_text(code)
        target.write_text(code)
        ok, err = javac([target], platform, work / "classes")
        if ok:
            res.status = "ok"
            break
        log(prog.id, f"compile errors: {len(re.findall(r'error:', err))}")
    else:
        res.status = "failed"
        res.error = _errors(err, 15)
    if res.status != "ok" and target.exists():
        # keep the best effort for humans, out of the build
        target.rename(work / f"{prog.cls}.java.failed")
    res.lines = code.count("\n") if code else 0
    res.seconds = round(time.time() - t0, 1)
    log(prog.id, res.status)
    return res


def agent_program(cb: Codebase, prog: Program, out: Path, package: str, llm: Claude,
                  jar: Path, sandbox: str, log: Callable[[str, str], None],
                  dds: dict[str, Path] | None = None, extra: str = "",
                  res: Result | None = None) -> Result:
    """OpenCode-style: a tool-using agent in an isolated workspace iterates until ./check.sh passes."""
    from c2j import sandbox as sb  # noqa: PLC0415

    res = res or Result(prog.id, prog.cls, prog.kind, sha=prog.sha)
    t0 = time.time()
    src_dir = out / "src/main/java" / package.replace(".", "/")
    src_dir.mkdir(parents=True, exist_ok=True)
    target = src_dir / f"{prog.cls}.java"
    failed = out / ".c2j" / "work" / prog.id / f"{prog.cls}.java.failed"
    existing = target if target.exists() else (failed if failed.exists() else None)
    if dds is None:
        from c2j.smoke import program_dds  # noqa: PLC0415

        dds = program_dds(cb, prog.id, out / "data")
    ws = out / ".c2j" / "sandbox" / prog.id
    sb.make_workspace(cb, prog, ws, jar, package, build_prompt(cb, prog, package, inline=False),
                      dds=dds, extra=extra, sandbox=sandbox, existing=existing)
    log(prog.id, f"agent in {sandbox} sandbox")
    ok, report = False, ""
    for attempt in range(2):
        try:
            sb.run_agent(llm, ws)
        except LLMError as e:
            report = str(e)
            log(prog.id, f"agent error: {report[:60]}")
            continue
        ok, report = sb.check(ws)  # never trust the agent's word: re-run the check ourselves
        if ok:
            break
        log(prog.id, "agent check failed, retrying")
    produced = ws / "out" / f"{prog.cls}.java"
    res.rounds += 1
    res.notes.append(f"agent ({sandbox} sandbox): {'CHECK OK' if ok else 'failed'}")
    if ok and produced.exists():
        code = produced.read_text()
        target.write_text(code)
        res.status, res.error, res.lines = "ok", "", code.count("\n")
    else:
        res.status = "failed"
        res.error = _errors(report, 15)
    res.seconds = round(res.seconds + time.time() - t0, 1)
    log(prog.id, res.status)
    return res


# ----------------------------------------------------------------- project


POM = """<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
  <modelVersion>4.0.0</modelVersion>
  <groupId>{group}</groupId>
  <artifactId>{artifact}</artifactId>
  <version>1.0.0</version>
  <name>{artifact} (converted from COBOL by c2j)</name>
  <properties>
    <maven.compiler.release>21</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
  </properties>
  <build>
    <plugins>
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-compiler-plugin</artifactId>
        <version>3.13.0</version>
      </plugin>
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-jar-plugin</artifactId>
        <version>3.4.1</version>
        <configuration>
          <finalName>app</finalName>
          <archive><manifest><mainClass>com.cobolparity.platform.Main</mainClass></manifest></archive>
        </configuration>
      </plugin>
    </plugins>
  </build>
</project>
"""


def write_manifest(cb: Codebase, results: dict[str, Result], out: Path, package: str) -> None:
    ok = {r.program for r in results.values() if r.status == "ok"}
    lines = [f"meta\tpackage\t{package}"]
    for p in cb.programs:
        st = "ok" if p.id in ok else "missing"
        lines.append(f"program\t{p.id}\t{p.kind}\t{p.cls if st == 'ok' else '(not converted)'}")
    for job, steps in cb.jobs.items():
        if not any(s.program in ok or any(w in ok for w in re.split(r"[,\s]", s.parm)) for s in steps):
            continue
        for s in steps:
            dds = ";".join(f"{k}={v}" for k, v in s.dds.items())
            inl = ";".join(f"{k}={base64.b64encode(v.encode()).decode()}" for k, v in s.inline.items())
            lines.append(f"step\t{job}\t{s.step}\t{s.program}\t{s.parm}\t{dds}\t{inl}")
    for t, p in cb.transids.items():
        lines.append(f"transid\t{t}\t{p}")
    res = out / "src/main/resources/c2j"
    res.mkdir(parents=True, exist_ok=True)
    (res / "manifest.txt").write_text("\n".join(lines) + "\n")


def assemble(cb: Codebase, results: dict[str, Result], out: Path, package: str, name: str) -> None:
    java_root = out / "src/main/java"
    for f in SCAFFOLD.rglob("*.java"):
        dst = java_root / f.relative_to(SCAFFOLD)
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(f, dst)
    group = package.rsplit(".", 1)[0]
    (out / "pom.xml").write_text(POM.replace("{group}", group).replace("{artifact}", name))
    write_manifest(cb, results, out, package)
    (out / "data").mkdir(exist_ok=True)
    (out / ".c2j" / "codebase.json").write_text(json.dumps(cb.to_dict(), indent=1))
    (out / ".c2j" / "results.json").write_text(
        json.dumps({k: asdict(v) for k, v in results.items()}, indent=1))
    write_report(cb, results, out, package, name)


def write_report(cb: Codebase, results: dict[str, Result], out: Path, package: str, name: str) -> None:
    ok = [r for r in results.values() if r.status == "ok"]
    rows = "\n".join(
        f"| {p.id} | {p.kind} | {', '.join(p.features) or '-'} | {p.lines} | "
        f"{results[p.id].status if p.id in results else 'skipped'} | "
        f"{results[p.id].cls + '.java' if p.id in results and results[p.id].status == 'ok' else '-'} | "
        f"{results[p.id].rounds if p.id in results else '-'} |"
        for p in cb.programs)
    graph = "\n".join(f"- {p.id} → {', '.join(p.calls)}" for p in cb.programs if p.calls) or "- none"
    jobs = "\n".join(f"- {j}: " + " → ".join(s.program for s in st) for j, st in cb.jobs.items())
    smoke_file = out / ".c2j" / "smoke.json"
    smoke = ""
    if smoke_file.exists():
        smoke = "\n## Smoke test: JCL jobs run on the sample data\n\n| Job | rc | Result |\n|---|---|---|\n" + "\n".join(
            f"| {r['job']} | {r['rc']} | {r['status']}{' in ' + ', '.join(r['crashed']) if r['crashed'] else ''} |"
            for r in json.loads(smoke_file.read_text())) + "\n"
    agents = [r for r in results.values() if any(n.startswith("agent") for n in r.notes)]
    if agents:
        smoke += "\n## Programs fixed by the sandboxed agent\n\n" + "\n".join(
            f"- {r.program}: {'; '.join(r.notes)}" for r in agents) + "\n"
    (out / "CONVERSION_REPORT.md").write_text(f"""# {name}: COBOL → Java conversion report

Source: `{cb.root}`
Programs converted and compiling: **{len(ok)}/{len(cb.programs)}**
({sum(p.lines for p in cb.programs):,} COBOL lines, {len(cb.copybooks)} copybooks, {len(cb.maps)} BMS maps, {len(cb.jobs)} JCL jobs)

| Program | Kind | Features | COBOL lines | Status | Java class | AI rounds |
|---|---|---|---|---|---|---|
{rows}

## Call graph (CALL / LINK / XCTL)
{graph}

## JCL jobs
{jobs}
{smoke}""")
    (out / "README.md").write_text(f"""# {name} (Java, converted from COBOL)

Generated by `c2j convert`. Java 21, Maven, no external dependencies.

```sh
mvn -q package                         # builds target/app.jar
java -jar target/app.jar list          # programs and JCL jobs
java -jar target/app.jar run CBACT01C  # one batch program (DD files: -Ddd.NAME=path, env NAME, or data/NAME.txt)
java -jar target/app.jar job INTCALC   # a JCL job, steps in order (DSN -> data/<DSN>.txt)
java -jar target/app.jar cics COSGN00C # a CICS program on the console
```

- `src/main/java/{package.replace('.', '/')}/`: one class per COBOL program
- `src/main/java/com/cobolparity/runtime/`: COBOL semantics (zoned decimal, truncation, records, files)
- `src/main/java/com/cobolparity/platform/`: program registry, DD resolution, JCL job runner, CICS console
- `CONVERSION_REPORT.md`: what was converted
""")


def seed_data(cb: Codebase, out: Path, data_dir: Path) -> list[str]:
    """Copy sample data files to data/<DSN>.txt for every JCL DSN whose name contains the file's stem."""
    files = {f.stem.upper(): f for f in data_dir.rglob("*") if f.is_file()}

    def squash(w: str) -> str:
        return re.sub(r"[AEIOU]", "", w)

    def match(parts: set[str], dsn: str = ""):
        if dsn in files:  # a file named exactly <DSN>.txt
            return files[dsn]
        for stem, f in files.items():
            if stem in parts:
                return f
        for stem, f in files.items():  # TCATBAL ~ TCATBALF, DAILYTRAN ~ DALYTRAN
            if any(len(p) >= 5 and (p.startswith(stem) or squash(p) == squash(stem)) for p in parts):
                return f
        return None

    dest, seeded = out / "data", []
    dest.mkdir(exist_ok=True)
    for steps in cb.jobs.values():
        for s in steps:
            for dsn in s.dds.values():
                parts = set(re.split(r"[.]", dsn))
                hit = match(parts, dsn)
                target = dest / f"{dsn}.txt"
                if hit and not target.exists():
                    shutil.copy2(hit, target)
                    seeded.append(f"{dsn} <- {hit.name}")
    for stem, f in files.items():  # CICS files / DD names given directly, e.g. USRSEC.txt
        target = dest / f"{stem}.txt"
        if re.fullmatch(r"[A-Z][A-Z0-9#@$]{0,7}", stem) and stem == f.stem and not target.exists():
            shutil.copy2(f, target)
            seeded.append(f"{stem} <- {f.name}")
    return seeded


def build_project(out: Path) -> tuple[bool, str]:
    """mvn package if Maven is there, else plain javac + jar."""
    if shutil.which("mvn"):
        proc = subprocess.run(["mvn", "-q", "-B", "package", "-DskipTests"], cwd=out,
                              capture_output=True, text=True)
        return proc.returncode == 0, _errors(proc.stdout + proc.stderr, 40)
    files = sorted((out / "src/main/java").rglob("*.java"))
    cls = out / "target/classes"
    ok, err = javac(files, None, cls)
    if not ok:
        return False, _errors(err, 40)
    shutil.copytree(out / "src/main/resources", cls, dirs_exist_ok=True)
    proc = subprocess.run(["jar", "--create", "--file", str(out / "target/app.jar"), "--main-class",
                           "com.cobolparity.platform.Main", "-C", str(cls), "."],
                          capture_output=True, text=True)
    return proc.returncode == 0, proc.stderr


def convert(cb: Codebase, out: Path, *, package: str, name: str, llm: Claude, jobs: int,
            max_repairs: int, only: list[str] | None, log: Callable[[str, str], None],
            on_done: Callable[[Result], None], mode: str = "fast", sandbox: str = "local",
            escalate: bool = True) -> dict[str, Result]:
    """mode fast: one-shot translation + compile-repair, failures escalate to the sandboxed agent.
    mode agent: every program goes straight to the sandboxed agent."""
    out.mkdir(parents=True, exist_ok=True)
    state_file = out / ".c2j" / "results.json"
    previous = {}
    if state_file.exists():
        previous = {k: Result(**v) for k, v in json.loads(state_file.read_text()).items()}
    platform = build_platform(out)
    from c2j.sandbox import platform_jar  # noqa: PLC0415

    jar = platform_jar(platform, out / ".c2j" / "platform.jar")
    results: dict[str, Result] = {}
    todo = []
    for p in cb.programs:
        if only and p.id not in only:
            if p.id in previous:
                results[p.id] = previous[p.id]
            continue
        prev = previous.get(p.id)
        src = out / "src/main/java" / package.replace(".", "/") / f"{p.cls}.java"
        if prev and prev.status == "ok" and prev.sha == p.sha and src.exists():
            prev.notes = ["reused from previous run"]
            results[p.id] = prev
            log(p.id, "cached")
            on_done(prev)
            continue
        todo.append(p)
    # biggest first so the long ones start early
    todo.sort(key=lambda p: -p.lines)
    with ThreadPoolExecutor(max_workers=max(1, jobs)) as pool:
        def one(p: Program) -> Result:
            if mode == "agent":
                return agent_program(cb, p, out, package, llm, jar, sandbox, log)
            r = convert_program(cb, p, out, package, llm, platform, max_repairs, log)
            if r.status != "ok" and escalate:
                r = agent_program(cb, p, out, package, llm, jar, sandbox, log,
                                  extra="\nA one-shot translation failed to compile; the best attempt is in "
                                  "out/. Fix it (or rewrite it) until ./check.sh passes.\n", res=r)
            return r

        futs = {pool.submit(one, p): p for p in todo}
        for f in as_completed(futs):
            p = futs[f]
            try:
                r = f.result()
            except Exception as e:  # noqa: BLE001
                r = Result(p.id, p.cls, p.kind, status="failed", error=str(e)[:500], sha=p.sha)
            results[p.id] = r
            on_done(r)
            (out / ".c2j").mkdir(exist_ok=True)
            state_file.write_text(json.dumps({k: asdict(v) for k, v in results.items()}, indent=1))
    assemble(cb, results, out, package, name)
    return results


def smoke_and_heal(cb: Codebase, out: Path, *, package: str, name: str, llm: Claude, jobs: int,
                   sandbox: str, log: Callable[[str, str], None], rounds: int = 1):
    """Run every JCL job on the seeded data; programs that crash with a Java exception go back to the
    sandboxed agent, which must make them run on that same data. Then rebuild and re-test."""
    from c2j import smoke  # noqa: PLC0415

    state = out / ".c2j" / "results.json"
    results = {k: Result(**v) for k, v in json.loads(state.read_text()).items()}
    jar = out / ".c2j" / "platform.jar"
    runs = []
    for rnd in range(rounds + 1):
        ok = {k for k, r in results.items() if r.status == "ok"}
        runs = smoke.run_jobs(cb, out, package, ok)
        crashed = sorted({p for r in runs for p in r.crashed})
        if rnd == rounds or not crashed:
            break
        traces = {p: next(r.trace for r in runs if p in r.crashed) for p in crashed}
        with ThreadPoolExecutor(max_workers=max(1, jobs)) as pool:
            futs = {pool.submit(
                agent_program, cb, cb.program(p), out, package, llm, jar, sandbox, log,
                smoke.program_dds(cb, p, out / "data"),
                "\nThe current translation (in out/) compiles but CRASHES when its JCL job runs on the "
                "sample data in data/. Stack trace:\n```\n" + traces[p] + "\n```\nFix the root cause "
                "(keep COBOL semantics) until ./check.sh, which runs it on that data, passes.\n",
                results[p]): p for p in crashed}
            for f in as_completed(futs):
                results[futs[f]] = f.result()
        state.write_text(json.dumps({k: asdict(v) for k, v in results.items()}, indent=1))
        assemble(cb, results, out, package, name)
        build_project(out)
    (out / ".c2j" / "smoke.json").write_text(json.dumps([asdict(r) for r in runs], indent=1))
    return runs
