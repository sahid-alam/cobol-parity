## GnuCOBOL 3.2 `-std=ibm` semantics (generic; applies to any program)

These are dialect rules of the reference compiler, verified by differential probes. They say nothing about any particular program.

1. **Zoned decimal (USAGE DISPLAY numeric), ASCII sign convention.** Positive and unsigned values are plain digits. A negative value stores its last digit + 0x40 (`0`→`p` … `9`→`y`).
2. **Storing an arithmetic result (COMPUTE, ADD, SUBTRACT, MULTIPLY, DIVIDE).** Without ROUNDED the result is truncated toward zero at the receiver's scale; with ROUNDED it is rounded half away from zero. Without ON SIZE ERROR, digits beyond the receiver's integer positions are dropped silently. With ON SIZE ERROR the receiver is left unchanged.
3. **Sign of a stored result.** The sign is decided after low-order truncation but before high-order truncation. So a value that truncates to zero at the receiver's scale is stored positive, while a non-zero value whose remaining digits are all zero after high-order truncation keeps its negative sign (a negative zero).
4. **MOVE of a numeric item** aligns on the decimal point, truncates at both ends, and copies the source sign as stored, including a negative zero. Never implement a numeric MOVE as decode-then-encode.
5. **MOVE of an alphanumeric literal made of digits to a numeric item** is a numeric move of that value (right-aligned, zero-filled), not a byte copy.
6. **Initial values.** WORKING-STORAGE items without a VALUE clause start as low-values (0x00 bytes). STRING … DELIMITED BY SIZE writes from the start of the target and leaves the rest of the target unchanged.
7. **Intermediate precision (arithmetic-osvs).** Some intermediate results are truncated to the largest scale among the receivers and non-divisor operands, depending on the expression's shape. A division keeps at least 38 significant digits.
8. **DISPLAY.** Group items and PIC X print raw bytes. Signed zoned prints its digits plus a trailing `+`/`-` with no decimal point. Unsigned zoned prints digits. Binary (COMP) prints a sign and digits padded by storage size (2 bytes → 5 digits, 4 → 10, 8 → 20).
9. **Files.** Line-sequential input lines shorter than the record are padded with spaces. READ … INTO copies the record into the INTO area only on success. Indexed file statuses: missing key on READ = 23, missing key on REWRITE = 21, end of file on sequential READ = 10. Keys compare as unsigned bytes; a READ on an alternate key with duplicates returns the first duplicate written.
10. **Abend.** In this harness, `CALL 'CEE3ABD'` displays `ABEND ` followed by the abend code as DISPLAY formats a binary item, then ends the run with return code 16. Open files are closed implicitly, so everything written before the abend stays in the output files.
11. **Wall-clock values** (e.g. FUNCTION CURRENT-DATE) differ between runs. Output bytes holding them are masked by the verifier but must keep the exact format.
