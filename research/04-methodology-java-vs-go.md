# 04 - Methodology and Java vs Go (COBOL/FORTRAN modernization)

Research date: 2026-12-11. Lane: engineering methodology and hard technical details.

Evidence legend:
- **[V]** = verified this session via search or fetch (URL given).
- **[K]** = well-known language/platform semantics written from engineering knowledge, not fetched this session. Treat as UNVERIFIED until checked against the cited spec or a real compiler (GnuCOBOL is the cheapest oracle).
- **UNVERIFIED** = specific claim I could not confirm.

Note: web search in this session returned mostly vendor docs and press. Several asks (JOBOL, CBA total cost, DFSORT/GDG detail) had no hit and are marked accordingly.

---

## 0. TL;DR for the team

1. **Strategy**: automated refactor/transpile into a **runtime-library-backed** Java codebase, rolled out with a **strangler/dual-run** cutover. Do not do line-by-line "JOBOL", and do not do a big-bang rewrite.
2. **Biggest correctness risks**: decimal arithmetic (truncation, ROUNDED, SIZE ERROR, intermediate precision), packed/binary/zoned storage, EBCDIC collation, `GO TO`/`PERFORM THRU`/`ALTER`, `REDEFINES`, and file status codes. Build a **COBOL-semantics runtime library** once; generated code calls it.
3. **Target**: **Java is the primary target**. Go is a viable secondary backend only if the IR is clean. For FORTRAN, Go is more defensible than for COBOL, but Java is still simpler to ship.
4. **Pipeline**: parse (deterministic) -> semantic model/IR (deterministic) -> codegen (templates, LLM only for naming/idiom/rule summaries) -> **differential testing against a real COBOL compiler (GnuCOBOL) on generated inputs**. LLM output is never trusted without the test oracle.
5. **Traceability**: every generated method/field carries source file + line range + paragraph name; emit a trace JSON from the IR.

---

## 1. Strategies

| Strategy | What | When recommended | Main risk |
|---|---|---|---|
| Rehost (lift-and-shift / emulate) | Run COBOL unchanged on x86/cloud (e.g. Micro Focus, emulators) | Fast exit from mainframe hardware/MIPS cost; low change budget | Keeps COBOL skills gap and the monolith; vendor lock-in |
| Replatform | COBOL stays, DB/files/middleware swapped (e.g. DB2 -> Postgres, JCL -> scheduler) | Partial benefit, medium risk | Still COBOL |
| Refactor / automated transpile | Machine-convert COBOL -> Java/C#/Go | Large estates, want to leave COBOL, equivalence must be provable | "JOBOL" output (see below), runtime-library dependency, test cost |
| Rewrite (re-architect) | Re-implement from extracted business rules | When code is poorly understood and domain is changing anyway | Highest cost; hidden rules lost; TSB-style failures |
| Strangler fig (incremental) | Route one capability at a time to new component, old keeps serving | Long-lived systems with seams; combine with any of the above | Needs seams, transitional code, org change |

Evidence:
- Fowler's Strangler Fig page: incremental replacement, find seams, transitional architecture; risks include few natural seams, unclear/undocumented behavior, temporary overhead, and the need for organizational change, otherwise the new system decays to the same state. [V] https://martinfowler.com/bliki/StranglerFigApplication.html
- A bank case reported offloading **reads first via change data capture**, then tackling write logic, because rules live on the write path. Business rules often live in programs rather than DB constraints (referential integrity enforced in code). [V, secondary blog] https://dev.to/shlomofr/modernization-strategies-for-critical-transactional-systems-47e
- IBM states COBOL modernization is more than translating syntax; lists encapsulation, DevOps, migration and refactoring as routes. [V] https://www.ibm.com/think/topics/cobol-modernization
- AWS frames it as transform / coexist / eliminate (a strangler-style three phase). [V] https://aws.amazon.com/blogs/migration-and-modernization/reimagine-your-mainframe-applications-with-agentic-ai-and-aws-transform

### Line-by-line transpilation ("JOBOL") vs idiomatic re-architecture

- "JOBOL" = Java that is structurally COBOL (one giant class, paragraphs as methods mutating global fields, `goto` emulated with state variables). I found no authoritative source for the term in this session; **definition is UNVERIFIED as an established term**, but the phenomenon is documented: AWS Blu Age keeps each Java class named for its COBOL program and paragraphs become methods with GO TO behavior preserved, i.e. a structural port by design. [V] https://aws.amazon.com/blogs/migration-and-modernization/aws-blu-age-code-maintainability
- A COBOL-to-Java translation patent states COBOL flow (PERFORM/paragraphs) is unlike functions/subroutines and faithful Java equivalents "approach assembly level programming". [V] https://patents.google.com/patent/US8601453
- Trade-off: structural port = high fidelity, easy traceability, low maintainability. Idiomatic = better maintainability, harder to prove equivalent. **Practical industry answer: two-stage**. Stage 1 faithful port that passes equivalence; stage 2 incremental idiomatic refactoring under the same regression suite (refactor only with tests green).
- AWS Blu Age states refactoring does not remove the need for testing/QA of the resulting Java. [V] https://docs.aws.amazon.com/m2/latest/userguide/ba-faq.html

### Hybrid deterministic + LLM

