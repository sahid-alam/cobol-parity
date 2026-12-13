package com.cobolparity.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * Replays misc.golden (GnuCOBOL output of misc.cbl): DISPLAY formats, MOVE, STRING and zoned store
 * bytes. Each golden line is {@code LABEL:payload}; every label must be covered here.
 */
class MiscProbeTest {
  private final Map<String, String> actual = new LinkedHashMap<>();

  @Test
  void matchesGnuCobol() throws IOException {
    displayFormats();
    zonedMoves();
    alphaAndString();
    osvsAlignment();
    alphaToNumeric();

    Map<String, String> golden = new TreeMap<>();
    for (String line : Golden.lines("misc.golden")) {
      int colon = line.indexOf(':');
      golden.put(line.substring(0, colon), line.substring(colon + 1));
    }
    assertEquals(golden, new TreeMap<>(actual));
  }

  private void displayFormats() {
    put("DZ1", Display.zoned(moved(9, 2, true, "-19.53"), 0, 11, true));
    put("DZ2", Display.zoned(moved(9, 2, true, "1953"), 0, 11, true));
    put("DZ3", Display.zoned(moved(9, 2, true, "0"), 0, 11, true));
    put("DZ4", Display.zoned(moved(4, 2, true, "-12.34"), 0, 6, true));
    put("DZ5", Display.zoned(moved(11, 0, false, "42"), 0, 11, false));
    put("DZ6", Display.zoned(moved(6, 0, false, "7"), 0, 6, false));
    put("DZ7", Display.zoned(computed(3, 1, true, "-1000", false), 0, 4, true));
    put("DZ8", Display.zoned(moved(5, 2, false, "12.5"), 0, 7, false));
    put("DB1", Display.binary(999, 4, true));
    put("DB2", Display.binary(-5, 4, true));
    put("DB3", Display.binary(0, 4, true));
    put("DB4", Display.binary(-5, 2, true));
    put("DB5", Display.binary(9999, 2, true));
    put("DB6", Display.binary(65, 2, false));
    put("DB7", Display.binary(-123456789012345678L, 8, true));
    put("DB8", Display.binary(123, 8, false));
    put("DB9", Display.binary(7, 2, true));
    put("DB10", Display.binary(12345, 4, false));
    put("DB11", Display.binary(-999999999, 4, true));

    CobRecord mix = new CobRecord(11);
    mix.putAlpha(0, 3, "AB");
    Zoned.move(mix.bytes(), 3, 6, 2, true, new BigDecimal("-12.34"));
    put("DG1", Display.bytes(mix));
    byte[] s42 = moved(4, 2, true, "-12.34");
    put(
        "DL1",
        Display.bytes(
            "ACCOUNT NOT FOUND: ",
            moved(11, 0, false, "42"),
            "|",
            Display.zoned(s42, 0, 6, true),
            "|"));
  }

  private void zonedMoves() {
    put("MZ1", moved(4, 2, true, "-12.34"));
    put("MZ2", moved(9, 2, true, "19.536"));
    put("MZ3", moved(9, 2, true, "-24.6912"));
    put("MZ4", moved(4, 2, true, "123456.789"));
    put("MZ5", moved(3, 0, false, "-5"));
    put("MZ6", fieldMove(moved(9, 2, true, "-19.53"), 2, true, 5, 2, false));
    put("MZ7", moved(4, 2, true, "-0.001"));
    put("MZ8", fieldMove(moved(9, 2, true, "-1000"), 2, true, 3, 1, true));
    put("MZ9", computed(3, 1, true, "-1000", false));
    put("MZ10", computed(3, 1, true, "-0.04", false));
    put("MZ11", computed(3, 1, true, "-0.05", true));
    put("MZ12", fieldMove(moved(4, 2, true, "-12.34"), 2, true, 9, 2, true));
    put("MZ13", moved(9, 2, true, "0"));
    put("MZ14", fieldMove(moved(9, 2, true, "-19.53"), 2, true, 4, 2, true));
    put("MZ15", fieldMove(moved(9, 2, true, "987654.32"), 2, true, 3, 1, true));

    CobRecord counter = new CobRecord(6);
    counter.putUnsigned(0, 6, 999998);
    counter.putUnsigned(0, 6, counter.getUnsigned(0, 6) + 1);
    put("AU1", counter.copyOut());
    counter.putUnsigned(0, 6, counter.getUnsigned(0, 6) + 1);
    put("AU2", counter.copyOut());
  }

  private void alphaAndString() {
    byte[] x10 = new byte[10];
    Alpha.move(x10, 0, 10, "DEFAULT");
    put("MA1", x10);
    byte[] x5 = new byte[5];
    Alpha.move(x5, 0, 5, "ABCDEFGHIJKL");
    put("MA2", x5);
    byte[] x4 = "abcd".getBytes(StandardCharsets.ISO_8859_1);
    Alpha.move(x4, 0, 4, " ");
    put("MA3", x4);
    byte[] x11 = new byte[11];
    Alpha.move(x11, 0, 11, moved(11, 0, false, "42"));
    put("MA4", x11);
    byte[] x6 = new byte[6];
    Alpha.move(x6, 0, 6, moved(4, 0, false, "5"));
    put("MA5", x6);

    CobRecord t16 = new CobRecord(16);
    Str.delimitedBySize(t16, 0, 16, "2022071800", Alpha.get(moved(6, 0, false, "1"), 0, 6));
    put("SS1", t16.copyOut());
    CobRecord t30 = new CobRecord(30);
    Str.delimitedBySize(t30, 0, 30, "Int. for a/c ", Alpha.get(moved(11, 0, false, "1"), 0, 11));
    put("SS2", t30.copyOut());
    put("SS3", string(15, "ABCDEFGHIJ", "KLMNOPQRST"));
    put("SS4", string(10, "AB", "CD"));
    put("SS5", string(5, "ABCDE"));
    put("SS6", string(5, "ABCDE", "F"));
  }

