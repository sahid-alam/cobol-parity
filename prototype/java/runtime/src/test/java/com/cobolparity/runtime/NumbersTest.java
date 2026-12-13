package com.cobolparity.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Edge cases of Zoned, Num and Display. Expected values are GnuCOBOL's (CONTRACTS.md facts 1-4,
 * themselves from real runs) or input validation the probes cannot reach.
 */
class NumbersTest {
  private static byte[] b(String s) {
    return s.getBytes(StandardCharsets.ISO_8859_1);
  }

  private static BigDecimal d(String s) {
    return new BigDecimal(s);
  }

  @Test
  void contractFacts() {
    byte[] f = new byte[6];
    Zoned.encode(f, 0, 6, 2, true, d("-12.34"));
    assertEquals("00123t", Alpha.get(f, 0, 6)); // fact 1
    assertEquals(d("19.53"), Num.fit(d("19.536"), 9, 2, true, false)); // fact 3
    assertEquals(d("-24.69"), Num.fit(d("-24.6912"), 9, 2, true, false));
    assertEquals(d("333324999.91"), Num.fit(d("8333324999.916"), 9, 2, true, false)); // fact 4
    assertEquals(d("15824998.99"), Num.fit(d("10015824998.99"), 10, 2, true, false));
  }

  @Test
  void fitRoundsHalfAwayFromZeroAndKeepsMagnitudeWhenUnsigned() {
    assertEquals(d("-0.01"), Num.fit(d("-0.005"), 9, 2, true, true));
    assertEquals(d("0.01"), Num.fit(d("0.005"), 9, 2, true, true));
    assertEquals(d("0.00"), Num.fit(d("0.0049999"), 9, 2, true, true));
    assertEquals(d("19.53"), Num.fit(d("-19.53"), 5, 2, false, false));
    assertEquals(d("0.0"), Num.fit(d("-1000"), 3, 1, true, false));
  }

  @Test
  void sizeError() {
    assertFalse(Num.sizeError(d("999999999.99"), 9, 2, false));
    assertTrue(Num.sizeError(d("1000000000.00"), 9, 2, false));
    assertFalse(Num.sizeError(d("99999.994"), 5, 2, true));
    assertTrue(Num.sizeError(d("99999.995"), 5, 2, true));
    assertFalse(Num.sizeError(d("99999.999"), 5, 2, false));
    assertTrue(Num.sizeError(d("-100000"), 5, 2, false));
  }

  @Test
  void divisionKeeps38ExtraDigitsAndTruncates() {
    BigDecimal q = Num.div(d("1.00"), d("3"));
    assertEquals(40, q.scale());
    assertEquals(d("0." + "3".repeat(40)), q);
    assertEquals(d("-0." + "6".repeat(40)), Num.div(d("-2.00"), d("3")));
    assertEquals(BigDecimal.ZERO, Num.div(d("0.00"), d("7")));
    BigDecimal big = Num.div(d("1"), d("0.001")); // scale difference -3: 38 decimals remain
    assertEquals(38, big.scale());
    assertEquals(0, d("1000").compareTo(big));
    assertThrows(ArithmeticException.class, () -> Num.div(d("1"), d("0.00")));
  }

  @Test
  void alignTruncatesOrExtends() {
    assertEquals(d("0.33"), Num.align(d("0.3399"), 2));
    assertEquals(d("-0.33"), Num.align(d("-0.3399"), 2));
    assertEquals(d("1.500"), Num.align(d("1.5"), 3));
  }

  @Test
  void negativeZeroReadsAsZeroButKeepsItsSign() {
    byte[] f = b("000p");
    assertEquals(d("0.0"), Zoned.decode(f, 0, 4, 1, true));
    assertTrue(Zoned.isNegative(f, 0, 4, true));
    assertEquals("0000-", Display.zoned(f, 0, 4, true));
  }

  @Test
  void putIgnoresSignWhenTheScaledValueIsZero() {
    byte[] f = new byte[4];
    Zoned.encode(f, 0, 4, 1, true, d("-0.04"));
    assertEquals("0000", Alpha.get(f, 0, 4));
  }

  @ParameterizedTest
  @ValueSource(strings = {"0012{", "0012A", "0012I", "0012}", "0012J", "0012R", "0012 ", "00 12"})
  void rejectsEbcdicOverpunchAndNonDigits(String text) {
    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> Zoned.decode(b(text), 0, 5, 0, true));
    assertTrue(e.getMessage().contains("invalid zoned decimal"), e.getMessage());
  }

  @Test
  void rejectsLowValuesSignInUnsignedAndSignNotLast() {
    assertThrows(IllegalArgumentException.class, () -> Zoned.decode(new byte[3], 0, 3, 0, false));
    assertThrows(IllegalArgumentException.class, () -> Zoned.decode(b("12t"), 0, 3, 0, false));
    assertThrows(IllegalArgumentException.class, () -> Zoned.decode(b("1t3"), 0, 3, 0, true));
    assertThrows(IllegalArgumentException.class, () -> Zoned.decode(b("123"), 0, 0, 0, true));
  }

  @Test
  void decodesAtAnOffset() {
    byte[] rec = b("xx0000001953vyy");
    assertEquals(d("-1953.6"), Zoned.decode(rec, 2, 11, 1, true));
  }

  @Test
  void displayRejectsUnsupportedParts() {
    assertThrows(IllegalArgumentException.class, () -> Display.binary(1, 3, true));
    assertThrows(IllegalArgumentException.class, () -> Display.bytes(42));
    assertEquals("-09223372036854775808", Display.binary(Long.MIN_VALUE, 8, true));
    assertEquals("18446744073709551615", Display.binary(-1L, 8, false));
  }
}
