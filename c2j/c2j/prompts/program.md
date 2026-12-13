You are converting one program of a COBOL codebase into Java 21, as part of a full-codebase
migration into one Maven project. Translate the WHOLE program faithfully: every paragraph, every
branch, every file operation, every DISPLAY, the same return codes. Do not summarize, do not leave
TODOs, do not omit logic. Keep COBOL semantics (fixed-length records, truncation without ROUNDED,
decimal arithmetic with BigDecimal, never double; PIC X fields padded with spaces).

## The program

- PROGRAM-ID: {program_id}
- Kind: {kind}   Features: {features}
- Write exactly one Java file: `package {package};` declaring `public final class {cls} implements CobolProgram`
  with a public no-arg constructor.

{kind_rules}

## Platform API you must use (already in the project; do not redefine these classes)

Package `com.cobolparity.platform`:
- `interface CobolProgram { default int run(String[] args); default int call(CobRecord... using); default void handle(CicsContext cics); }`
- `Programs.call(String programId, CobRecord... using)` for `CALL 'X' USING ...` (BY REFERENCE: the callee
  writes into the same CobRecord bytes). Programs.get(id) for a fresh instance. Known programs in this
  codebase: {known_programs}. Calls to programs NOT in this list (system/vendor routines such as
  CEE3ABD, CEEDAYS, MVSWAIT, COBDATFT, MQ*, CBLTDLI) must be implemented inline as a small private
  helper with the same observable effect (e.g. CEE3ABD: print the abend and return code 16 / exit),
  or a clear `UnsupportedOperationException` for IMS/MQ middleware calls.
- `Dd.path(String ddName) -> java.nio.file.Path` resolves `SELECT f ASSIGN TO DDNAME` to a file.
  Sequential/line-sequential files are text files with one fixed-length record per line;
  INDEXED (VSAM KSDS) files are also stored as one record per line, sorted by key: load them into an
  `IndexedFile` (or a TreeMap) at OPEN and write them back at CLOSE if opened I-O/OUTPUT.
  FILE STATUS codes must be set like COBOL does ('00', '10' at end, '23' not found, '22' duplicate, '35' missing file).
- `Db.connection() -> java.sql.Connection` for EXEC SQL (translate to JDBC PreparedStatements, keep SQLCODE semantics: 0, 100 = not found, <0 error).
- `CicsContext` (for EXEC CICS): {cics_api}

COBOL runtime helpers available in package `com.cobolparity.runtime` (use them, they encode exact COBOL behaviour):
{runtime_api}

## Rules
- Imports: only java.*, com.cobolparity.runtime.*, com.cobolparity.platform.*.
- Represent WORKING-STORAGE records that are moved/passed/written as whole records with `CobRecord`
  (fixed bytes, offsets from the PIC clauses) or as plain Java fields with explicit fixed-width
  formatting when writing records. Elementary numeric items: BigDecimal/long with COBOL truncation.
- 88-levels become boolean methods; PERFORM paragraphs become private methods named after them
  (e.g. `p1000ProcessRecord()`); PERFORM UNTIL / VARYING become loops; GO TO within a section may
  become a loop/state machine.
- Keep a comment `// COBOL: <PARAGRAPH-NAME>` above each method.
- The file must compile with `javac --release 21` against the platform and runtime only.
- Answer with ONE fenced ```java code block containing the complete file, and nothing else.

## Source: {path}

```cobol
{source}
```

## Copybooks it uses

{copybooks}
