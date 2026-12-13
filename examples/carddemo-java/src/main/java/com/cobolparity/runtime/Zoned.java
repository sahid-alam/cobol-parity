package com.cobolparity.runtime;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Arrays;

/**
 * Zoned decimal (USAGE DISPLAY numeric) on a byte buffer, as GnuCOBOL 3.2 stores it on ASCII.
 *
 * <p>One byte per digit, {@code '0'..'9'}, the decimal point implied by the scale. A positive or
 * unsigned value is plain digits. A negative value adds 0x40 to the last digit: {@code '0'..'9'}
 * becomes {@code 'p'..'y'}, so -12.34 in S9(4)V99 is {@code 00123t}. EBCDIC-style overpunch
 * ({@code '{'}, {@code 'A'..'I'} positive; {@code '}'}, {@code 'J'..'R'} negative), as found in
 * mainframe data exports, is accepted when decoding. Any other non-digit byte throws by design.
 *
 * <p><b>Two store semantics; pick by COBOL statement.</b>
 *
 * <ul>
 *   <li><b>MOVE rules</b>: {@link #move} (field or numeric literal source), {@link #moveFromAlpha}
 *       (PIC X source), {@link CobRecord#moveZoned}. Digits are aligned and truncated; the source
 *       sign is copied even when only zeros remain (negative zero). A MOVE of a signed numeric
 *       field must use one of these (or a byte copy), never decode-then-encode.
 *   <li><b>Arithmetic store rules</b>: {@link #encode}, {@link CobRecord#putZoned}, for the result
 *       of COMPUTE, ADD, SUBTRACT, MULTIPLY, DIVIDE. The sign is taken after the low-order
 *       truncation or rounding, so -0.04 stored in S9(3)V9 is positive {@code 0000}; it is taken
 *       before the high-order truncation, so -1000 is negative {@code 000p}.
 * </ul>
 */
public final class Zoned {
  private Zoned() {}

  /**
   * Read a zoned field.
   *
   * @return the value with scale {@code scale}; a negative zero ({@code 000p}) reads as 0
   * @throws IllegalArgumentException on any byte that is not a digit, or not a sign digit in the
   *     last position of a signed field
   */
  public static BigDecimal decode(byte[] buf, int off, int len, int scale, boolean signed) {
    boolean negative = isNegative(buf, off, len, signed);
    BigInteger magnitude = magnitude(buf, off, len);
    return new BigDecimal(negative ? magnitude.negate() : magnitude, scale);
  }

  /**
   * Whether the field's sign is negative ({@code 'p'..'y'} in the last byte), including a negative
   * zero. Validates the field like {@link #decode}.
   */
  public static boolean isNegative(byte[] buf, int off, int len, boolean signed) {
    if (len < 1) {
      throw new IllegalArgumentException("zoned field length must be >= 1");
    }
    for (int i = off; i < off + len - 1; i++) {
      if (!isDigit(buf[i])) {
        throw invalid(buf, off, len);
      }
    }
    byte last = buf[off + len - 1];
    if (isDigit(last)) {
      return false;
    }
    if (signed && last >= 'p' && last <= 'y') {
      return true;
    }
    // EBCDIC-style overpunch as found in mainframe data exports: {,A-I positive; },J-R negative
    if (signed && (last == '{' || (last >= 'A' && last <= 'I'))) {
      return false;
    }
    if (signed && (last == '}' || (last >= 'J' && last <= 'R'))) {
      return true;
    }
    throw invalid(buf, off, len);
  }

  /**
   * Store an arithmetic result (COMPUTE, ADD, SUBTRACT, MOVE of a computed value) without ROUNDED.
   * Same as {@code encode(..., false)}.
   */
  public static void encode(byte[] buf, int off, int len, int scale, boolean signed, BigDecimal v) {
    encode(buf, off, len, scale, signed, v, false);
  }

