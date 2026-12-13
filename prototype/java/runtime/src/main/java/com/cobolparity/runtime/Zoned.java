package com.cobolparity.runtime;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/**
 * Zoned decimal (USAGE DISPLAY numeric) on a byte buffer, as GnuCOBOL 3.2 stores it on ASCII.
 *
 * <p>One byte per digit, {@code '0'..'9'}, the decimal point implied by the scale. A positive or
 * unsigned value is plain digits. A negative value adds 0x40 to the last digit: {@code '0'..'9'}
 * becomes {@code 'p'..'y'}, so -12.34 in S9(4)V99 is {@code 00123t} (CONTRACTS fact 1). EBCDIC
 * overpunch ({@code '{'}, {@code 'A'..'I'}, {@code '}'}, {@code 'J'..'R'}) is not a GnuCOBOL ASCII
 * encoding and is rejected (fact 2).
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
   * like {@link #move}, so a negative literal keeps its sign even when truncation leaves only
   * zeros.
   */
  public static void move(byte[] dst, int off, int len, int scale, boolean signed, BigDecimal v) {
    BigInteger digits = v.abs().setScale(scale, RoundingMode.DOWN).unscaledValue();
    write(dst, off, len, digits, signed && v.signum() < 0);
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
      digits[i] = (char) ('0' + (buf[off + i] & 0x0F));
    }
    return new BigInteger(new String(digits));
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
            + " EBCDIC overpunch is not supported");
  }
}
