# cobol-parity: Round 2 prototype plan

**Goal:** an industry-grade terminal tool that converts a real COBOL program to Java and proves the two behave the same. It does this by running both on the same data and comparing every output byte. The first target is CBACT04C (CardDemo's monthly interest calculator).

**Honest scope:** one program, with GnuCOBOL as the reference (not Unisys MCP). Every number on a slide comes from a real run.

## The product: `parity`, a terminal tool

It runs in any terminal, with colour tables and progress output (Python + `rich`, both open source).

```
parity parse     CBACT04C   # files, record layouts (with offsets), paragraphs, call graph, business rules -> JSON
parity gen       CBACT04C   # seeded test datasets, edge cases included
parity translate CBACT04C   # AI writes Java from the parse context (Claude CLI; cached replay if offline)
parity verify    CBACT04C   # run COBOL + Java on every dataset, byte-level + field-level diff, final-state compare
parity faults    CBACT04C   # plant typical AI mistakes, prove each one is caught
parity report    CBACT04C   # evidence report: rules -> Java lines -> tests, assumptions, results
parity demo      CBACT04C   # all of the above, in order, for the pitch
```

## What the judges see (3–4 min)

1. `parity demo CBACT04C`. The parse step shows the files, layouts and 6–8 business rules.
2. The AI translates live, or replays the cache if the model or network fails.
3. Verify: N datasets, M records, byte-for-byte match, timestamps masked.
4. The catch: a typical AI mistake (rounding, "fixing" the last-account quirk) goes red, e.g. `TRAN-AMT: COBOL -19.53 / Java -19.54`. The repair loop turns it green.
5. Evidence report: X/Y planted faults caught, rule traceability, assumptions.

## Repo layout (on GitHub; made private later)

| Path | Owner | What |
|---|---|---|
| `prototype/parity/` | Python package | CLI, parser, generator, runner, comparator, report |
| `prototype/tests/` | pytest | Unit tests for every Python module |
| `prototype/cobol/` | COBOL | Loaders, account unloader, driver, abend stub |
| `prototype/java/` | Maven project | `runtime/` COBOL-behaviour library + JUnit; `app/` translated programs |
| `prototype/CONTRACTS.md` | me | Interfaces every agent builds against |
| `.github/workflows/ci.yml` | CI | Install GnuCOBOL + JDK, run ruff, pytest, `mvn verify`, and a full `parity verify` |

**Quality tools:** ruff (Python lint and format), pytest, JUnit 5, Maven with the Spotless and SpotBugs plugins, and GitHub Actions CI. Maven gets installed via Homebrew.

## How we build it: subagent workflow

I am the lead. I write the contracts, hand out work packages, review, and merge. Each package is built by a subagent in its own git worktree, so packages run in parallel without clashing.

```
Phase 0  (me)        contracts + raw-byte facts from GnuCOBOL + repo skeleton + CI skeleton
Phase 1  (parallel)  A: COBOL harness + test data generator
                     B: Java runtime library + JUnit
                     C: Parser (cobc -E + extractor -> JSON)
                     D: Terminal UI shell + report rendering
Phase 2  (parallel)  E: Reference translation Cbact04c.java + Java runner + comparator / verify + planted faults
                     F: AI translate command (Claude CLI + cache) + bounded repair loop driven by verify diffs
Phase 3              Integration: parity demo end to end, CI green, README
Phase 4              Demo polish, backup video, screenshots, slide content (8 slides)
```

### Code review gate (every package, before merge)

1. **Automatic:** ruff, pytest, `mvn verify` (tests, Spotless, SpotBugs) must pass.
2. **Independent reviewer subagent:** a fresh agent sees only the code and the contract, not the builder's reasoning, so its review isn't anchored on the builder's. It looks for bugs, COBOL-semantics mistakes, missing tests and weak checks.
3. **Me:** final read. I fix or send the package back, then merge.
4. **Before the pitch:** a full-repo review of the final branch.

### Definition of done (whole prototype)

- `parity verify` matches on every dataset, and CI runs it on every push.
- Planted faults: every one goes red, each with a field-level diff.
- A fresh clone works with `git clone --recurse-submodules` plus the README steps.
- No number in the slides that didn't come from a run.

## Phase 0 facts to pin down first (they shape every package)

- How GnuCOBOL writes signed numbers into files (sign byte encoding) with `-std=ibm`.
- What fills the unset parts of a record (TRAN-DESC tail, FILLER).
- Whether the last account is ever rewritten (the loop looks like it skips it).
- Truncation and overflow on COMPUTE and ADD without ROUNDED / ON SIZE ERROR.
- Which record a duplicate alternate-key read returns (or keep one card per account).

## Risks

| Risk | Plan |
|---|---|
| Model or network fails live | Cached translation replays; verification still runs live |
| GnuCOBOL quirks | Pin raw bytes in Phase 0; the Java copies what the bytes show |
| Weak test data gives a false green | Planted faults must go red |
| Subagents drift from each other | Strict CONTRACTS.md; reviewer checks against it |
| Time | After Phase 2 E there is always a working demo |