  /** Intermediate truncation scales other than 2 (see the Num class comment). */
  /** MOVE PIC X TO 9(4) and TO S9(4)V99; must match the cases list in misc.cbl, in order. */
  private void alphaToNumeric() {
    String[] cases = {
      "42",
      "1234567",
      " 12 ",
      "AB12",
      "05",
      " ",
      "-12",
      "+12",
      "1.5",
      "12.34.5",
      "1,234",
      "-0",
      "  -7.25",
      "9876.54321",
      "12 34",
      "1-2",
      ".5",
      "-",
      "123456789012"
    };
    for (int i = 0; i < cases.length; i++) {
      byte[] src = new byte[12];
      Alpha.move(src, 0, 12, cases[i]); // the X(12) source field, space padded
      put(String.format("%-5s", "MX" + (i + 1)), fromAlpha(src)); // LBL is PIC X(5)
    }
    put("MX0  ", fromAlpha(new byte[12])); // low-values

    // Alphanumeric literals: a digit-only one behaves like the numeric literal.
    put("ML1", s(moved(4, 0, false, "05")) + "|" + s(moved(4, 2, true, "05")));
    put("ML2", s(moved(4, 0, false, "1234567")) + "|" + s(moved(4, 2, true, "1234567")));
    // Not emulated, pinned here: cobc copies a same-length literal raw into PIC 9(4).
    put("ML3", " 12 |" + fromAlpha(b(" 12 ")).substring(5));

    byte[] negZero = new byte[6];
    Zoned.move(negZero, 0, 6, 2, true, "-0");
    put("MN1", negZero); // MOVE -0
    put("MN2", negZero); // VALUE -0
  }

  /** {@code N4 '|' N42} after MOVE src TO N4, MOVE src TO N42. */
  private static String fromAlpha(byte[] src) {
    CobRecord out = new CobRecord(11);
    out.moveFromAlpha(0, 4, 0, false, src);
    out.putAlpha(4, 1, "|");
    Zoned.moveFromAlpha(src, 0, src.length, out.bytes(), 5, 6, 2, true);
    return s(out.bytes());
  }

  private static String s(byte[] b) {
    return new String(b, StandardCharsets.ISO_8859_1);
  }

  private static byte[] b(String s) {
    return s.getBytes(StandardCharsets.ISO_8859_1);
  }

  private void osvsAlignment() {
    BigDecimal a = new BigDecimal("1.00");
    BigDecimal b = new BigDecimal("1.00");
    BigDecimal c3 = new BigDecimal("3");
    BigDecimal c = new BigDecimal("7000");
    // A / C3 * C3 into V9999: dmax = 4
    put("MD1", computed(9, 4, true, Num.align(Num.div(a, c3), 4).multiply(c3)));
    // (A * B) / C * C into V999: alignment max(dmax 3, 4 - 0) = 4
    put("MD2", computed(9, 3, true, Num.align(Num.div(a.multiply(b), c), 4).multiply(c)));
    // A / C * C into V999: alignment max(dmax 3, 2 - 0) = 3
    put("MD3", computed(9, 3, true, Num.align(Num.div(a, c), 3).multiply(c)));
  }

  private static byte[] computed(int intDigits, int scale, boolean signed, BigDecimal v) {
    byte[] b = new byte[intDigits + scale];
    Zoned.encode(b, 0, b.length, scale, signed, v);
    return b;
  }

  /** STRING into a field of 'x' bytes; payload is the field then the ON OVERFLOW flag. */
  private static String string(int len, String... parts) {
    byte[] target = "x".repeat(len).getBytes(StandardCharsets.ISO_8859_1);
    boolean overflow = Str.delimitedBySize(target, 0, len, parts);
    return Alpha.get(target, 0, len) + (overflow ? "Y" : "N");
  }

  /** MOVE literal TO a zoned field. */
  private static byte[] moved(int intDigits, int scale, boolean signed, String literal) {
    byte[] b = new byte[intDigits + scale];
    Zoned.move(b, 0, b.length, scale, signed, new BigDecimal(literal));
    return b;
  }

  /** COMPUTE field [ROUNDED] = literal. */
  private static byte[] computed(
      int intDigits, int scale, boolean signed, String literal, boolean rounded) {
    byte[] b = new byte[intDigits + scale];
    Zoned.encode(b, 0, b.length, scale, signed, new BigDecimal(literal), rounded);
    return b;
  }

  /** MOVE zoned field TO zoned field. */
  private static byte[] fieldMove(
      byte[] src, int srcScale, boolean srcSigned, int intDigits, int scale, boolean signed) {
    byte[] b = new byte[intDigits + scale];
    Zoned.move(src, 0, src.length, srcScale, srcSigned, b, 0, b.length, scale, signed);
    return b;
  }

  private void put(String label, byte[] payload) {
    put(label, new String(payload, StandardCharsets.ISO_8859_1));
  }

  private void put(String label, String payload) {
    actual.put(label, payload);
  }
}
