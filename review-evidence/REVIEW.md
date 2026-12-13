# cobol-parity: review and test run (13 Dec 2026)

Environment: Ubuntu 24.04 cloud container, GnuCOBOL 3.2 built from source with Berkeley DB, OpenJDK 21, Maven, Python 3.12.
Repo commit `b516593` (with the `spike/carddemo` submodule).

## Verdict

**For one program, yes: it really converts COBOL to Java.** CBACT04C is the CardDemo monthly-interest batch job (652 lines, 5 files).
The proof is not "it compiles". GnuCOBOL and the Java both run on 24 datasets, and the outputs match byte for byte.

**For a whole repo, no.** You cannot point it at a repository and have it convert everything.
It has no OpenCode or container integration, no repo-wide slicing and no automatic boundary detection.
Each program needs a hand-written spec (`programs/<P>.json`), a COBOL driver, loader and unloader programs, test-data generators and fault definitions.
Today only CBACT04C has these.

## What I ran

| Check | Result |
|---|---|
| `pytest -q` (with real GnuCOBOL) | 259 passed |
| `mvn verify` (runtime + reference Java, Spotless, SpotBugs) | passed |
| `parity demo CBACT04C` (replays the AI translation committed in `cache/`) | EQUIVALENT, exit code 0, about 17 s |
| **Fresh live AI translation** `parity translate CBACT04C --no-cache` | 710-line Java in 220 s, **24/24 datasets equal on the first attempt, 0 repair rounds** (`live-translation/`) |
| The live Java is not a copy | It differs from the committed cached answer on about 660 lines and from the hand-written reference on most lines |
| Planted faults (rounding, float, sign, overflow, low-values, quirk "fixed"…) | 12/12 caught, each with a field-level diff |
| `parity demo CBACT01C` (another program) | `error: no program spec`, exit code 2 |
| Generic parser (`parse_source`) over all 31 CardDemo programs | 11 parse, 20 fail. All 18 CICS online programs fail on missing BMS map copybooks (GnuCOBOL has no CICS). CBEXPORT, CBIMPORT and CBSTM03A also fail. |

## How it works (pipeline)

1. **parse**: deterministic, no AI. `cobc -E` expands the copybooks, then a hand-written tokenizer and parser builds:
   - files and record layouts, with byte offsets
   - paragraphs and statements
   - the call graph
   - business rules (compute, condition, fallback, control-break, io, quirk), for example the "last account never updated" quirk

   The output is `parse.json`. This is the "extract" step. The units it slices into are paragraphs and records; it does not slice a whole repo.
2. **gen**: hand-made edge datasets plus 20 seeded random ones, aimed at the boundaries: truncation, overflow, negative zero, the DEFAULT fallback, empty input, and an abend case.
3. **translate**: builds a prompt of about 69 KB: the expanded source, layouts, rules, the Java runtime API and GnuCOBOL dialect notes. It sends the prompt to the `claude` CLI with no tools.
   - The answer is compiled and verified.
   - If verification fails, a repair loop of up to 3 rounds feeds the diffs back to the model.
   - Verified answers are cached so they can be replayed offline.
4. **verify**: GnuCOBOL (the reference) and the Java run on every dataset. Output files, stdout and exit codes are compared byte for byte; only the timestamp bytes are masked.
5. **faults**: plants 12 typical AI mistakes and checks that verify catches each one. This shows the test data is strong enough.
6. **report**: scoreboard plus `report.md`. The verdict is EQUIVALENT only if every check passes.

## Gaps against "give it a repo and it converts"

- **Spec per program.** Each program needs `programs/<P>.json` plus hand-written COBOL harness files (`cobol/DRV04.cbl`, `LD_*.cbl`, `UL_*.cbl`).
- **Fixed parts that are CBACT04C-specific:**
  - test-data generators and fault definitions (`gen.py`, `faults.py`)
  - the Java runtime is generic, but the app module holds only `Cbact04c`
- **No CICS, DB2 or BMS support**, so most of CardDemo cannot run under the GnuCOBOL reference at all.
- **No repo scanning.** There is no JCL or job-flow analysis and no program dependency graph across programs.
- **No OpenCode or container sandbox.** The AI step is a single `claude -p` call. The OpenCode and Docker ideas appear only in `research/` and `ppt/`.
- **README setup is incomplete.** CI downloads GnuCOBOL from ftp.gnu.org; behind restricted networks, SourceForge serves the same tarball.

## Files

- `recordings/00_full_walkthrough.mp4`: all scenes, about 1 min 47 s
- `recordings/s1…s9.mp4`: one per step
- `recordings/*.cast`: asciinema replays
- `screenshots/s1…s9.png`: the full output of each step
- `live-translation/`:
  - the Java Claude wrote live during this review, with its attempt metadata
  - the parse-all results
