# cobol-parity contracts

Every work package builds against this file. Change it only through the lead.

## 1. Toolchain

| Tool | Version | Use |
|---|---|---|
| GnuCOBOL | 3.2 | `cobc -x -std=ibm`, the reference ("oracle") |
| Java | 21 | Target language |
| Maven | 3.9+ | `prototype/java/` (parent POM plus modules `runtime` and `app`) |
| Python | 3.12 | `prototype/parity/`, venv in `prototype/.venv` (`uv pip install -e '.[dev]'`) |
| Lint and test | ruff, pytest, JUnit 5, Spotless (google-java-format), SpotBugs | Must pass before merge |

Paths are relative to `prototype/` unless they start with `spike/`, which is `<repo>/spike/`.

## 2. GnuCOBOL facts (verified 13 Dec on real CBACT04C runs; fixture in `tests/fixtures/probe/`)

1. **Zoned decimal sign (ASCII convention).** Positive and unsigned values are plain digits. Negative values store the last digit + 0x40: `0`→`p` … `9`→`y`, e.g. −12.34 in S9(4)V99 is `00123t`.
2. **EBCDIC overpunch is not decoded.** `{`, `A`–`I`, `}`, `J`–`R` (used in CardDemo's own ASCII data files) give garbage. Test data must use fact 1's encoding.
3. **Store without ROUNDED truncates toward zero:** 19.536 → 19.53, −24.6912 → −24.69.
4. **Store without ON SIZE ERROR drops high-order digits silently:** 8333324999.916 into S9(9)V99 → 333324999.91. ADD into S9(10)V99: 10015824998.99 → 15824998.99. The sign is decided before that truncation, so an overflow to all zeros stays negative (`-1000` into S9(3)V9 → `000p`). COMPUTE decides the sign after low-order truncation (`-0.04` into S9(3)V9 → `0000`), while MOVE keeps the source sign (`-0.001` into S9(4)V99 → `00000p`).
5. **WORKING-STORAGE without VALUE starts as low-values (0x00 bytes).** STRING leaves the rest of the target untouched. So TRAN-DESC after `'Int. for a/c ' + ACCT-ID` has 76 trailing 0x00 bytes, and the TRAN-RECORD FILLER (bytes 330–349) is 0x00.
6. **Last-account quirk:** the main loop exits as soon as END-OF-FILE = 'Y', so `1050-UPDATE-ACCOUNT` never runs for the **last** account. Its balance and cycle credit/debit stay unchanged. The Java must reproduce this.
7. **DEFAULT fallback:** a missing (group, type, cat) in DISCGRP gives status 23. It prints two DISPLAY lines and rereads with group `DEFAULT`.
8. **Timestamps:** `YYYY-MM-DD-HH.MM.SS.cc0000` (26 bytes) in TRAN-ORIG-TS and TRAN-PROC-TS. Masked in the compare.
9. **Line-sequential input:** lines shorter than the record are padded with spaces. A line longer than the record, or a full-length last line **without** a newline, gives status 06 and a spurious extra record, so every dataset file ends with `\n`. CR before LF is stripped.
10. **DISPLAY formats:** group and PIC X items print raw bytes. Signed zoned prints digits plus a trailing sign with no decimal point (`00000001953-`, negative zero `0000-`). Unsigned zoned prints digits. Binary prints a sign plus digits padded by storage size (2 bytes → 5, 4 → 10, 8 → 20), so S9(9) COMP 999 prints `+0000000999`.
11. **Abend path (CEE3ABD stub):** rc 16. stdout ends `ABENDING PROGRAM\n` then `ABEND +0000000999\n`, with no END line. libcob's implicit-CLOSE warnings go to stderr and are not compared. Output files keep what was written before the abend.
12. **A non-zero rate whose interest truncates to zero still writes a transaction** (amount `00000000000`). ADD into WS-TOTAL-INT (S9(9)V99) also drops high-order digits. Accounts with no TCATBAL rows are never rewritten.
13. **`-std=ibm` turns on arithmetic-osvs:** some intermediate results are truncated to the largest target/operand scale, depending on the expression's shape (`A/C*C` with C a field truncates `A/C`). CBACT04C's `(A*B)/1200` is unaffected: the final quotient keeps 38+ digits.
14. **MOVE of a signed field must copy the sign as stored** (including negative zero). Translate `MOVE WS-MONTHLY-INT TO TRAN-AMT` with a byte copy or `Zoned.move`, not decode-then-encode.
15. **Indexed (BDB):** REWRITE of a missing key returns 21. A duplicate alternate key on WRITE returns 00 when declared WITH DUPLICATES; for a unique alternate key, a sequential-access WRITE returns 21 (22 under random access). `cobc -x` needs the driver as the first source file.

## 3. Program spec

`programs/<PROGRAM>.json` describes a program: source, copybooks, driver, files, keys and masks. Read it through `parity.paths.load_spec()`. Never hard-code file names or offsets in generic modules.

## 4. Data and run layout

```
out/<PROGRAM>/
  parse.json                         # from parse (C)
  datasets/<name>/<file>.txt         # line sequential, one record per line, exactly `length` bytes, sorted by primary key
  datasets/<name>/meta.json          # {"name", "seed", "tags": [...], "records": {file: n}, "description"}
  runs/<dataset>/<side>/             # side = "cobol" or "java:<impl>"  (impl = reference | translated | fault-<id>)
      transact.out  acct.out         # fixed-length records, no newlines (names from spec "output")
      stdout.txt  rc.txt
  impl/<impl>/classes                # compiled candidate Java (translated, faults)
  results/verify-<impl>.json         # list of Comparison (dataclasses.asdict), written by cli via report.save_results
  results/faults.json                # list of FaultResult, written by cli via report.save_results
  report.json  report.md             # from report.build_report, reads parse.json + results/*
```

Datasets: `edge` (hand-made), `edge-single` (single-record), `edge-empty` (empty-input), `abend-missing-default` (tag `abend-missing-default`), plus `seed-001` … `seed-NNN` (random, reproducible from the seed). `meta.json` also carries `cases` (tag, accounts, note) and `expected` (rc, transactions, accounts; hand-computed, verified against GnuCOBOL). `rc.txt` holds `"<rc>\n"`; `stderr.txt` is kept but never compared.

Required edge tags: `trunc-boundary` (third decimal ≥ 5), `negative-balance`, `zero-rate`, `default-fallback`, `multi-category`, `overflow-monthly-int`, `overflow-balance`, `last-account`, `single-record`, `empty-input`.

Data integrity:
- Every TCATBAL account exists in ACCTDATA and has exactly one CARDXREF row.
- DEFAULT exists for every (type, cat) used.
- Datasets that deliberately abend are tagged `abend-*` and must not be mixed into match statistics.

## 5. Shared Python model (`parity/model.py`, `parity/paths.py`, `parity/zoned.py`; owned by the lead)

```python
RunResult(program, dataset, side, rc, seconds, run_dir: Path, outputs: dict[str, Path], stdout: Path)
FieldDiff(file, record, field, offset, length, cobol: str, java: str)
Comparison(program, dataset, impl, files: dict[str, FileStats], stdout_equal: bool, rc_cobol: int, rc_java: int, diffs: list[FieldDiff])
    FieldDiff.file is the spec file name ("transact", "acctdata"); "stdout" for console lines
    FieldDiff.cobol / .java hold the raw field text (ISO-8859-1), never pre-decoded; renderers decode
    FileStats(records_cobol, records_java, records_equal)
    .ok -> bool
Fault(id, title, category, description)
FaultResult(fault: Fault, caught: bool, first_diff: FieldDiff | None, detail: str)
Translation(source: Path, cached: bool, seconds: float, provider: str, model: str, note: str)
zoned.encode(value: Decimal, int_digits, scale, signed, *, move=False) -> str   # facts 1, 3, 4
zoned.decode(text: str, scale, signed) -> Decimal
```

## 6. Python module ownership and API

| Module | Package | Public API |
|---|---|---|
| `parity/gen.py` | A | `generate(program, count=20, seed=1) -> list[Path]` (dataset dirs) |
| `parity/cobol.py` | A | `build(program) -> Path` (bin dir, rebuilds only when sources change); `run(program, dataset) -> RunResult` (fresh indexed files in a temp dir every run, then unload) |
| `parity/parse.py` | C | `parse(program) -> dict` and writes `parse.json` (schema in §8) |
| `parity/layout.py` | C | `record_layout(program, file) -> list[Field]`, where `Field(name, offset, length, kind: "alpha"/"zoned", int_digits, scale, signed)` |
| `parity/cli.py` | D | `main()`: `parity {parse,gen,translate,verify,faults,report,demo} PROGRAM [opts]` |
| `parity/report.py` | D | `save_results(program, name, items) -> Path`; `build_report(program) -> Path`; rich rendering helpers used by cli |
| `parity/javarun.py` | E | `build() -> Path` (mvn package, returns runtime jar); `compile_candidate(program, impl, source: Path) -> Path`; `run(program, dataset, impl="reference") -> RunResult` |
| `parity/compare.py` | E | `compare(program, cobol: RunResult, java: RunResult) -> Comparison`; `verify(program, impl="reference", datasets=None) -> list[Comparison]` |
| `parity/translate.py` | F | `translate(program, provider="claude", use_cache=True, *, repair=True, max_rounds=3) -> Translation`; cache precedence: exact key → `latest.json` (verified only) → live call; failed reruns never overwrite a verified entry; always writes the source to `out/<P>/impl/translated/<Class>.java` (that is `Translation.source`); cache in `cache/<PROGRAM>/` (committed) |
| `parity/faults.py` | E | `FAULTS: list[Fault]`; `apply(program, fault_id) -> Path` (writes the patched source and compiles it to `impl/fault-<id>/classes`, so `verify --impl fault-<id>` works); `run_faults(program, datasets=None) -> list[FaultResult]` (tries `edge` first, stops at the first dataset that catches each fault) |

Modules talk only through these functions and the §4 files. No module prints except `cli.py` and `report.py`. The others return data or raise `ParityError` from `parity/model.py`.

## 7. Java contract

- Groups: `com.cobolparity.runtime` (module `java/runtime`, package B) and `com.cobolparity.app` (module `java/app`, package E).
- **Program entry:** `java -cp <runtime.jar>:<impl classes> com.cobolparity.app.Cbact04c <PARM-DATE>`, with the COBOL environment names:
  - `TCATBALF`, `XREFFILE`, `ACCTFILE`, `DISCGRP`: input `.txt` paths (line sequential)
  - `TRANSACT`: output path (fixed 350-byte records)
  - `ACCTOUT`: final account state (fixed 300-byte records, primary-key order, all accounts), written on the abend path too
  - stdout must be identical to the COBOL program's DISPLAY output, line for line. Exit code 0, or 16 after the abend lines (`ABENDING PROGRAM`, then `ABEND ` and the code as GnuCOBOL displays it).
- **Runtime library (B), minimum API:**
  - `Zoned`: decode/encode on `byte[]` with offset, length, scale, signed (facts 1–4).
  - `Num.fit(BigDecimal v, int intDigits, int scale, boolean signed, boolean rounded)`: COBOL store semantics. Not rounded means `RoundingMode.DOWN`; rounded means `HALF_UP`. Then high-order truncation. `Num.sizeError(...)` reports whether ON SIZE ERROR would trigger.
  - `Alpha.move(byte[], off, len, String)` pads with spaces or truncates on the right; `Alpha.get`.
  - `CobRecord`: a fixed `byte[]` that starts as low-values, with typed get/put by offset.
  - `Str.delimitedBySize(CobRecord, off, len, String... parts)`: STRING semantics; the target's tail is untouched.
  - `IndexedFile`: in-memory, key-ordered emulation loaded from line-sequential text. Supports `read(key)` → status `00`/`23`, `readAlt(altKey)` (first duplicate, insertion order), `rewrite`, sequential `next()`, and `writeFixed(Path)` in key order.
  - `LineSeq` reader, `FixedWriter`.
- As built (package B): `read`/`readAlt`/`next` take a `CobRecord into` and copy only on status 00; `next` gives 00, then 10, then 46; `sizeError(v, intDigits, scale, rounded)`; extras `IndexedFile.write`, `Display` (DISPLAY-exact formatting), `Zoned.move`, `CobRecord.moveZoned`, `Num.div` (= cob_decimal_div), `Num.align` (osvs intermediate truncation). Text is ISO-8859-1 throughout.
- Every runtime method has JUnit tests. Expected values come from GnuCOBOL itself: a probe COBOL program's output is checked in as a golden file, not hand-computed.
- Translated programs carry `// RULE <id>` comments that tie the code to the rule ids in `parse.json`.

## 8. parse.json schema (C)

```json
{
  "program": "CBACT04C", "source": "...", "lines": 652,
  "files": [{"select": "TCATBAL-FILE", "assign": "TCATBALF", "organization": "INDEXED", "access": "SEQUENTIAL",
             "record_key": "FD-TRAN-CAT-KEY", "alternate_keys": [], "status": "TCATBALF-STATUS",
             "fd_record": "FD-TRAN-CAT-BAL-RECORD", "length": 50, "open_mode": "INPUT"}],
  "records": {"TRAN-CAT-BAL-RECORD": [{"level": 10, "name": "TRANCAT-ACCT-ID", "pic": "9(11)", "usage": "DISPLAY",
                                       "offset": 0, "length": 11, "kind": "zoned", "int_digits": 11, "scale": 0, "signed": false}]},
  "paragraphs": [{"name": "1300-COMPUTE-INTEREST", "line": 0, "performs": ["1300-B-WRITE-TX"],
                  "statements": [{"verb": "COMPUTE", "line": 0, "text": "..."}]}],
  "call_graph": [["MAIN", "0000-TCATBALF-OPEN"]],
  "rules": [{"id": "R1", "kind": "compute|condition|fallback|control-break|io|quirk", "paragraph": "...",
             "line": 0, "text": "...", "summary": "plain-English one line", "semantics": "e.g. truncates to 2 decimals (no ROUNDED)"}],
  "assumptions": ["..."]
}
```

**Additions approved (package C):** top-level `rules_skipped` {status_checks, flag_conditions, counters, boilerplate_paragraphs}; a synthetic `MAIN` paragraph for code before the first paragraph; statements carry `depth` and, when from a copybook, `copybook`/`copybook_line`; marker statements (`ELSE`, `WHEN`, `AT END`, `INVALID KEY`, `ON SIZE ERROR`, `NEXT SENTENCE`, `?`); `records` keys `NAME@line` for FILLER or duplicate 01s, entries may carry `occurs`, `redefines`, `value`, `conditions`, and `kind` may also be `packed`, `binary`, `float`, `edited`, `pointer`, `national`; STRING rules use kind `compute`; `Field` ends with `level`, `pic`; public helper `parse_source(source, copybooks, flags)` for programs without a spec. A field whose offsets can't be determined (unsupported USAGE, SIGN, SYNC, PIC N, P scaling, larger REDEFINES) omits `offset`/`length`, carries `"offset_unknown": true`, and adds an assumption; `record_layout` raises ParityError for such records. The quirk detector makes no claim whenever it cannot prove one (SECTION/THRU/GO TO/ALTER/DECLARATIVES, non-literal writes, unmodelled conditions).

## 9. Git and review

- One branch per package: `pkg/<letter>-<name>`. Stay inside the owned files; touch shared files only by asking the lead.
- CLI exit codes: 0 all good, 1 behaviour mismatch, a planted fault not caught, or (for `report`) a verdict other than EQUIVALENT incl. INCOMPLETE, 2 error (ParityError, build failure).
- The verdict EQUIVALENT requires: the translated implementation verified on every non-abend dataset currently on disk, equal rc, and a non-empty fault suite with every fault caught. Anything less is INCOMPLETE. Never show green on zero records compared.
- Before handing back: `ruff check`, `ruff format --check`, `pytest`, `mvn -q verify` must all pass.
- Handback note: what was built, how it was tested, and known gaps.
- Every package then gets an independent review agent (code plus this contract only), then the lead's review, then merge.
