# PLAN-2: from one program to the whole application

*13 Dec 2026. This follows PLAN.md, whose phases 0–3 are done: CBACT04C is translated and verified end to end.*

## Why this is needed

Today the tool proves one program. A teammate's review found these gaps, and each one is real:

| # | Gap | Workstream that closes it |
|---|---|---|
| G1 | Only one program (CBACT04C) | W1 |
| G2 | Each program needs hand-written setup: a spec, loaders, a driver, datasets, faults | W1 |
| G3 | No CICS screens (17 of CardDemo's 31 programs) | W2 |
| G4 | No DB2 (3 programs) | W3 |
| G5 | The reference is GnuCOBOL, not a real mainframe | W4 |
| G6 | One AI run on a public program, so the AI may have seen it before | W5 |
| G7 | No coverage number | W5 |
| G8 | The Java reads like COBOL | W6 |
| G9 | Setup is hard: the CI downloads GnuCOBOL from ftp.gnu.org, which some networks block | W7 |

Most teams will show code being converted. Our edge is **proof**. The plan extends that proof to the whole application: batch, screens and database, checked against a real mainframe.

## Target: one command for a whole repository

```
parity scan  spike/carddemo/app     # inventory: what each program is (batch, CICS, DB2, IMS/MQ) and whether we support it
parity run   spike/carddemo/app     # for each supported program: parse, generate data, translate, verify, mutate, report
parity serve out/                   # the translated CardDemo running in Java: screens in a browser, plus the evidence pack
```

CardDemo inventory:
- **Batch (file only):** 12 programs. CBACT01–04C, CBCUS01C, CBTRN01–03C, CBEXPORT, CBIMPORT, CBSTM03A/B.
- **CICS:** 17 programs. Their EXEC CICS commands are SEND (31), RETURN (27), READ (20), RECEIVE (17), XCTL (10), HANDLE (8), STARTBR/READNEXT/READPREV/ENDBR (21), ABEND, WRITE, REWRITE, DELETE, ASSIGN, ASKTIME, FORMATTIME, WRITEQ and INQUIRE. That is about 19 commands in all, a small enough set to emulate.
- **DB2:** COBTUPDT (batch), plus COTRTLIC and COTRTUPC (CICS and DB2).
- **IMS/MQ modules:** out of scope. The scan lists them as unsupported.

## Workstreams

### W1. Auto-onboarding: no hand-written setup (closes G1, G2)

1. **Scan.** Classify every program and resolve its copybooks. Parse the JCL to find the program behind each step, the files it uses (DD names to datasets) and its PARM, so the JCL supplies the file wiring.
2. **Spec from code.** Build `programs/<P>.json` automatically from the SELECT/ASSIGN clauses, the file descriptions and copybook layouts, the KEY clauses (offsets computed from the layout) and the JCL. The hand-written CBACT04C spec becomes the regression test: the generated spec must equal it.
3. **Generic harness.** Generate the data loaders, unloaders and driver from the spec with one template. Add a small stub library for the mainframe runtime services the programs call (CEE3ABD, CEEDAYS and others).
4. **Generic data.** Generate data by field type (PIC X, 9, S9V99, COMP, COMP-3) plus boundary values (maximum, minimum, zero, negative zero, spaces). Infer which key fields link records across files (for example ACCT-ID), so related records match up. Use CardDemo's own `app/data/ASCII` files as a real-world dataset.
5. **Coverage-guided data.** Use GnuCOBOL's statement trace (`-ftraceall`) to measure which paragraphs and branches the data reaches. For anything not reached, ask the AI for data aimed at that branch, then re-run.
6. **Generic faults (mutation testing).** Apply mutation operators automatically to any translated Java: rounding mode, sign, truncation, comparison operators, off-by-one errors, dropped DEFAULT branches. Report a mutation score. F1–F12 stay as the curated set for CBACT04C.
7. **Wider Java runtime.** Add COMP and COMP-3, SORT, STRING and UNSTRING, INSPECT, CALL of subprograms, and printed reports (line-sequential output).

Done when `parity run` turns all 12 batch programs green with no hand-written files, or lists the exact feature that blocks a program.

### W2. CICS screens (closes G3)

There is no open-source CICS that runs on GnuCOBOL (KICKS needs MVS 3.8, and OpenKicks is commercial), so we build a small one.

1. **COBOL side.** A preprocessor rewrites `EXEC CICS … END-EXEC` into `CALL 'PCICS' USING …`. A GnuCOBOL runtime module implements the roughly 19 commands. File commands use the same indexed files as batch. SEND MAP renders into a 24×80 screen buffer, and RECEIVE MAP reads scripted input.
2. **BMS maps.** Parse the `.bms` macros (DFHMSD, DFHMDI and DFHMDF entries) into field positions and attributes. The symbolic maps already exist in `cpy-bms/`.
3. **Java side.** A `Cics` runtime with the same API. The AI translates each program against it.
4. **Verification.** We replay a *conversation script*: a transaction ID, then key presses and field values, step by step. After each step we compare the screen (24×80), the COMMAREA bytes, the next transaction ID and the state of the files. This is differential testing of pseudo-conversational CICS.
5. **Demo.** Show the COBOL screen next to the Java screen, then click through sign-on, the menu and account view in a browser, with the translated Java running behind it.

Limit to state on slides: both sides run on our own CICS emulation, so the reference is our reading of CICS behaviour. It is not IBM CICS. W4's z/OS access can later run the COBOL side under real CICS.

Order of work: COSGN00C (sign-on), then COMEN01C (menu), then COACTVWC (account view), then the rest.

### W3. DB2 (closes G4)

1. Set up GixSQL (or ocesql) with GnuCOBOL and PostgreSQL. Convert the DB2 DDL in `app-transaction-type-db2/ddl` to PostgreSQL.
2. The Java side uses JDBC against the same database.
3. **Verification.** Compare table dumps before and after each run, plus the SQLCODE sequence and the outputs.
4. **Known differences to document.** DB2 orders text by EBCDIC and PostgreSQL by ASCII, and the SQLCODE numbers differ. The tool must state these as limits; it must not hide them.

Order of work: COBTUPDT (batch), then COTRTLIC and COTRTUPC on top of W2.

### W4. The reference problem (closes G5)

1. **Pluggable reference.** Define a `Reference` interface with two implementations:
   - `gnucobol` (local; what we have today)
   - `zos` (a real IBM mainframe, through the open-source Zowe CLI): upload the data converted to EBCDIC, submit **CardDemo's own JCL**, download the outputs and convert them back.
   - Trap: this is not a plain codepage conversion. On z/OS a signed zoned field keeps its sign in the zone of the last digit (C or D, so `{`, `}` and `A`..`R` in EBCDIC), unlike GnuCOBOL's ASCII `p`..`y`. COMP and COMP-3 bytes must not be converted at all. Use CardDemo's own `app/data/EBCDIC` files and compare decoded field values by layout, not raw bytes.
2. **Calibration report.** Run the batch programs on real z/OS (free, through IBM Z Xplore: *to confirm* that its terms and environment allow uploading our own data and JCL) and diff the results against GnuCOBOL. Result: "GnuCOBOL matched IBM Enterprise COBOL on N records." Any difference becomes a dialect rule that we fix. This turns our weakest point into evidence.
3. **Unisys MCP.** Ask Unisys (the problem owner) for ClearPath MCP access. MCP Express used to be free for evaluation, but its current status is unknown. The Unisys MCP COBOL85 dialect rules from the manuals in `research/manuals/` go into the dialect prompt, behind a `--dialect mcp` switch. Without access to a real MCP system, this stays on the roadmap, and we say so.

### W5. Credibility of the AI result (closes G6, G7)

1. **Renaming test.** Rename every identifier and paragraph in the COBOL automatically (behaviour stays the same), translate it again and verify it again. If the renamed version is still equivalent, memorisation does not explain the result.
2. **Held-out program.** Translate a COBOL program we write ourselves that has never been public.
3. **Pass rates.** Run N translations per program per model (Opus, Sonnet, Haiku) and report pass@1 and the number of repair rounds needed.
4. **Coverage number.** Report statement and paragraph coverage per program, from W1.5.

### W6. Modern Java, still proven (closes G8)

1. **Refactor under proof.** A second AI pass makes the Java idiomatic: records, services and clear names. The same verifier must still say EQUIVALENT, or the change is rolled back.
2. **Regression suite.** Generate JUnit tests from the datasets, so the customer keeps the safety net after the migration.
3. **Online to API.** Expose CICS transactions as REST endpoints, verified with the same conversation scripts.

### W7. Product and setup (closes G9)

1. A Docker image with GnuCOBOL, Java, Python and PostgreSQL, so any machine runs it with one command.
2. A SourceForge mirror as the fallback download for GnuCOBOL in CI.
3. An HTML evidence pack: inventory, per-program verdicts, diffs, coverage and mutation score, which auditors can read.
4. Performance: COBOL run time compared with Java run time.

## Order and timing

The pitch window is 13–14 Dec, so this is tiered:

| Tier | When | Content |
|---|---|---|
| **T0: first, today** | hours | Backup video of `parity demo` and the F1 fault run; screenshots; 8 slides. The demo is pinned at git tag `pitch-safe` |
| **T1: before the pitch, if time allows** | about 1 day | `parity scan` over all of CardDemo (read-only; answers "whole repo"); W1.2–1.4 on CBACT02C, CBACT03C and CBCUS01C (1 file each, no COMP-3, only CALL CEE3ABD); then CBTRN02C (6 files); W5.1 renaming test; W5.4 coverage (`cobc --coverage`/`-ftraceall`, both confirmed present); W7.2 mirror |
| **T2: before the finale** | days | CBACT01C (COMP-3, variable-length records, 2 CALLs), CBTRN01/03C, W7.1 Docker, W2 CICS (sign-on, menu, account view), W3 DB2 (COBTUPDT), W4.1–4.2 z/OS calibration, W1.5–1.7, W6.1–6.2 |
| **T3: roadmap** | later | All 17 CICS programs, the browser UI for all screens, Unisys MCP, IMS/MQ |

## How we build it

Rule: `main` stays pitch-safe. All PLAN-2 work happens on branches, merged only with green CI. The demo can't break from W1 changes: when the prompt changes, translate falls back to the last verified translation (tested with `claude` off PATH). Slides claim only what is merged and green.

Same method as PLAN.md:
- One subagent per workstream package, each on its own branch in its own worktree.
- An independent reviewer per package, who sees only the code and the contract.
- The builder fixes the findings, then the lead verifies and merges.
- Contracts are written first, in CONTRACTS.md.

Packages that can run in parallel:
- T1: W1 scan and spec · W1 harness and data · W5 renaming and coverage · W7 setup.
- T2: W2 COBOL side · W2 Java side · W3 · W4.

## Needs from the team

| Need | Who | Why |
|---|---|---|
| Pitch slot time, and the finale dates | Team | Decides how much of T1 to attempt |
| IBM Z Xplore account (free; sign up yourself) and a check of its terms | Team | W4 real-mainframe reference |
| Ask Unisys mentors about MCP access (MCP Express or a hosted ClearPath) | Team | W4.3 |
| OK to install: PostgreSQL (brew), GixSQL (GitHub source), Zowe CLI (npm), Docker | Team | W3, W4, W7 |
| Claude usage budget: about 30 AI translations plus many build and review agents | Team | Every workstream |
