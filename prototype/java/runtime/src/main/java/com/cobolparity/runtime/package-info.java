/**
 * COBOL behaviour runtime: decimal storage, zoned sign, text moves, record buffers, files, DISPLAY
 * and abend, matching GnuCOBOL 3.2 with {@code cobc -std=ibm}. Every behaviour is checked against
 * golden output from real cobc runs (src/test/resources/probe).
 *
 * <p><b>Numeric stores: MOVE rules versus arithmetic rules.</b> They differ in the sign of a zero.
 *
 * <ul>
 *   <li>{@code MOVE} to a zoned field: {@link com.cobolparity.runtime.Zoned#move}, {@link
 *       com.cobolparity.runtime.Zoned#moveFromAlpha} (PIC X source), {@link
 *       com.cobolparity.runtime.CobRecord#moveZoned}. The source sign is copied, even onto a zero
 *       ({@code MOVE -0.001} to S9(4)V99 is {@code 00000p}). {@code MOVE WS-MONTHLY-INT TO
 *       TRAN-AMT} must use {@code moveZoned} (or a byte copy): decoding to BigDecimal loses a
 *       negative zero.
 *   <li>COMPUTE, ADD, SUBTRACT results: {@link com.cobolparity.runtime.Zoned#encode}, {@link
 *       com.cobolparity.runtime.CobRecord#putZoned}, with {@link com.cobolparity.runtime.Num} for
 *       the arithmetic. The sign is taken after rounding or low-order truncation and before
 *       high-order truncation.
 * </ul>
 *
 * <p>Invalid numeric data (EBCDIC overpunch, spaces, low-values in a zoned field) throws by design:
 * the parity run then shows an rc/output mismatch instead of a silent difference.
 */
package com.cobolparity.runtime;