  /**
   * Store an arithmetic result with COBOL store semantics ({@code cob_decimal_get_field}): truncate
   * toward zero (or round half away from zero when {@code rounded}) to {@code scale} decimals, take
   * the sign, then drop high-order digits. Because the sign is taken before the high-order
   * truncation, a nonzero value whose kept digits are all zero is stored as a negative zero (-1000
   * in S9(3)V9 is {@code 000p}). An unsigned field gets the magnitude. Callers handle ON SIZE ERROR
   * with {@link Num#sizeError} before calling this.
   */
  public static void encode(
      byte[] buf, int off, int len, int scale, boolean signed, BigDecimal v, boolean rounded) {
    BigInteger unscaled =
        v.setScale(scale, rounded ? RoundingMode.HALF_UP : RoundingMode.DOWN).unscaledValue();
    write(buf, off, len, unscaled.abs(), signed && unscaled.signum() < 0);
  }

  /**
   * MOVE from one zoned field to another ({@code cob_move} DISPLAY to DISPLAY): the digits are
   * aligned on the implied decimal point and truncated at both ends with no rounding, and the
   * source sign is copied even when no nonzero digit survives (-0.001 moved to S9(4)V99 is {@code
   * 00000p}). An unsigned target gets no sign. A move between fields of the same PIC is therefore a
   * byte copy.
   */
  public static void move(
      byte[] src,
      int srcOff,
      int srcLen,
      int srcScale,
      boolean srcSigned,
      byte[] dst,
      int dstOff,
      int dstLen,
      int dstScale,
      boolean dstSigned) {
    boolean negative = isNegative(src, srcOff, srcLen, srcSigned);
    BigDecimal value = new BigDecimal(magnitude(src, srcOff, srcLen), srcScale);
    write(
        dst,
        dstOff,
        dstLen,
        value.setScale(dstScale, RoundingMode.DOWN).unscaledValue(),
        dstSigned && negative);
  }

  /**
   * MOVE of a numeric literal (or any decimal value treated as a MOVE source) to a zoned field:
   * like {@link #move}, so a negative literal keeps its sign even when truncation leaves only zeros
   * ({@code MOVE -0.001} to S9(4)V99 is {@code 00000p}). A digit-only alphanumeric literal ({@code
   * MOVE '05' TO PIC 9(4)}) behaves the same: {@code move(..., new BigDecimal("05"))} gives {@code
   * 0005}. For {@code MOVE -0} or {@code VALUE -0}, which BigDecimal cannot express, use {@link
   * #move(byte[], int, int, int, boolean, String)}.
   */
  public static void move(byte[] dst, int off, int len, int scale, boolean signed, BigDecimal v) {
    BigInteger digits = v.abs().setScale(scale, RoundingMode.DOWN).unscaledValue();
    write(dst, off, len, digits, signed && v.signum() < 0);
  }

  /**
   * MOVE of a numeric literal given as its COBOL text, e.g. {@code "-0"} or {@code "-12.34"}: as
   * {@link #move(byte[], int, int, int, boolean, BigDecimal)}, but the sign comes from the text, so
   * {@code MOVE -0} and {@code VALUE -0} give a negative zero ({@code 00000p} in S9(4)V99), as
   * GnuCOBOL does.
   */
  public static void move(
      byte[] dst, int off, int len, int scale, boolean signed, String numericLiteral) {
    BigDecimal v = new BigDecimal(numericLiteral);
    BigInteger digits = v.abs().setScale(scale, RoundingMode.DOWN).unscaledValue();
    write(dst, off, len, digits, signed && numericLiteral.startsWith("-"));
  }

