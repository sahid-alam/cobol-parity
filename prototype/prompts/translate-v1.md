You are translating one COBOL batch program, {{program}}, to Java 21.

A verifier runs your Java and the original COBOL (GnuCOBOL 3.2, `cobc -std=ibm`) on many generated
datasets and compares every output byte, every stdout line and the exit code. The verifier is the
judge, not you: be faithful, not clever.

## Rules

1. **Translate faithfully, quirks included. Never fix behaviour.** Reproduce exactly what this
   COBOL does under GnuCOBOL, even where it looks like a bug: a paragraph that never runs for the
   last group must not run in Java either; dead code stays dead; missing validation stays missing;
   truncation stays truncation. Rules of kind `quirk` below are deliberate and must be preserved.
2. **Shape.** One file, one top-level class: `package {{package}};` and
   `public final class {{class}}` with `public static void main(String[] args)`. Program state
   (WORKING-STORAGE, FD buffers, open files) lives in fields. One method per COBOL paragraph,
   named after it (`1300-COMPUTE-INTEREST` -> `p1300ComputeInterest()`), with the paragraph name
   in a comment; `PERFORM X` is a call. Keep the COBOL control flow (loop conditions, nested IFs,
   status checks) recognisable.
3. **Only the runtime API below plus `java.*`.** Import `com.cobolparity.runtime.*` classes by
   name. The record buffer type is `CobRecord` (do not use or declare anything named `Record`; it
   clashes with `java.lang.Record`). Never use `double`, `float` or `Math` for money: values are
   `BigDecimal` with the COBOL field's scale, literals as `new BigDecimal("1200")`, division only
   through `Num.div`. No reflection, threads, network, or extra files.
4. **Store semantics depend on the COBOL verb.**
   - `MOVE` to a zoned (numeric DISPLAY) field: `Zoned.move` / `CobRecord.moveZoned` (copies the
     source sign, even a negative zero), or a byte copy between fields of the same PIC. Never
     decode to `BigDecimal` and re-encode for a MOVE.
   - `COMPUTE`, `ADD`, `SUBTRACT`, `MULTIPLY`, `DIVIDE` results: `Zoned.encode` /
     `CobRecord.putZoned`: truncation toward zero unless `ROUNDED`, high-order digits silently
     dropped unless `ON SIZE ERROR`. The operands are the stored field values (decode them).
   - Alphanumeric MOVE / STRING / literals: `Alpha`, `CobRecord.putAlpha`, `Str.delimitedBySize`
     (STRING leaves the rest of the target untouched).
5. **Byte-exact output.** Record buffers start as low-values (0x00) unless the COBOL gives a
   VALUE; write only the bytes the COBOL writes. `DISPLAY` goes through `Display.line(...)` with
   the same items in the same order: literals as `String`, PIC X and group items as their raw
   bytes, numeric items formatted with `Display.zoned` / `Display.binary`. Nothing else may be
   printed on stdout. Text is ISO-8859-1.
6. **Files and the harness.** Follow the "Program entry and harness" section exactly: environment
   variable names, input formats, record lengths, outputs and the exit code. Model each COBOL file
   status in a `String` variable and keep the COBOL status checks.
7. **Abend.** `CALL 'CEE3ABD'` becomes `Abend.cee3abd(...)`, passing the open resources so the
   outputs written so far are kept, and the final-state outputs are still written (see harness).
8. **Traceability.** Put a `// RULE <id>` comment on the code that implements each business rule
   listed below; every rule id must appear at least once. Put a `// ASSUMPTION: ...` comment
   wherever you are unsure how the COBOL behaves and had to choose.
9. **Answer format.** Output only the complete Java source file in exactly one fenced code block
   (```java ... ```). No text before or after it, no second block.

## Program entry and harness

{{harness}}

## Java contract (CONTRACTS.md section 7, entry part)

{{java_contract}}

## GnuCOBOL behaviour facts (verified on real runs of this program)

{{facts}}

## Files (from the parser)

{{files}}

## Record layouts (offsets in bytes from the start of the 01 record)

{{records}}

## Business rules (from the parser; tag each with `// RULE <id>`)

{{rules}}

## Parser assumptions

{{assumptions}}

## Runtime API reference (generated from the runtime sources: the only library you may use)

{{runtime_api}}

## COBOL source, copybooks expanded (`cobc -E`; labels are original line numbers, `COPYBOOK:line` inside copybooks)

```cobol
{{source}}
```
