# c2j: COBOL codebase → Java project

*Part of [EquiMigrate](../README.md). This is the detailed guide to the converter.*

Point it at a COBOL codebase and it gives you a complete Maven project:
- one Java class for every program
- a COBOL-semantics runtime
- a JCL job runner
- a console stand-in for CICS

The AI is Claude.

**Demo video (3.5 min, with paused captions and infographics):** [`c2j-demo/c2j-demo-full.mp4`](../c2j-demo/c2j-demo-full.mp4). It shows the CardDemo codebase going through scan, parallel conversion, the sandboxed agent in Docker, the converted JCL jobs and a CICS screen running, and the results.

![results](../c2j-demo/full-199.png)

```sh
uv venv && uv pip install -e .            # or: pip install -e .
export ANTHROPIC_API_KEY=sk-...           # or be logged in to the `claude` CLI

c2j scan    ../spike/carddemo                                   # inventory: programs, kinds, calls, files, jobs
c2j convert ../spike/carddemo -o ../examples/carddemo-java \
            --data ../spike/carddemo/app/data/ASCII \
            --data ../examples/carddemo-java/sample-data        # convert, build, run every JCL job
c2j run ../examples/carddemo-java list                          # programs and JCL jobs in the Java app
c2j run ../examples/carddemo-java job READCARD                  # run a converted JCL job
c2j run ../examples/carddemo-java cics COSGN00C                 # run a converted CICS screen on the console
```

## Agent sandbox (OpenCode-style) and Docker

`--mode agent` gives every program its own isolated workspace. The workspace holds the COBOL, the copybooks it uses, the platform jar, sample data and a `check.sh`. A tool-using Claude agent works inside it:
- it reads the files, writes `out/<Class>.java` and runs `./check.sh`
- the check compiles the Java and then runs it on the sample data
- the agent iterates until the check prints `CHECK OK`

The agent may only edit files in its workspace and run `./check.sh`. c2j then runs the check again itself before accepting the result.

With `--sandbox docker`, `check.sh` runs inside a throwaway container. The container has no network and only the workspace mounted, so generated code never runs on the host:

```sh
docker build -t c2j .                             # JDK 21 + Maven + Python + claude CLI + c2j
c2j convert <repo> -o <out> --mode agent --sandbox docker --data <data>
docker run --rm -e ANTHROPIC_API_KEY -v "$PWD":/work c2j convert /work/cobol -o /work/java   # c2j itself in a container
```

In the default `--mode fast`, programs are translated in one shot. Only the ones that still fail after the compile-repair rounds escalate to the sandboxed agent.

## Robust end to end: smoke test and self-healing

After the build, c2j runs the converted application as a batch cycle on the seeded data:
- every JCL job runs, in dependency order
- jobs that abended get a second pass, in case a later job produced their input

If a program crashes with a Java exception, it goes back to the sandboxed agent with the stack trace and the same data. The agent must make it run, and then the project is rebuilt.

The platform also implements the z/OS utilities CardDemo's JCL uses, so jobs run whole:
- IEFBR14
- IDCAMS: DELETE, DEFINE, REPRO
- SORT: FIELDS, INCLUDE/OMIT COND, OUTREC, SYMNAMES
- IEBGENER

It also expands JCL procedures and resolves `&CNTLLIB(member)` control cards. A step's inline SYSIN is passed to the program as stdin, so COBOL `ACCEPT` reads it.

On AWS CardDemo, all 11 JCL jobs that contain converted programs run end to end:
- READACCT, READCARD, READCUST, READXREF
- INTCALC, POSTTRAN
- CBEXPORT, CBIMPORT
- CREASTMT: SORT → IDCAMS → statements
- TRANREPT: REPROC → SORT → report
- WAITSTEP

## What `convert` does

1. **Scan** the whole tree:
   - COBOL programs (`.cbl` `.cob`), copybooks (`.cpy`), BMS maps, JCL, CICS CSD
   - each program is classified as batch, called subprogram or CICS online, and flagged for SQL, IMS, MQ and file use
   - the call graph (CALL, LINK, XCTL), DD names, JCL steps and their datasets, and CICS transaction ids
2. **Translate** every program with Claude, in parallel (`-j 8` by default):
   - the prompt holds the program, all the copybooks it uses (recursively), and the platform and runtime API
   - each program targets a fixed interface (`CobolProgram.run / call / handle`), so programs compile on their own and call each other through `Programs.call("X", ...)`
3. **Compile and repair**: each class is compiled with `javac`. Errors go back to Claude, up to `--max-repairs` rounds (default 2).
4. **Assemble** a Maven project:
   - the runtime and platform sources
   - a manifest of programs, jobs and transaction ids
   - `README.md` and `CONVERSION_REPORT.md`
   - then `mvn package` builds `target/app.jar`
5. **Resume**: programs that already converted and whose source is unchanged are reused on the next run. Use `--only A,B` to redo a few.

## Options

| Flag | Default | |
|---|---|---|
| `-j/--jobs` | 8 | programs translated in parallel |
| `--model` | `claude-sonnet-5-5` | any Claude model id |
| `--max-repairs` | 2 | compile-repair rounds per program |
| `--only` | all | comma-separated program ids |
| `--data` | none | sample data files; copied to `data/<DSN>.txt` for JCL datasets whose name contains the file name |
| `--package`, `--name` | from repo name | Java package and artifact |
| `--mode` | `fast` | `fast`: one-shot, plus repair, plus escalation to the agent. `agent`: the sandboxed agent for every program |
| `--sandbox` | `local` | `docker`: the agent's compile and run checks execute in a throwaway container with no network |
| `--no-smoke` | off | skip running the JCL jobs after the build |

Provider: if `ANTHROPIC_API_KEY` is set, c2j calls the Anthropic Messages API directly. Otherwise it uses the logged-in `claude` CLI.

## Layout

- `c2j/` (this folder): the tool (Python plus Java scaffold)
- `examples/carddemo-java/`: AWS CardDemo (44 programs, 30k lines of COBOL) converted by c2j
- `spike/carddemo/`: the AWS CardDemo source (git submodule)
- `prototype/`: **parity**, the byte-level equivalence verifier (see the [main README](../README.md))

Clone with `git clone --recurse-submodules`.