  /**
   * MOVE of an alphanumeric (PIC X) <em>field</em> to a zoned field, exactly as GnuCOBOL's runtime
   * {@code cob_move_alphanum_to_display}:
   *
   * <ol>
   *   <li>The target starts as zeros. Leading white space (space, tab, LF, VT, FF, CR) is skipped,
   *       then one optional {@code +} or {@code -}.
   *   <li>The digits before the first {@code .} form the integer part, right-aligned in the target
   *       (high-order digits beyond the target dropped); the following digits fill the decimals
   *       left to right until the target ends. Spaces and {@code ,} between digits are ignored.
   *   <li>Any other byte, or a second {@code .}, before the target is full makes the result all
   *       zeros, positive. A {@code -} gives a negative sign (even on zero) when the target is
   *       signed.
   * </ol>
   *
   * Examples (probe): {@code '42'} to 9(4) is {@code 0042}, to S9(4)V99 {@code 004200}; {@code
   * '1234567'} to 9(4) is {@code 4567}; {@code ' 12 '} is {@code 0012}; {@code 'AB12'} and
   * low-values are {@code 0000}.
   *
   * <p><b>Field sources only.</b> cobc compiles an alphanumeric <em>literal</em> source at compile
   * time with different rules ({@code MOVE ' 12 ' TO PIC 9(4)} copies the four bytes raw, {@code
   * MOVE 'AB' TO PIC 9(4)} gives {@code 00AB}). A digit-only literal is safe through {@link
   * #move(byte[], int, int, int, boolean, BigDecimal)}; translators must refuse any other
   * alphanumeric literal moved to a numeric field. DECIMAL-POINT IS COMMA is not supported.
   */
  public static void moveFromAlpha(
      byte[] src, int srcOff, int srcLen, byte[] dst, int off, int len, int scale, boolean signed) {
    byte[] out = new byte[len];
    Arrays.fill(out, (byte) '0');
    int s = srcOff;
    int end = srcOff + srcLen;
    while (s < end && isSpace(src[s])) {
      s++;
    }
    boolean negative = false;
    if (s < end && (src[s] == '+' || src[s] == '-')) {
      negative = src[s] == '-';
      s++;
    }
    int count = 0;
    for (int p = s; p < end && src[p] != '.'; p++) {
      if (isDigit(src[p])) {
        count++;
      }
    }
    int intSize = len - scale;
    int d = 0;
    if (count < intSize) {
      d = intSize - count;
    } else {
      for (; count > intSize; count--) { // drop high-order integer digits
        while (!isDigit(src[s])) {
          s++;
        }
        s++;
      }
    }
    int points = 0;
    for (; s < end && d < len; s++) {
      byte b = src[s];
      if (isDigit(b)) {
        out[d++] = b;
      } else if ((b == '.' && points++ > 0) || (b != '.' && !isSpace(b) && b != ',')) {
        Arrays.fill(dst, off, off + len, (byte) '0'); // invalid source: zero, positive
        return;
      }
    }
    System.arraycopy(out, 0, dst, off, len);
    if (signed && negative) {
      dst[off + len - 1] += 0x40;
    }
  }

  /** C {@code isspace} in the C locale. */
  private static boolean isSpace(byte b) {
    return b == ' ' || (b >= '\t' && b <= '\r');
  }

  private static void write(byte[] buf, int off, int len, BigInteger magnitude, boolean negative) {
    if (len < 1) {
      throw new IllegalArgumentException("zoned field length must be >= 1");
    }
    String digits = magnitude.mod(BigInteger.TEN.pow(len)).toString();
    int pad = len - digits.length();
    for (int i = 0; i < len; i++) {
      buf[off + i] = i < pad ? (byte) '0' : (byte) digits.charAt(i - pad);
    }
    if (negative) {
      buf[off + len - 1] += 0x40;
    }
  }

  private static BigInteger magnitude(byte[] buf, int off, int len) {
    char[] digits = new char[len];
    for (int i = 0; i < len; i++) {
      digits[i] = (char) ('0' + digitOf(buf[off + i]));
    }
    return new BigInteger(new String(digits));
  }

  /** Digit value of one zoned byte (plain, ASCII sign 'p'..'y', or EBCDIC-style overpunch). */
  public static int digitOf(byte b) {
    if (b == '{' || b == '}') {
      return 0;
    }
    if (b >= 'A' && b <= 'I') {
      return b - 'A' + 1;
    }
    if (b >= 'J' && b <= 'R') {
      return b - 'J' + 1;
    }
    return b & 0x0F; // '0'-'9' and 'p'-'y'
  }

  private static boolean isDigit(byte b) {
    return b >= '0' && b <= '9';
  }

  private static IllegalArgumentException invalid(byte[] buf, int off, int len) {
    StringBuilder hex = new StringBuilder();
    for (int i = off; i < off + len; i++) {
      hex.append(String.format("%02x", buf[i] & 0xFF));
    }
    return new IllegalArgumentException(
        "invalid zoned decimal at offset "
            + off
            + ": "
            + Alpha.get(buf, off, len)
            + " (hex "
            + hex
            + "); GnuCOBOL ASCII sign is the last digit + 0x40 ('p'..'y'),"
            + " EBCDIC overpunch {,A-I,},J-R is also accepted");
  }
}