- IBM watsonx Code Assistant for Z (AAAI 2024 paper): static analysis infers Java classes/hierarchies/method signatures from COBOL data division and CFG ("Class Designer", "Method Designer"); that metadata guides the LLM for procedural logic. Evaluated on 20 GenAPP programs + 10 proprietary apps with LLM-as-judge: median structural quality >80%, functional >75%, lower variance than standalone LLMs. Note: judged by LLM, not proved. [V] https://research.ibm.com/publications/enterprise-scale-cobol-to-java-translation-llms-augmented-with-program-analysis
- IBM equivalence testing for the same product: symbolic execution generates unit tests for COBOL, mocks external calls, emits JUnit tests to validate semantic equivalence of translated Java; paper notes code equivalence is undecidable and tools like KLEE/CBMC can't bridge the semantic gap. [V] https://arxiv.org/pdf/2507.23356 and https://researcher.watson.ibm.com/publications/automated-testing-of-cobol-to-java-transformation
- AWS Assembler->Java pipeline keeps an intermediate COBOL stage so SMEs can validate business rules before final transform. [V] https://aws.amazon.com/blogs/machine-learning/modernizing-mainframe-assembler-to-java-using-amazon-bedrock-and-aws-transform
- AWS Transform (May 2025) layers AI-assisted refactoring on top of the deterministic Blu Age approach. [V] https://aws.amazon.com/blogs/migration-and-modernization/accelerate-mainframe-modernization-with-aws-transform-a-comprehensive-refactor-approach

**Recommendation for a hackathon pipeline**: deterministic for anything arithmetic/storage/control-flow (LLMs get decimals and PERFORM THRU wrong silently); LLM for (a) business-rule summaries in plain English, (b) variable/method renaming, (c) draft test narratives, (d) mapping unfamiliar dialect constructs when the parser flags them. Every LLM-produced artifact is gated by the equivalence harness.

---

## 2. Semantic traps COBOL -> Java/Go

### 2.1 Fixed-point decimal

Storage forms (IBM Enterprise COBOL naming):
- `DISPLAY` zoned: 1 byte per digit, sign in the zone nibble of last byte (EBCDIC `C`/`D`/`F`, or ASCII-compiler variants).
- `COMP-3` packed: 2 digits per byte, last nibble is sign (`C`/`F` positive, `D` negative). `PIC S9(5) COMP-3` = 3 bytes. `PIC S9(5)V99` has an *implied* decimal point; V takes no storage. [K]
- `COMP`/`COMP-4`/`BINARY`: big-endian binary of 2/4/8 bytes depending on digits (1-4, 5-9, 10-18). Truncation depends on compiler option `TRUNC`. With `TRUNC(BIN)`, truncation is at the binary field size, not the PIC digit count; with `TRUNC(STD)` values are truncated to PIC digits; IBM notes `PIC 9(4)` may hold up to 65535 under BIN. `COMP-5` ignores TRUNC. [V] https://www.ibm.com/docs/SS6SG3_6.3.0/perf/TRUNC.html and https://www.ibm.com/support/knowledgecenter/SS6SG3_6.2.0/perf/binary.html
- **Consequence**: the generated code must know the *compiler options* the original shop used (TRUNC, ARITH, NUMPROC, CHAR/NATIVE). Capture them as migration config; they change results.

IBM's mapping docs: COMP-3/DISPLAY map to `BigDecimal` for large digit counts or with scale (S9(19)-S9(31) with V -> BigDecimal), and Micro Focus's Java mapping raises a runtime error when a BigDecimal exceeds the integer digits of the item. [V] https://www.ibm.com/docs/SSQP76_9.5.0/com.ibm.odm.dserver.rules.designer.author/cobol_topics/con_xomguidelines_cobol2java.html and https://microfocus.com/documentation/visual-cobol/vc90/DevHub/GUID-4F699B8D-9A5D-4EC3-A604-043822763571.html
IBM APAR PI73305: storing a BigDecimal with more fraction digits than PIC allows throws unless setScale with rounding is used; APAR PH55397: zoned<->BigDecimal sign bug; Enterprise COBOL 6.3 ROUNDED COMPUTE abend on bad sign data (PH31472). [V, via search summary] https://www.ibm.com/support/pages/apar/PI73305 , https://www.ibm.com/support/pages/apar/PH55397

#### Trap A: MOVE truncates; it does not round, and truncates both ends

```cobol
01 SRC  PIC 9(5)V999 VALUE 12345.678.
01 DST  PIC 9(3)V99.
    MOVE SRC TO DST.     *> DST = 345.67  (high-order 12 lost, .008 lost)
```
Java (correct):
```java
static BigDecimal toPic(BigDecimal v, int intDigits, int scale, boolean signed) {
    BigDecimal t = v.setScale(scale, RoundingMode.DOWN);            // truncate low order, toward zero
    BigInteger unscaled = t.unscaledValue().abs();
    BigInteger mod = BigInteger.TEN.pow(intDigits + scale);
    BigInteger r = unscaled.mod(mod);                                // drop high-order digits
    boolean neg = signed && t.signum() < 0;                          // unsigned field stores absolute value
    return new BigDecimal(neg ? r.negate() : r, scale);
}
// toPic(new BigDecimal("12345.678"), 3, 2, false) -> 345.67
```
Go with shopspring/decimal:
```go
func ToPic(v decimal.Decimal, intDigits, scale int32, signed bool) decimal.Decimal {
    t := v.Truncate(scale)                                  // toward zero
    mod := decimal.New(1, intDigits)                        // 10^intDigits
    r := t.Abs().Mod(mod)                                   // keeps scale digits
    if signed && t.IsNegative() { r = r.Neg() }
    return r
}
```
(Unsigned field receiving -5 stores 5: sign is dropped. [K])

#### Trap B: ROUNDED, and ON SIZE ERROR

- Default `ROUNDED` mode is NEAREST-AWAY-FROM-ZERO = Java `RoundingMode.HALF_UP` (HALF_UP rounds ties away from zero) and shopspring `Round()` (half away from zero). **Not** banker's rounding. COBOL 2002+ allows other modes (`ROUNDED MODE IS NEAREST-EVEN` etc.). [K]
- Without `ON SIZE ERROR`: result is stored truncated (high-order digits lost; for binary, depends on TRUNC). With `ON SIZE ERROR`: target is **unchanged** and the handler runs. [K; the Bing-style search summary agrees but was not a primary source]
```cobol
01 A PIC 9(3)V99 VALUE 999.99.
01 R PIC 9(3)V99 VALUE 111.11.
    COMPUTE R ROUNDED = A + 0.005
        ON SIZE ERROR DISPLAY 'OVERFLOW'
    END-COMPUTE.          *> 1000.00 doesn't fit: R stays 111.11, prints OVERFLOW
```
```java
BigDecimal tmp = a.add(new BigDecimal("0.005")).setScale(2, RoundingMode.HALF_UP);
if (tmp.precision() - tmp.scale() > 3) { /* size error: leave r unchanged */ System.out.println("OVERFLOW"); }
else r = tmp;
```
```go
tmp := a.Add(decimal.RequireFromString("0.005")).Round(2)
if tmp.Abs().GreaterThanOrEqual(decimal.New(1, 3)) { fmt.Println("OVERFLOW") } else { r = tmp }
```
Also: divide-by-zero counts as a size error. [K]

