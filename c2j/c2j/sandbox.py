"""OpenCode-style agent sandbox: each program gets an isolated workspace, and a tool-using Claude agent
works inside it (read the COBOL and copybooks, write the Java, run ./check.sh, fix, repeat).

The agent may only edit files in its workspace and run one command, ./check.sh. With
`sandbox="docker"`, check.sh runs javac/java inside a disposable container (`--network none`, only the
workspace mounted, non-root), so nothing the generated code does can touch the host.
"""

from __future__ import annotations

import json
import os
import shutil
import subprocess
import tempfile
import urllib.request
from pathlib import Path

from c2j.llm import TIMEOUT, Claude, LLMError
from c2j.scan import Codebase, Program, _text

IMAGE = os.environ.get("C2J_IMAGE", "c2j")
CHECK_OK = "CHECK OK"

TASK = """# Task: translate {program_id} to Java ({kind})

You are working in an isolated sandbox directory. Everything you need is here:

- `cobol/{source_name}`: the COBOL program
- `copybooks/`: every copybook / BMS map it uses
- `lib/platform.jar`: the platform + COBOL runtime the Java must use (API summary below)
- `check.sh`: compiles your Java against lib/platform.jar and smoke-runs it{run_note}

Write the COMPLETE translation to `out/{cls}.java` (package `{package}`), then run `./check.sh`.
If it does not print `CHECK OK`, read the errors, fix the file, and run it again. Repeat until it
prints `CHECK OK`. Do not stop before that, and do not weaken the translation to make it pass.
{extra}
## Translation rules

{rules}
"""


def _run_note(prog: Program, dds: dict[str, str]) -> str:
    if prog.kind == "batch" and dds:
        return (" (it also RUNS the batch program on sample data: DD files "
                + ", ".join(sorted(dds)) + "; any Java exception fails the check)")
    return " (it instantiates the class; any exception fails the check)"


def make_workspace(cb: Codebase, prog: Program, ws: Path, platform_jar: Path, package: str,
                   rules: str, dds: dict[str, Path] | None = None, extra: str = "",
                   sandbox: str = "local", existing: Path | None = None) -> Path:
    if ws.exists():
        shutil.rmtree(ws)
    for d in ("cobol", "copybooks", "lib", "out", "data"):
        (ws / d).mkdir(parents=True, exist_ok=True)
    src = Path(prog.path)
    shutil.copy2(src, ws / "cobol" / src.name)
    from c2j.convert import _copybook_closure  # noqa: PLC0415

    for name, _text_ in _copybook_closure(cb, prog.copybooks):
        p = Path(cb.copybooks.get(name) or cb.maps.get(name))
        shutil.copy2(p, ws / "copybooks" / p.name)
    shutil.copy2(platform_jar, ws / "lib" / "platform.jar")
    if existing and existing.exists():
        shutil.copy2(existing, ws / "out" / f"{prog.cls}.java")
    dd_args = []
    for dd, path in (dds or {}).items():
        shutil.copy2(path, ws / "data" / f"{dd}.txt")
        dd_args.append(f"-Ddd.{dd}=data/{dd}.txt")
    fqcn = f"{package}.{prog.cls}"
    run = ["run"] if prog.kind == "batch" and dds else []
    java = ["java", "-cp", "lib/platform.jar:build", *dd_args,
            "com.cobolparity.platform.Smoke", fqcn, *run]
    inner = (
        "rm -rf build && mkdir -p build\n"
        "if ! javac --release 21 -nowarn -encoding UTF-8 -cp lib/platform.jar -d build out/*.java > javac.log 2>&1; then\n"
        "  grep -v 'Picked up' javac.log | head -80; echo 'CHECK FAILED: compile errors'; exit 1\nfi\n"
        "echo 'compiled OK'\n"
        "for f in data/*.txt; do [ -e \"$f\" ] && cp \"$f\" \"$f.run\"; done\n"
        f"timeout 60 {' '.join(java)} > run.log 2>&1; rc=$?\n"
        "grep -v 'Picked up' run.log | head -40\n"
        "if grep -q -E 'Exception|Error:' run.log || [ $rc -eq 124 ]; then echo 'CHECK FAILED: runtime error'; exit 1; fi\n"
        "for f in data/*.txt.run; do [ -e \"$f\" ] && mv \"$f\" \"${f%.run}\"; done\n"
        f"echo '{CHECK_OK}'\n")
    (ws / "check-inner.sh").write_text("#!/bin/bash\n" + inner)
    if sandbox == "docker":
        outer = ("#!/bin/bash\n# all compilation and execution happens in a throwaway container\n"
                 f"exec docker run --rm --network none --memory 2g --cpus 2 --user $(id -u):$(id -g) "
                 f"-v \"$(cd \"$(dirname \"$0\")\" && pwd)\":/ws -w /ws --entrypoint bash {IMAGE} ./check-inner.sh\n")
    else:
        outer = "#!/bin/bash\ncd \"$(dirname \"$0\")\" && exec bash ./check-inner.sh\n"
    (ws / "check.sh").write_text(outer)
    for f in ("check.sh", "check-inner.sh"):
        (ws / f).chmod(0o755)
    (ws / "TASK.md").write_text(TASK.format(
        program_id=prog.id, kind=prog.kind, source_name=src.name, cls=prog.cls, package=package,
        run_note=_run_note(prog, dds or {}), extra=extra, rules=rules))
    return ws


