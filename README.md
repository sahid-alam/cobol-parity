# c2j: COBOL codebase → Java project

Point it at a COBOL codebase and it gives you a complete Maven project:
- one Java class for every program
- a COBOL-semantics runtime
- a JCL job runner
- a console stand-in for CICS

The AI is Claude.

```sh
cd c2j
uv venv && uv pip install -e .            # or: pip install -e .
export ANTHROPIC_API_KEY=sk-...           # or be logged in to the `claude` CLI

c2j scan    ../spike/carddemo                                   # inventory: programs, kinds, calls, files, jobs
c2j convert ../spike/carddemo -o ../examples/carddemo-java \
            --data ../spike/carddemo/app/data/ASCII             # convert everything, build target/app.jar
c2j run ../examples/carddemo-java list                          # programs and JCL jobs in the Java app
c2j run ../examples/carddemo-java job READCARD                  # run a converted JCL job
c2j run ../examples/carddemo-java cics COSGN00C                 # run a converted CICS screen on the console
```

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

Provider: if `ANTHROPIC_API_KEY` is set, c2j calls the Anthropic Messages API directly. Otherwise it uses the logged-in `claude` CLI.

## Layout

- `c2j/`: the tool (Python plus Java scaffold)
- `examples/carddemo-java/`: AWS CardDemo (44 programs, 30k lines of COBOL) converted by c2j
- `spike/carddemo/`: the AWS CardDemo source (git submodule)
- `prototype/`, `research/`, `ppt/`: the earlier single-program equivalence prototype and background material

Clone with `git clone --recurse-submodules`.