#### Trap C: intermediate precision and division

COBOL computes intermediates with implementation-defined, generally *more* precision than the operands; IBM docs describe arithmetic evaluation in terms of intermediate result sizes and `ARITH(COMPAT|EXTEND)` (15 vs 31 digits). I could not retrieve the exact text in this session -> **verify against the IBM Enterprise COBOL "Intermediate results and arithmetic precision" section**. [UNVERIFIED details]
- Java: `a.divide(b)` **throws ArithmeticException on non-terminating** expansion; you must pass a `MathContext`/scale chosen to match the COBOL compiler's intermediate (e.g. `new MathContext(31)`; IBM's EXTEND is 31 digits [K]).
- Go shopspring: `Div()` uses package-global `decimal.DivisionPrecision` = 16 fractional digits by default [K; see README https://github.com/Shopspring/decimal]. That silently differs from COBOL. Use `DivRound(d2, precision)` explicitly, or apd with a context.
```cobol
COMPUTE X = (A / 3) * 3.     *> A=1: COBOL w/ extended intermediates gives 1.00000... or 0.99999.. depending on compiler; match the oracle, don't guess
```
Rule: derive intermediate scale from the oracle (GnuCOBOL/IBM) via test cases, encode it in the runtime library as a policy, never ad-hoc per statement.

#### Trap D: floating point
COBOL `COMP-1/COMP-2` are hex float on z/OS (IBM HFP) unless `FLOAT(IEEE)`; conversion differs from IEEE-754. [K, UNVERIFIED for specific compiler]. Never map money to `double`/`float64`.

#### Go decimal libraries (exactness)

| Lib | Notes |
|---|---|
| shopspring/decimal | Immutable, arbitrary precision, add/sub/mul exact, **division only to a specified precision** (default 16). Allocates per op (slow). Most widely used. https://github.com/Shopspring/decimal [V] |
| cockroachdb/apd | General Decimal Arithmetic (GDA / IBM decNumber-style) spec implementation; precision set by a Context per operation; panic-free (returns Condition flags/errors); mutable, faster than shopspring. Condition flags (Inexact, Rounded, Overflow) map naturally to ON SIZE ERROR detection. https://pkg.go.dev/github.com/cockroachdb/apd/v3 , https://www.cockroachlabs.com/blog/apd-arbitrary-precision-decimal-package/ [V] |
| ericlagergren/decimal | GDA-compatible, fast; rounds after every op in GDA mode. Details from a benchmark write-up; **rounding-mode coverage UNVERIFIED**. |
| Integers (scaled int64 / big.Int) | Best for hot loops when every field has known S9(n)Vm with n <= 18; exact and fast, but you must handle scale alignment yourself. [K] |

**Go recommendation**: apd (or scaled big.Int in the runtime lib) over shopspring when emulating COBOL, because apd's context + flags give explicit rounding mode and exception signals. Java `BigDecimal` has `MathContext`, `RoundingMode` (HALF_UP, DOWN, HALF_EVEN, ...) and exact `scale/precision` in the standard library with no dependency. No decimal in Go stdlib (only `math/big` Int/Rat/Float): https://golang.org/issue/12127 (open proposal) [V via search].

### 2.2 EBCDIC vs ASCII and collating sequence

- EBCDIC order: **lowercase < uppercase < digits** (and letters are non-contiguous: gaps between I/J and R/S). ASCII: **digits < uppercase < lowercase**. So `'ZZ' < '99'` is true in EBCDIC and false in ASCII; `ORDER BY`, `SORT`, range `>`, `IF A > B`, index/KSDS key order and merge logic all change. IBM DB2 docs show different row order and range-predicate results. [V] https://www.ibm.com/support/knowledgecenter/SSEPEK_10.0.0/char/src/tpc/db2z_diffuniebcdicsortseq.html
- Fix options: define an EBCDIC collating sequence (Oracle EBCDIC emulation, user-defined collation) or convert data to ASCII and run COBOL with an EBCDIC collating sequence; AWS notes non-COBOL apps can't use the EBCDIC sequence. [V] https://docs.aws.amazon.com/prescriptive-guidance/latest/mainframe-rehost-ebcdic-ascii/introduction.html , https://docs.oracle.com/en/database/oracle/oracle-database/26/nlspg/EBCDIC-emulation-for-mainframe-migration.html , Broadcom note on Easytrieve alternate sequence https://knowledge.broadcom.com/external/article/203027/zos-to-linux-migration-ebcdic-ascii-co.html
- Also: packed/binary fields **must not** be code-page converted (corrupts them) while DISPLAY fields must; copybook-driven field-wise conversion required. Sign nibble in zoned decimal differs. [K]; TmaxSoft doc covers EBCDIC->ASCII conversion issues: https://docs.tmaxsoft.com/en/openframe_common/7.1_MVS/migration-guide/appendix-ebcdic-to-ascii-conversion-Issues-mvs.html [V as existing page]

Go example: compare strings in EBCDIC order.
```go
// cp037 table: ascii-byte -> ebcdic-byte (use golang.org/x/text/encoding/charmap.CodePage037)
func CmpEBCDIC(a, b string) int {
    ea, _ := charmap.CodePage037.NewEncoder().Bytes([]byte(a))
    eb, _ := charmap.CodePage037.NewEncoder().Bytes([]byte(b))
    return bytes.Compare(ea, eb)   // COBOL pads shorter operand with spaces (0x40 in EBCDIC)
}
```
Java: `Charset.forName("Cp037")` (or `IBM1047`), `Arrays.compareUnsigned(bytesA, bytesB)` (bytes are signed in Java!). Also pad shorter with space before compare. [K]

### 2.3 Control flow

- `PERFORM para`, `PERFORM a THRU b`, `PERFORM n TIMES`, `PERFORM UNTIL`, `GO TO para`, `GO TO ... DEPENDING ON`, `ALTER para TO PROCEED TO other`, fall-through between paragraphs, `EXIT PARAGRAPH`.
- Patents note overlapping PERFORM ranges and unreachable code from flow transitions. [V] https://patents.google.com/patent/US9645803
- Standard technique: model each program as a **paragraph state machine**; `PERFORM` = call with a return stack / return-point; `GO TO` = set next paragraph; `ALTER` = mutable jump-table slot.
```java
// Generated skeleton (idiom-free but exact)
int pc = P_MAIN;
perform: while (pc != END) {
  switch (pc) {
    case P_MAIN:   /* stmts */ pc = P_INIT; break;       // fall-through = pc = next paragraph
    case P_INIT:   /* stmts */ pc = alterTarget[P_INIT_GO]; continue;  // ALTER'd GO TO
    case P_LOOP:   /* ... */ if (cond) { pc = P_LOOP; continue; } pc = P_END; break;
  }
}
```
`PERFORM A THRU C` executes paragraphs A..C in source order, and a `GO TO` inside that leaves the range is legal and changes the return behavior: exit detection must be **range-based**, not "call A, call B, call C". Detect structured subset (no ALTER, no out-of-range GO TO) and emit plain method calls; fall back to the state machine for unstructured paragraphs. [K]

Go: same switch/`for` with labels; no `goto` into blocks, so state machine is cleaner. Go `goto` cannot jump over variable declarations.

### 2.4 REDEFINES, OCCURS DEPENDING ON, level 88

- `REDEFINES`: several views over the same bytes. Don't model as separate fields. Model the record as a `byte[]`/`[]byte` buffer plus **view accessors** that encode/decode on read/write.
```cobol
01 REC.
   05 AMT-X     PIC X(5).
   05 AMT-N REDEFINES AMT-X PIC 9(5).
```
```go
type Rec struct{ b [5]byte }
func (r *Rec) AmtX() string       { return string(r.b[:]) }
func (r *Rec) SetAmtN(v int)      { copy(r.b[:], fmt.Sprintf("%05d", v)) }   // zoned DISPLAY, ASCII digits
```
- `OCCURS n DEPENDING ON cnt`: storage is *max-size reserved*, logical length = cnt; in file records the record length varies (RDW). Subscripts are 1-based and bounds-unchecked unless SSRANGE. Out-of-range reads in COBOL return neighbouring bytes silently; decide fail vs emulate. [K]
- Level 88: condition-name = predicate over parent value(s) (including `VALUE 'A' THRU 'F'`, multiple values); `SET cond TO TRUE` assigns the first listed value. Generate predicate method + setter. [K]

### 2.5 MOVE semantics, strings, editing
- Alphanumeric to alphanumeric: left-justified, **space-padded on right**, **truncated on right**. Numeric to alphanumeric: digits, sign dropped. Alphanumeric to numeric: undefined/implementation behaviour for non-digit data. [K]
- Numeric-edited: `MOVE 1234.5 TO OUT` with `PIC ZZ,ZZ9.99` gives `" 1,234.50"`; `PIC $$$9.99CR`, `*` fill, `B`, `0`, `/` insertion. Implement one `Edited` formatter in runtime; don't hand-roll per field. `Java String.format("%,.2f")` does NOT replicate Z/zero-suppression/CR.
- `INSPECT TALLYING/REPLACING`, `STRING ... DELIMITED BY ... INTO ... WITH POINTER`, `UNSTRING ... TALLYING`: implement in runtime with exact pointer/overflow semantics (STRING stops on overflow, sets ON OVERFLOW; target not space-filled beyond written part). [K]
- Strings are fixed-length byte arrays; Java `String`/Go `string` are Unicode. For DBCS/Unicode `PIC N` use explicit encodings.

### 2.6 Dates
- 2-digit years with windowing (`YEARWINDOW`, `DATEPROC`), `ACCEPT x FROM DATE/DAY/TIME`, `FUNCTION CURRENT-DATE` (21-char string), `INTEGER-OF-DATE`, `DATE-OF-INTEGER` (day 1 = 1601-01-01 [K]), Julian `YYDDD`. Clock injection required for tests (see section 4). Go layout `20060102` vs Java `yyyyMMdd`. Use a `Clock` in the runtime so tests are deterministic.

### 2.7 File status codes
Two-char `FILE STATUS`: `00` ok, `02` dup alt key ok, `04` record length mismatch, `10` end of file, `21` key sequence error, `22` duplicate key, `23` record not found, `30` permanent error, `35` file not found on OPEN, `37` open mode not allowed, `39` attribute conflict, `41` already open, `42` not open, `43` no prior read before REWRITE/DELETE, `46` read after EOF, `47/48/49` wrong mode. [K; check against IBM list]. Rule: every file op in the runtime returns the **same status** as the oracle; do not map to exceptions only. Programs branch on these codes (and USE AFTER ERROR / AT END / INVALID KEY clauses).

### 2.8 FORTRAN-specific traps (for the FORTRAN side) [K]
- Column-major arrays (Java/Go row-major); 1-based (or arbitrary lower bound `A(-5:5)`); `COMMON` blocks and `EQUIVALENCE` (aliasing like REDEFINES); implicit typing (I-N integer); `DO` loop trip count computed once before first iteration; formatted I/O (`FORMAT`, `T`, `X`, `P` scale factors, carriage control column 1); `REAL*4` single precision (use `float`/`float32`, never promote silently); `**` operator, integer division truncation toward zero (same in Java/Go), `MOD` has sign of dividend (same as Java `%`, Go `%`), `MODULO` has sign of divisor (differs); `DOUBLE PRECISION`, `COMPLEX` types (Java has none; Go has `complex128`); arithmetic IF, computed GOTO, assigned GOTO, `ENTRY`, alternate `RETURN`; pass-by-reference arguments (callee mutates caller variables); `SAVE`/static locals; `DATA` initialization.
- **Go FMA hazard**: Go spec lets implementations fuse `x*y + z` into FMA, which changes low-order bits on some architectures (arm64, ppc64, s390x); explicit `float64(x*y) + z` forces rounding. Java 17+ is always strict IEEE (strictfp default; JEP 306). Matters for bit-exact numeric comparison. [K; https://go.dev/ref/spec#Floating_point_operators , https://openjdk.org/jeps/306 not fetched]

---

## 3. Data and dependency modernization

| Legacy | Target | Notes |
|---|---|---|
| Sequential (QSAM) fixed/variable | File reader with copybook-driven decoder (RDW for V/VB); or load to DB | Keep binary-exact layouts for parallel run; convert only at the edge |
| VSAM KSDS | RDBMS table with PK = key (collation!), or embedded KV (RocksDB/BoltDB/LMDB) | Browse by key, `START >=`, alternate indexes -> secondary indexes. Key ordering **EBCDIC** (see 2.2). Generic key / partial key search -> `LIKE prefix%` with matching collation |
| VSAM ESDS | Append-only table with serial/identity + RBA as surrogate | RBA used as pointer in other records must be translated |
| VSAM RRDS | Table with integer PK (relative record number) | |
| DB2 EXEC SQL | JDBC/JPA or Go `database/sql` + Postgres | Host variables -> bind params; `SQLCODE` / `SQLSTATE` checks -> map (0, +100 not found, -803 dup key, -811 multi-row, -904...) and preserve cursor semantics (`WITH HOLD`, `FOR UPDATE`); null indicators; `DECIMAL(p,s)` -> `NUMERIC(p,s)`; date/time formats; isolation (UR/CS/RS/RR) mapping. Same collation caveat for `ORDER BY` |
| IMS DB (hierarchical) | Relational with parent/child FK + sequence field, or document store | `GU/GN/GNP/ISRT/REPL/DLET` calls, positional (currency) state; hardest data modernization, use a DL/I-emulation layer then evolve |
| Copybook -> schema | Parse PIC: `X(n)`->`CHAR/VARCHAR(n)`, `S9(7)V99 COMP-3`->`NUMERIC(9,2)`, `COMP` S9(4)->`SMALLINT`, `OCCURS`->child table or array/JSONB, `REDEFINES`->separate nullable columns per variant + discriminator or raw `BYTEA`, level 88->CHECK/enum | Example for Oracle mapping `PIC S9(7)V99 COMP-3 -> NUMBER(9,2)` [V, vendor page] https://forums.oracle.com/ords/apexds/post/easy-cobol-db-migrator-vsam-db2-cics-ims-to-oracle-postgres-4461 |
| JCL | Spring Batch jobs + scheduler (Control-M/Airflow/Argo/Quartz) or generated Groovy | Blu Age converts JCL->Groovy [V] https://docs.aws.amazon.com/m2/latest/userguide/ba-faq.html . Map: `EXEC PGM` -> step, `DD` -> resource binding (file/dataset/DB), `COND`/`IF-THEN` -> flow decisions, `PROC` -> reusable job template, symbolic params -> job parameters, RC (return codes) -> step exit status |
| DFSORT / SYNCSORT | SQL `ORDER BY`/`GROUP BY` on staged table, or Java/Go external sort with EBCDIC comparator | Control cards: `SORT FIELDS=(1,10,CH,A)`, `INCLUDE/OMIT COND`, `OUTREC`, `SUM FIELDS`, `JOINKEYS`, `ICETOOL`. `CH` sorts in EBCDIC; `ZD/PD/BI` field types sort numerically. Implement as a library with typed key comparator. DFSORT detail not fetched [K, UNVERIFIED] |
| GDG (generation data group) | Versioned dataset naming (`name.G0001V00`) -> folder/object-store + manifest, relative refs (0, -1, +1) resolved by job runner | Keep generation catalog table; `+1` in same job step semantic = new generation created at job end |
| CICS online | REST/gRPC service per transaction, BMS maps -> JSON DTOs + web UI, COMMAREA/channels -> request/response, `EXEC CICS READ/WRITE FILE` -> repository, `LINK/XCTL` -> call, TS/TD queues -> queue/cache, pseudo-conversational state -> session/token | Syncpoint/rollback -> DB transaction boundaries; unit of work semantic must match |

Data migration and reconciliation methods:
1. Extract with copybook-aware decoder (unpack COMP-3, honor sign, EBCDIC for DISPLAY only). Quarantine records that fail decode (invalid sign/nibble, non-numeric in numeric field = "dirty data" that COBOL tolerated).
2. Load to target; then reconcile at 3 levels: (a) row counts per table/file, (b) per-column aggregates (SUM, MIN, MAX, COUNT NOT NULL) on numeric fields, (c) row-level hash on a **canonical decoded form** (decode both sides to the same canonical string before hashing; hashing raw packed bytes against NUMERIC text does not work). A search found no standard COMP-3 checksum recipe, this is design work. [V that no recipe found]
3. Disable target triggers during compare. [V, AWS blog] https://aws.amazon.com/blogs/database/validate-database-objects-after-migrating-from-ibm-db2-z-os-to-amazon-rds-for-postgresql-or-amazon-aurora-postgresql
4. For Db2 z/OS -> Postgres: AWS DMS/SCT exist: https://docs.aws.amazon.com/dms/latest/userguide/schema-conversion-db2-zos-postgresql.html ; PGConf talk on DB2 z/OS->Postgres: https://wiki.postgresql.org/images/5/54/Dumping_the_mainframe_mbanck.pdf [V]
5. Use CDC for continuous sync during parallel run (Debezium etc.).

---

## 4. Equivalence testing in industry

### 4.1 Dual run / parallel run
- Google Cloud Dual Run: replicate batch and transactions to run on mainframe and GCP simultaneously, compare outputs; stage 1 mainframe primary, stage 2 cloud primary, mainframe secondary until equivalence is reported; data periodically synchronized; dashboards/reports; built on Banco Santander's technology (vendor claim). The article gives **no** detail on comparison logic or traffic capture. [V] https://cloud.google.com/blog/products/infrastructure-modernization/dual-run-by-google-cloud-helps-mitigate-mainframe-migration-risks ; docs https://docs.cloud.google.com/mainframe-dual-run/docs/dual-run-overview ; whitepaper (mentions "Single Output Hub" to avoid duplicate responses) https://services.google.com/fh/files/misc/google-cloud-dual-run-white-paper-mainframe-mod.pdf
- Pattern to copy: **shadow execution + single output** (only primary's outputs go outward), comparator on outputs and on resulting data state, **diff taxonomy** (expected/allowed: timestamps, generated IDs, sort-stable ties, float noise; unexpected: business values).

### 4.2 Record/replay and golden master
- Batch: capture input files + DB snapshot + date/time + parameters + environment (symbols, GDG generations) from production-like runs; run legacy to produce **golden outputs** (output files, DB deltas, reports, return codes, file status/SYSOUT); run migrated; diff.
- Online: capture CICS transaction inputs (COMMAREA/screen) and outputs (traffic tap/log), replay against REST wrappers; handle nondeterminism by injecting clock, random, user/terminal IDs, sequence numbers.
- **Characterization tests** (Feathers): tests that pin existing behavior, whether or not correct. This is the correct framing: the goal is *equivalence*, not correctness.
- Normalization rules for comparison: ignore whitespace-padding differences only where padding is not semantically significant; compare numeric fields **numerically after decode**; compare reports line by line with masks for run date/time; compare file bytes exactly where downstream consumes them.

### 4.3 Test oracle for a hackathon: GnuCOBOL
No mainframe? Use **GnuCOBOL** as the executable oracle for semantic tests (mind that IBM and GnuCOBOL differ in some corners: TRUNC defaults, intermediate precision, collating, binary byte order via `-fbinary-byteorder`). Generate input vectors, run both, diff. [K; UNVERIFIED corner-case parity]. Present oracle-vs-IBM differences as an explicit risk.

### 4.4 Test data generation and masking
- Generate from copybooks: valid ranges per PIC, boundary values (max, max+1, 0, negative, rounding ties like x.5/x.005, all-spaces numeric, low-values), 88-level values, OCCURS 0/1/max.
- Combine with **coverage-guided** inputs: instrument COBOL (GnuCOBOL `--coverage` / `-fprof` via gcov [K]) to measure paragraph/branch coverage on the legacy side; IBM Debug/Code Coverage on z/OS. Symbolic-execution-generated unit tests for COBOL are used in IBM's WCA4Z validation. [V] https://arxiv.org/pdf/2507.23356
- Masking: format-preserving substitution preserving field types/lengths/check digits, referential consistency of keys across files, keep edge-case values; never random-mask numeric packed fields into invalid nibbles.
- Property-based/differential fuzzing: random inputs on both implementations; shrink failing cases; target arithmetic statements first.

### 4.5 Limits
Equivalence is undecidable in general; IBM's own paper says symbolic tools are limited and combine analytic checks with LLM-as-judge. [V] https://arxiv.org/pdf/2507.23356 So report **coverage-qualified evidence**, not "proved equivalent".

---

## 5. Java vs Go as target

| Criterion | Java | Go |
|---|---|---|
| Decimal | `BigDecimal` + `MathContext` + `RoundingMode` in stdlib | No stdlib decimal; third-party (apd / shopspring) or scaled ints; open proposal golang.org/issue/12127 |
| Batch framework | Spring Batch (chunking, restart, skip/retry, job repository) | No de-facto equivalent; build or use Temporal/Argo/Airflow |
| DB/ORM | JDBC, JPA/Hibernate, jOOQ, mature DB2/Postgres drivers; JTA | `database/sql`, sqlc, pgx; no JTA-equivalent |
| Online | Spring Boot REST, Jakarta EE, CICS-like transaction semantics (JTA) | net/http, gRPC; light and fast |
| Perf/footprint | JIT, higher memory/startup (GraalVM native image mitigates) | Fast startup, small binaries, GC; good for containers |
| Talent / enterprise | Largest enterprise pool; IBM, AWS Blu Age, Micro Focus, Google (Gemini mainframe tooling) all emit Java (Blu Age: COBOL/PL/I->Java, JCL->Groovy) [V https://docs.aws.amazon.com/m2/latest/userguide/ba-faq.html ] | Strong in cloud-native infra; fewer COBOL-shop developers |
| Language fit | Verbose, class-oriented; exceptions | Simple, no operator overloading (decimal arithmetic becomes `a.Add(b)` chains, as with BigDecimal), `goto` limited |
| Evidence of choice | IBM WCA4Z outputs Java [V]; AWS Blu Age Java [V]; Go: no major COBOL transpiler vendor found in this session (UNVERIFIED that none exists) | |

Performance data found is thin: one 2018 DZone load test had Java REST serving ~2x the users of Go on the same hardware with PostgreSQL; **dated and single small test, do not rely**. [V] https://dzone.com/articles/java-vs-go-multiple-users-load-test-1 Industry sources did not give batch-throughput comparisons.

### Recommendation
1. **COBOL -> Java (primary).** Reasons: BigDecimal in stdlib, Spring Batch maps to JCL/step/restart, JPA/JDBC for DB2/VSAM-to-SQL, the enterprise talent pool, and every major vendor target is Java (traceable "industry standard" story for judges). Unisys PS fits enterprise clients that already run JVMs.
2. **Go as a second backend only as a stretch** and only through the shared IR. Strong story for cloud-native/small-container/FORTRAN numeric kernels, but costs: you must build decimal semantics (apd/scaled ints), no Spring Batch analog, more runtime lib work.
3. **FORTRAN**: numeric kernels with `REAL*8`, arrays, and no decimal-money concerns map reasonably to either; Go has native `complex128`, slices and speed; Java has no complex. Because pipeline effort, not language, is the bottleneck, pick **Java for both** in the main demo unless the FORTRAN sample is compute-heavy and complex-number-heavy. Watch the Go FMA issue for bit-exact tests.
4. **Both via shared IR: worth it only if IR is the product** (shows architecture quality). Cost: 2x runtime library, 2x golden test matrix. Cheapest credible approach: **Java full path + Go for a thin slice** (e.g., one batch program) to demonstrate IR retargeting. State clearly that Java is the supported target and Go is experimental.

---

## 6. Pipeline architecture patterns

```
 source (COBOL/FORTRAN/JCL/copybooks/SQL)
   |  lexer/parser (ANTLR/tree-sitter/proleap-cobol-parser for COBOL; Flang/fparser for FORTRAN)
   v
 AST (per language, lossless, with source spans)
   |  semantic analysis: symbol table, copybook expansion (COPY ... REPLACING), data layout (offset/len/usage), paragraph CFG, call graph, file/SQL/CICS access inventory
   v
 IR / semantic model  <-- the product (language-neutral, typed)
   - DataItem{name, level, pic, usage, offset, length, redefines, occurs, 88s}
   - Stmt nodes: Move, Compute(expr, rounded, sizeError), Perform, Goto, If/Evaluate, Read/Write/Rewrite/Delete(file, status), Sql, Call, CicsOp
   - Paragraph CFG + structured/unstructured flag
   - Provenance {file, line_start, line_end, paragraph}
   |  deterministic codegen backends (Java / Go) + runtime library calls
   |  LLM side-channel: business-rule extraction, naming, docs (never sole source of logic)
   v
 generated code + runtime lib  --> build (Maven/Gradle | go build) --> Docker --> K8s
   |
 equivalence harness: oracle (GnuCOBOL) vs generated, input generator, comparator, report
   |
 traceability store: IR node ids <-> source spans <-> generated spans <-> tests <-> business rules
```
Notes:
- **Tooling for parsing** [K, unverified in this session]: ProLeap COBOL parser (Java, ANTLR4), GnuCOBOL's own parser, tree-sitter-cobol; Eclipse/IBM tools. Copybook/preprocessor handling (COPY, REPLACE, EXEC SQL/CICS blocks) is the usual first blocker; budget time for it.
- **Runtime support library** (the single biggest lever): `PicField`/`Decimal` with truncate/round/size-error; packed/zoned/binary codecs; `EditedPicture` formatter; `FileHandler` (sequential/indexed/relative) returning status codes; `Collation` (EBCDIC); string verbs (INSPECT/STRING/UNSTRING); date/clock; `Sort` utility; `Call` dispatcher. Blu Age follows exactly this model: generated Java + a Blu Age runtime (Spring Boot based) with toolbox libraries. [V] https://aws.amazon.com/blogs/migration-and-modernization/aws-blu-age-code-maintainability
- **Traceability model**: IDs on IR nodes; codegen emits `// @trace SRC=PAYROLL.cbl:120-147 PARA=CALC-TAX IR=n123` and a `trace.json`; link business rules (LLM-extracted, human-reviewed) -> IR nodes -> tests (which paragraphs covered). Gives requirement-to-code-to-test matrix, useful for regulator and judge story.
- **CI/CD for migrated code**: pipeline stages: parse+IR (fail on unsupported constructs, produce a "coverage of construct" report) -> codegen -> compile -> unit tests -> differential tests vs oracle (golden corpus stored as artifacts) -> static analysis (SonarQube) -> container build -> deploy to ephemeral env -> dual run/shadow. GitHub Actions/GitLab CI; build the oracle (GnuCOBOL) in the CI container image.
- **Docker/K8s**: batch -> K8s `Job`/`CronJob` per JCL job or Argo Workflows DAG for multi-step flows; GDG/datasets -> PVC or S3-compatible storage; online -> Deployment + Service + Ingress; config for compiler-option policy (TRUNC etc.) via ConfigMap; observability (OpenTelemetry) tagged with source program name for traceability.

---

## 7. Failures and successes

| Case | What happened | Lessons | Source |
|---|---|---|---|
| **TSB (UK, 2018)** | Migration to Sabadell's Proteo4UK platform; single largely-"big bang" cutover; ~1.9M customers locked out (figure [K]); costs reported ~GBP 330-366M | Slaughter and May: TSB "did not give sufficient consideration" to whether a largely single-event migration was right; went live with a system "neither stable nor complete"; tested offline, backup data centre untested; supplier (Sabis) not managed as arm's-length; unrealistic timetable. TSB disputes parts. Lessons: phased/strangler cutover, rehearsals in prod-like env, go/no-go gates on measured evidence, supplier oversight | https://www.itpro.com/business-strategy/digital-transformation/354155/tsbs-it-disaster-pinned-on-big-bang-approach-to , https://www.computerweekly.com/news/252474170/TSB-programme-pulled-apart-in-report-on-IT-meltdown [V] |
| **Commonwealth Bank of Australia** | Core Banking Modernisation (SAP) begun 2008 at ~A$580M/4 years, grew to ~A$1.1B+ (my "A$1.5B" figure could not be verified); later (completed Oct 2025) moved SAP R/3 on IBM DB2/mainframe to S/4HANA on AWS in ~18 months with reported 30% infra-cost and 30% performance gains, upstream/downstream interfaces kept consistent | Success story but long and costly; later phase succeeded by **keeping interfaces stable** and changing operating structures around the core. All outcome numbers self-reported (AWS/Accenture/CBA). | https://www.commbank.com.au/articles/newsroom/2026/03/commonwealth-bank-core-banking-cloud-migration-case-study.html , https://www.finextra.com/newsarticle/23432/cba-core-banking-overhaul-enters-final-furlong [V, vendor/self-reported] |
| **US state unemployment systems, 2020** | NJ claims +1600% in a week; governor asked for COBOL programmers | Press analyses: COBOL language/mainframe was **not** the main cause; the web front-end/process, underfunding and neglect were. Back-end processed everything sent to it. Hundreds of volunteers, no evidence deployed (NBC). Lesson for the pitch: do not frame COBOL as the problem; frame **scalability, skills, change velocity, and tested modernization** | https://www.nbcnews.com/business/business-news/decade-neglect-has-caught-u-s-unemployment-offices-n1205056 , https://slate.com/technology/2020/04/new-jersey-unemployment-cobol-coronavirus.html [V] |
| Others | Large bank/gov rewrites (e.g. Queensland Health payroll, Phoenix pay, UK NHS NPfIT) are commonly cited failures | UNVERIFIED this session, not researched |

Cross-cutting lessons: (1) equivalence evidence beats schedules; (2) incremental cutover with rollback; (3) keep interfaces stable; (4) rules in code and dirty data are the hidden risk; (5) vendor claims are self-reported.

---

## 8. Suggested "must-have" test cases for the team (copy into the harness)

1. MOVE truncation both ends (Trap A); unsigned receiving negative.
2. COMPUTE ROUNDED tie cases (0.5, 1.5, 2.5, -2.5, x.xx5), `HALF_UP` vs `HALF_EVEN` difference caught.
3. ON SIZE ERROR leaves target unchanged; absent -> truncates; divide by zero.
4. Division with non-terminating result and chained multiply (Java divide exception; shopspring 16-digit default).
5. COMP-3 round trip with `C`, `D`, `F` signs; invalid nibble handling.
6. COMP/TRUNC(BIN) vs TRUNC(STD) overflow on `PIC 9(4) COMP` with 65535.
7. String compare/sort: `"ZZ"` vs `"99"`, mixed case, trailing-space padding; KSDS browse order.
8. `PERFORM A THRU C` with `GO TO` leaving the range; `ALTER`.
9. REDEFINES numeric/alpha overlay; OCCURS DEPENDING ON at 0/max.
10. File status 00/10/22/23/35 paths with `INVALID KEY`/`AT END`.
11. Edited pictures (ZZ,ZZ9.99; $$$,$$9.99CR; `*` fill).
12. Date windowing and `CURRENT-DATE` with injected clock.
13. FORTRAN: column-major 2D arrays, DO trip count with negative step, `MOD` vs `MODULO`, REAL*4 accumulation, FORMAT output.

---

## 9. Source index (verified fetch or search hits)
- https://martinfowler.com/bliki/StranglerFigApplication.html (fetched)
- https://cloud.google.com/blog/products/infrastructure-modernization/dual-run-by-google-cloud-helps-mitigate-mainframe-migration-risks (fetched)
- https://docs.cloud.google.com/mainframe-dual-run/docs/dual-run-overview ; https://services.google.com/fh/files/misc/google-cloud-dual-run-white-paper-mainframe-mod.pdf (search hits)
- https://research.ibm.com/publications/enterprise-scale-cobol-to-java-translation-llms-augmented-with-program-analysis (fetched)
- https://arxiv.org/pdf/2507.23356 ; https://researcher.watson.ibm.com/publications/automated-testing-of-cobol-to-java-transformation (search hits)
- https://docs.aws.amazon.com/m2/latest/userguide/ba-faq.html ; https://aws.amazon.com/blogs/migration-and-modernization/aws-blu-age-code-maintainability (search hits)
- https://www.ibm.com/docs/SS6SG3_6.3.0/perf/TRUNC.html ; https://www.ibm.com/support/pages/apar/PI73305 ; https://www.ibm.com/support/pages/apar/PH55397 (search hits)
- https://www.ibm.com/support/knowledgecenter/SSEPEK_10.0.0/char/src/tpc/db2z_diffuniebcdicsortseq.html ; https://docs.aws.amazon.com/prescriptive-guidance/latest/mainframe-rehost-ebcdic-ascii/introduction.html (search hits; the AWS pros-cons subpage returned 404)
- https://github.com/Shopspring/decimal ; https://pkg.go.dev/github.com/cockroachdb/apd/v3 ; https://www.cockroachlabs.com/blog/apd-arbitrary-precision-decimal-package/ (search hits)
- https://www.itpro.com/business-strategy/digital-transformation/354155/tsbs-it-disaster-pinned-on-big-bang-approach-to ; https://www.computerweekly.com/news/252474170/TSB-programme-pulled-apart-in-report-on-IT-meltdown
- https://www.commbank.com.au/articles/newsroom/2026/03/commonwealth-bank-core-banking-cloud-migration-case-study.html
- https://www.nbcnews.com/business/business-news/decade-neglect-has-caught-u-s-unemployment-offices-n1205056 ; https://slate.com/technology/2020/04/new-jersey-unemployment-cobol-coronavirus.html

## 10. Open items to verify before demo
- IBM intermediate-result rules and ARITH(EXTEND) digit limits (cite IBM Language Reference).
- GnuCOBOL vs IBM parity on TRUNC, rounding of intermediates, collation.
- Exact file status list vs IBM docs; DFSORT control-card coverage; GDG semantics.
- ericlagergren/decimal rounding modes; any Go-target COBOL transpiler in industry.
- Whether Unisys client estate is MCP/ClearPath COBOL (Unisys dialects: COBOL74/85 on MCP, RDMS/DMSII, WFL instead of JCL, ALGOL/MCP specifics). This was NOT researched; if the PS targets ClearPath, **DMSII and WFL replace DB2/JCL in the tables above** (UNVERIFIED, check the PS brief).
