"""Scan a COBOL codebase: programs, copybooks, BMS maps, JCL jobs, and how they depend on each other."""

from __future__ import annotations

import hashlib
import re
from dataclasses import asdict, dataclass, field
from pathlib import Path

PROGRAM_EXT = {".cbl", ".cob", ".cobol", ".ccp"}
COPY_EXT = {".cpy", ".copy", ".cob_cpy", ""}
JCL_EXT = {".jcl"}
PROC_EXT = {".prc", ".proc"}
CTL_EXT = {".ctl", ".sysin", ".parm"}
BMS_EXT = {".bms"}
SKIP_DIRS = {".git", "node_modules", "target", "build", "out", ".venv"}


def _text(p: Path) -> str:
    return p.read_text(encoding="latin-1", errors="replace")


def code_lines(src: str) -> list[str]:
    """Fixed-format COBOL code area (cols 8-72), comment lines dropped."""
    out = []
    for line in src.splitlines():
        if len(line) > 6 and line[6] in "*/":
            continue
        out.append(line[7:72] if len(line) > 7 else "")
    return out


def class_name(program_id: str) -> str:
    parts = [p for p in re.split(r"[^a-z0-9]+", program_id.lower()) if p]
    name = "".join(p[0].upper() + p[1:] for p in parts)
    return name if name and name[0].isalpha() else "P" + name


@dataclass
class Program:
    id: str
    path: str
    lines: int
    kind: str  # batch | subprogram | cics
    sha: str
    features: list[str] = field(default_factory=list)  # cics, sql, files, call, ...
    copybooks: list[str] = field(default_factory=list)
    calls: list[str] = field(default_factory=list)  # CALL / LINK / XCTL targets
    files: list[str] = field(default_factory=list)  # ASSIGN TO dd names
    missing_copybooks: list[str] = field(default_factory=list)

    @property
    def cls(self) -> str:
        return class_name(self.id)


@dataclass
class Step:
    job: str
    step: str
    program: str
    parm: str
    dds: dict[str, str]
    inline: dict[str, str] = field(default_factory=dict)  # DD * control cards (SYSIN, SYMNAMES)
    members: dict[str, str] = field(default_factory=dict)  # DD -> PDS member (e.g. &CNTLLIB(REPROCT))
    creates: list[str] = field(default_factory=list)  # DSNs with DISP=NEW/MOD


@dataclass
class Codebase:
    root: str
    programs: list[Program]
    copybooks: dict[str, str]  # NAME -> path
    maps: dict[str, str]  # BMS mapset NAME -> path
    jobs: dict[str, list[Step]]
    transids: dict[str, str]  # TRANSID -> program (from CSD if present)

    def program(self, pid: str) -> Program | None:
        return next((p for p in self.programs if p.id == pid), None)

    def to_dict(self) -> dict:
        d = asdict(self)
        for p, src in zip(d["programs"], self.programs, strict=True):
            p["class"] = src.cls
        return d


COPY_RE = re.compile(r"\bCOPY\s+['\"]?([A-Z0-9][A-Z0-9-]*)", re.I)
CALL_RE = re.compile(r"\bCALL\s+['\"]([A-Z0-9-]+)['\"]", re.I)
CICS_PROG_RE = re.compile(r"\b(?:XCTL|LINK)\b[^.]*?\bPROGRAM\s*\(\s*['\"]([A-Z0-9-]+)['\"]", re.I | re.S)
ASSIGN_RE = re.compile(r"\bASSIGN\s+(?:TO\s+)?['\"]?([A-Z0-9-]+)", re.I)
PID_RE = re.compile(r"\bPROGRAM-ID\s*\.?\s*['\"]?([A-Z0-9-]+)", re.I)


def _walk(root: Path):
    for p in sorted(root.rglob("*")):
        if p.is_file() and not any(part in SKIP_DIRS for part in p.parts):
            yield p


