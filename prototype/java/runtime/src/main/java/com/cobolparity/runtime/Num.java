package com.cobolparity.runtime;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;

/**
 * COBOL numeric store and arithmetic semantics, as GnuCOBOL 3.2 implements them with {@code cobc
 * -std=ibm}.
 *
 * <p>Operands must carry their COBOL scale: a field value read with {@link Zoned#decode} has the
 * field's declared scale, and a literal is {@code new BigDecimal("1200")} (scale 0) or {@code new
 * BigDecimal("1.50")} (scale 2). {@link BigDecimal#add}, {@link BigDecimal#subtract} and {@link
 * BigDecimal#multiply} then behave exactly like GnuCOBOL's {@code cob_decimal} operations; division
 * must go through {@link #div}.
 *
 * <p><b>ARITHMETIC-OSVS.</b> {@code -std=ibm} sets {@code arithmetic-osvs: yes}. cobc then
 * truncates some intermediate results to {@code dmax} decimals, where {@code dmax} is the largest
 * scale among the receiving fields and the operands (divisors excluded). A pending intermediate is
 * truncated as soon as cobc loads another operand, unless that operand is a numeric literal written
 * directly as the right operand of an operator; it is also truncated when it becomes the right
 * operand of the next operation. The final result is never truncated (see {@code decimal_compute}
 * and {@code decimal_expand} in cobc/typeck.c).
 *
 * <p>For a division the alignment scale is {@code max(dmax, scale(x) - scale(y))}; for a
 * multiplication it is the sum of the operand scales (which makes the alignment a no-op). Shapes
 * verified against GnuCOBOL 3.2 by the probes (A, B scale 2; C scale 0):
 *
 * <ul>
 *   <li>{@code (A * B) / 1200}: the product is exact and the quotient is the final result, so no
 *       truncation: {@code div(a.multiply(b), new BigDecimal("1200"))}.
 *   <li>{@code A / C * C} (C a data item): {@code align(div(a, c), dmax).multiply(c)}, with dmax 2,
 *       3 and 4.
 *   <li>{@code (A * B) / C * C} into V999: {@code align(div(a.multiply(b), c), 4).multiply(c)}.
 *   <li>{@code A / B * 2} (integer literal): no truncation: {@code div(a, b).multiply(TWO)}.
 *   <li>{@code 2 * (A / B)}: {@code TWO.multiply(align(div(a, b), dmax))}.
 * </ul>
 *
 * Other shapes (deeper nesting, decimal literals) follow from the cobc source but are not probed;
 * add a probe case before relying on one.
 *
 * <p><b>Unsupported:</b> exponentiation ({@code **}) and numeric literals of more than 18 digits.
 * cobc 3.2 does not follow the rules above for them (review probes), and this class has no
 * emulation; a translator must refuse such expressions rather than approximate them.
 */
public final class Num {
  /** GnuCOBOL's {@code COB_MAX_DIGITS}: extra decimals kept by a division. */
  public static final int MAX_DIGITS = 38;

  private Num() {}

  /**
   * The value a COBOL store (MOVE of an arithmetic result, COMPUTE, ADD, SUBTRACT without ON SIZE
   * ERROR) leaves in a numeric field.
   *
   * <p>Order of steps, as in {@code cob_decimal_get_field}: without ROUNDED the value is truncated
   * toward zero to {@code scale} decimals; with ROUNDED it is rounded half away from zero ({@link
   * RoundingMode#HALF_UP}). Then the high-order digits beyond {@code intDigits} are dropped. An
   * unsigned field keeps the magnitude.
   *
   * <p>The result loses one detail that the stored bytes keep: GnuCOBOL takes the sign before the
   * high-order truncation, so -1000 stored in S9(3)V9 is a <em>negative</em> zero ({@code 000p}).
   * Use {@link Zoned#encode} to write a field.
   *
   * @param v value to store
   * @param intDigits digits before the implied decimal point (PIC S9(9)V99: 9)
   * @param scale digits after the implied decimal point (PIC S9(9)V99: 2)
   * @param signed whether the PIC has an S
   * @param rounded whether the statement says ROUNDED
   * @return the stored value, with scale {@code scale}
   */
  public static BigDecimal fit(
      BigDecimal v, int intDigits, int scale, boolean signed, boolean rounded) {
    BigInteger unscaled = scaled(v, scale, rounded).unscaledValue();
    BigInteger digits = unscaled.abs().mod(BigInteger.TEN.pow(intDigits + scale));
    return new BigDecimal(signed && unscaled.signum() < 0 ? digits.negate() : digits, scale);
  }

  /**
   * Whether ON SIZE ERROR would fire when storing {@code v}: after the ROUNDED (or truncating)
   * step, the magnitude needs more than {@code intDigits} integer digits. When it fires, GnuCOBOL
   * leaves the receiving field unchanged.
   */
  public static boolean sizeError(BigDecimal v, int intDigits, int scale, boolean rounded) {
    return scaled(v, scale, rounded)
            .unscaledValue()
            .abs()
            .compareTo(BigInteger.TEN.pow(intDigits + scale))
        >= 0;
  }

  /**
   * COBOL division, exactly as GnuCOBOL's {@code cob_decimal_div}: the quotient keeps {@code
   * scale(dividend) - scale(divisor) + 38} decimals (more when that difference is negative) and is
   * truncated toward zero. A zero dividend gives 0 with scale 0.
   *
   * @throws ArithmeticException on a zero divisor (COBOL raises SIZE ERROR and leaves the target
   *     unchanged; callers that need that path must test the divisor first)
   */
  public static BigDecimal div(BigDecimal dividend, BigDecimal divisor) {
    if (divisor.signum() == 0) {
      throw new ArithmeticException("COBOL division by zero (SIZE ERROR)");
    }
    if (dividend.signum() == 0) {
      return BigDecimal.ZERO;
    }
    int scale = dividend.scale() - divisor.scale();
    int shift = MAX_DIGITS + Math.max(0, -scale);
    BigInteger q =
        dividend
            .unscaledValue()
            .multiply(BigInteger.TEN.pow(shift))
            .divide(divisor.unscaledValue());
    return new BigDecimal(q, scale + shift);
  }

  /**
   * ARITHMETIC-OSVS intermediate alignment ({@code cob_decimal_align}): truncate toward zero to
   * {@code scale} decimals, or extend with zeros. See the class comment for when cobc applies it.
   */
  public static BigDecimal align(BigDecimal v, int scale) {
    return v.setScale(scale, RoundingMode.DOWN);
  }

  private static BigDecimal scaled(BigDecimal v, int scale, boolean rounded) {
    return v.setScale(scale, rounded ? RoundingMode.HALF_UP : RoundingMode.DOWN);
  }
}