def check(ws: Path) -> tuple[bool, str]:
    proc = subprocess.run(["./check.sh"], cwd=ws, capture_output=True, text=True, timeout=600)
    out = proc.stdout + proc.stderr
    return CHECK_OK in out, out


AGENT_PROMPT = ("Read TASK.md in the current directory and carry it out completely. "
                "You may only edit files in this directory and run ./check.sh.")


def run_agent(llm: Claude, ws: Path, max_turns: int = 40) -> str:
    """Runs a tool-using agent in the workspace. Returns its final message."""
    if llm.key:
        return _api_agent(llm, ws, max_turns)
    cmd = ["claude", "-p", "--model", llm.model, "--effort", llm.effort,
           "--output-format", "json", "--permission-mode", "acceptEdits",
           "--allowedTools", "Read,Write,Edit,Glob,Grep,Bash(./check.sh)",
           "--disallowedTools", "WebFetch,WebSearch,Task",
           "--strict-mcp-config", "--setting-sources", "", "--no-session-persistence"]
    proc = subprocess.run(cmd, input=AGENT_PROMPT, capture_output=True, text=True,
                          timeout=TIMEOUT * 2, cwd=ws)
    if proc.returncode != 0:
        raise LLMError(f"agent rc {proc.returncode}: {(proc.stderr or proc.stdout)[-400:]}")
    try:
        return json.loads(proc.stdout).get("result", "")
    except ValueError:
        return proc.stdout[-400:]


# Minimal tool loop for the Anthropic API (same three powers: read, write, check).
TOOLS = [
    {"name": "read_file", "description": "Read a file in the workspace (relative path).",
     "input_schema": {"type": "object", "properties": {"path": {"type": "string"}}, "required": ["path"]}},
    {"name": "list_files", "description": "List files in the workspace.",
     "input_schema": {"type": "object", "properties": {}}},
    {"name": "write_file", "description": "Write a file in the workspace (relative path, whole content).",
     "input_schema": {"type": "object", "properties": {"path": {"type": "string"}, "content": {"type": "string"}},
                      "required": ["path", "content"]}},
    {"name": "run_check", "description": "Run ./check.sh (compile + smoke run). Prints CHECK OK on success.",
     "input_schema": {"type": "object", "properties": {}}},
]


def _safe(ws: Path, rel: str) -> Path:
    p = (ws / rel).resolve()
    if not str(p).startswith(str(ws.resolve())):
        raise ValueError("path outside the sandbox")
    return p


def _tool(ws: Path, name: str, args: dict) -> str:
    try:
        if name == "read_file":
            return _text(_safe(ws, args["path"]))[:200_000]
        if name == "list_files":
            return "\n".join(str(p.relative_to(ws)) for p in sorted(ws.rglob("*"))
                             if p.is_file() and "build" not in p.parts)
        if name == "write_file":
            p = _safe(ws, args["path"])
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_text(args["content"])
            return f"wrote {len(args['content'])} chars"
        if name == "run_check":
            return check(ws)[1][-6000:]
    except Exception as e:  # noqa: BLE001
        return f"error: {e}"
    return "unknown tool"


def _api_agent(llm: Claude, ws: Path, max_turns: int) -> str:
    msgs = [{"role": "user", "content": AGENT_PROMPT + "\n\n" + (ws / "TASK.md").read_text()}]
    final = ""
    for _ in range(max_turns):
        body = json.dumps({"model": llm.model, "max_tokens": 64000, "tools": TOOLS,
                           "messages": msgs}).encode()
        req = urllib.request.Request(
            "https://api.anthropic.com/v1/messages", data=body, method="POST",
            headers={"x-api-key": llm.key, "anthropic-version": "2023-06-01",
                     "content-type": "application/json"})
        with urllib.request.urlopen(req, timeout=TIMEOUT) as r:
            resp = json.load(r)
        msgs.append({"role": "assistant", "content": resp["content"]})
        uses = [b for b in resp["content"] if b["type"] == "tool_use"]
        final = "".join(b.get("text", "") for b in resp["content"] if b["type"] == "text") or final
        if not uses:
            break
        msgs.append({"role": "user", "content": [
            {"type": "tool_result", "tool_use_id": u["id"], "content": _tool(ws, u["name"], u["input"])}
            for u in uses]})
    return final


def platform_jar(platform_classes: Path, dest: Path) -> Path:
    dest.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory():
        subprocess.run(["jar", "--create", "--file", str(dest), "-C", str(platform_classes), "."],
                       check=True, capture_output=True)
    return dest