def scan(root: Path) -> Codebase:
    root = root.resolve()
    progs, copies, maps, jcls, csds, procs, ctls = [], {}, {}, [], [], [], {}
    for p in _walk(root):
        ext = p.suffix.lower()
        if ext in PROGRAM_EXT:
            progs.append(p)
        elif ext in BMS_EXT:
            maps[p.stem.upper()] = str(p)
        elif ext in JCL_EXT:
            jcls.append(p)
        elif ext in PROC_EXT:
            procs.append(p)
        elif ext in CTL_EXT:
            ctls[p.stem.upper()] = _text(p)
        elif ext == ".csd":
            csds.append(p)
        elif ext in COPY_EXT and ext != "" or (ext == "" and "cpy" in str(p.parent).lower()):
            copies.setdefault(p.stem.upper(), str(p))
    # programs that are really copybooks (no PROCEDURE DIVISION / PROGRAM-ID) go to copybooks
    programs = []
    for p in progs:
        src = _text(p)
        m = PID_RE.search("\n".join(code_lines(src)))
        if not m:
            copies.setdefault(p.stem.upper(), str(p))
            continue
        code = "\n".join(code_lines(src))
        up = code.upper()
        feats = []
        if "EXEC CICS" in up:
            feats.append("cics")
        if "EXEC SQL" in up:
            feats.append("sql")
        if "EXEC DLI" in up or "CBLTDLI" in up:
            feats.append("ims")
        if "MQOPEN" in up or "MQGET" in up:
            feats.append("mq")
        files = sorted({a.upper() for a in ASSIGN_RE.findall(code)})
        if files:
            feats.append("files")
        calls = sorted({c.upper() for c in CALL_RE.findall(code)} | {c.upper() for c in CICS_PROG_RE.findall(code)})
        if calls:
            feats.append("calls")
        kind = "cics" if "cics" in feats else (
            "subprogram" if re.search(r"PROCEDURE\s+DIVISION\s+USING", up) else "batch")
        cps = sorted({c.upper() for c in COPY_RE.findall(code)} - {"PERFORM", "REPLACING", "IN", "OF"})
        programs.append(Program(
            id=m[1].upper().rstrip("."), path=str(p), lines=src.count("\n") + 1, kind=kind,
            sha=hashlib.sha256(src.encode("latin-1", "replace")).hexdigest()[:16],
            features=feats, copybooks=cps, calls=calls, files=files))
    proc_steps = {p.stem.upper(): parse_jcl(_text(p), p.stem.upper()) for p in procs}
    jobs = {}
    for j in jcls:
        for step in expand_procs(parse_jcl(_text(j), j.stem.upper()), proc_steps):
            for dd, member in step.members.items():
                if member in ctls and dd not in step.inline:
                    step.inline[dd] = "\n".join(
                        ln for ln in ctls[member].splitlines() if not ln.lstrip().startswith("/*"))
            jobs.setdefault(step.job, []).append(step)
    in_jcl = {s.program for steps in jobs.values() for s in steps}
    in_jcl |= {w.upper() for steps in jobs.values() for s in steps for w in re.split(r"[,\s]", s.parm)}
    seen = {}
    for prog in programs:
        if prog.kind == "subprogram" and prog.id in in_jcl:
            prog.kind = "batch"
        seen.setdefault(prog.id, prog)
    programs = list(seen.values())
    for prog in programs:
        prog.missing_copybooks = [c for c in prog.copybooks
                                  if c not in copies and c not in maps and not c.startswith("DFH")]
    transids = {}
    for c in csds:
        for m in re.finditer(r"DEFINE\s+TRANSACTION\(\s*(\w+)\s*\).*?PROGRAM\(\s*(\w+)\s*\)", _text(c), re.S):
            transids.setdefault(m[1].upper(), m[2].upper())
    return Codebase(str(root), sorted(programs, key=lambda p: p.id), copies, maps, jobs, transids)


def parse_jcl(text: str, default_job: str = "JOB") -> list[Step]:
    """JOB / EXEC PGM= / DD DSN= (continuations joined), inline DD * data, and DISP=NEW outputs."""
    stmts: list[tuple[str, list[str]]] = []  # (statement, inline lines following it)
    cur, inline_mode = "", False
    for line in text.splitlines():
        if inline_mode:
            if line.startswith("//") or line.startswith("/*"):
                inline_mode = False
            else:
                stmts[-1][1].append(line[:72].rstrip())
                continue
        if line.startswith("//*") or line.startswith("/*") or not line.startswith("//"):
            continue
        body = line[2:72].rstrip()
        if cur and (body.startswith(" ") and not re.match(r"\s*\S+\s+(EXEC|DD|JOB)\b", body)
                    or cur.rstrip().endswith(",")):
            cur += " " + body.strip()
            stmts[-1] = (cur, stmts[-1][1])
        else:
            cur = body
            stmts.append((cur, []))
        if re.search(r"\bDD\s+(\*|DATA)(\s|,|$)", cur):
            inline_mode = True
    job, steps, step = "", [], None
    for s, data in stmts:
        m = re.match(r"(\S*)\s+(JOB|EXEC|DD)\b\s*(.*)", s)
        if not m:
            continue
        name, verb, rest = m[1].upper(), m[2], m[3]
        if verb == "JOB":
            job = name
        elif verb == "EXEC":
            pm = re.search(r"\bPGM=([A-Z0-9$#@]+)", rest, re.I)
            parm = re.search(r"\bPARM=(?:'([^']*)'|([^,\s]+))", rest, re.I)
            step = Step(job or default_job, name or f"STEP{len(steps) + 1}",
                        (pm[1] if pm else re.split(r"[,\s]", rest)[0]).upper(),
                        (parm[1] or parm[2]) if parm else "", {})
            steps.append(step)
        elif verb == "DD" and step is not None and name:
            if data:
                step.inline[name] = "\n".join(data)
            mem = re.search(r"\bDSN=[&A-Z0-9.$#@]+\(([A-Z$#@][A-Z0-9$#@]*)\)", rest, re.I)
            if mem:
                step.members[name] = mem[1].upper()
            dsn = re.search(r"\bDSN(?:AME)?=([A-Z0-9.$#@()+-]+)", rest, re.I)
            if dsn:
                d = re.sub(r"\(.*\)", "", dsn[1]).upper()
                step.dds[name] = d
                if re.search(r"DISP=\(?\s*(NEW|MOD)", rest, re.I):
                    step.creates.append(d)
    return steps


def expand_procs(steps: list[Step], procs: dict[str, list[Step]]) -> list[Step]:
    """EXEC PROC=NAME (or EXEC NAME) -> the procedure's steps, with PROCSTEP.DD overrides applied."""
    out = []
    for st in steps:
        name = st.program[5:] if st.program.startswith("PROC=") else st.program
        if name not in procs:
            out.append(st)
            continue
        for ps in procs[name]:
            dds = dict(ps.dds)
            creates = list(ps.creates)
            for dd, dsn in st.dds.items():
                pstep, _, ddname = dd.rpartition(".")
                if pstep in ("", ps.step):
                    dds[ddname] = dsn
                    if dsn in st.creates:
                        creates.append(dsn)
            out.append(Step(st.job, f"{st.step}.{ps.step}", ps.program, ps.parm, dds,
                            inline=dict(ps.inline), members=dict(ps.members), creates=creates))
    return out
