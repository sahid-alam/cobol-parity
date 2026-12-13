package com.cobolparity.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Replays every arith.golden case (written by GnuCOBOL from arith.cbl) with Num and Zoned and
 * demands the same bytes in every receiving field.
 */
class ArithProbeTest {
  private static final BigDecimal TWO = new BigDecimal("2");
  private static final BigDecimal LIT_1200 = new BigDecimal("1200");

  /** The receiving fields of arith.cbl, in output order. */
  private record Target(int intDigits, int scale, boolean signed, boolean rounded, boolean onSize) {
    int length() {
      return intDigits + scale;
    }
  }

  private static final List<Target> TARGETS =
      List.of(
          new Target(9, 2, true, false, false), // T1
          new Target(9, 2, true, true, false), // T2 ROUNDED
          new Target(3, 1, true, false, false), // T3
          new Target(3, 1, true, true, false), // T4 ROUNDED
          new Target(5, 2, false, false, false), // T5 unsigned
          new Target(9, 2, true, false, true), // T6 ON SIZE ERROR
          new Target(10, 2, true, false, false), // T7
          new Target(5, 2, true, true, true)); // T8 ROUNDED ON SIZE ERROR

  static Stream<String> cases() throws IOException {
    return Golden.lines("arith.golden").stream();
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("cases")
  void matchesGnuCobol(String line) {
    String[] f = line.split(" ");
    String op = f[1];
    BigDecimal a = decode(f[2], 2);
    BigDecimal b = decode(f[3], 2);
    BigDecimal c = decode(f[4], 0);
    byte[] t = bytes(f[5]);
    BigDecimal tv = Zoned.decode(t, 0, t.length, 2, true);

    StringBuilder expected = new StringBuilder(String.join(" ", List.of(f).subList(0, 7)));
    for (Target target : TARGETS) {
      // MOVE C-T TO every target first: it is what ADD/SUBTRACT start from and what a SIZE ERROR
      // leaves in place.
      byte[] field = new byte[target.length()];
      Zoned.move(t, 0, t.length, 2, true, field, 0, field.length, target.scale(), target.signed());
      BigDecimal before = Zoned.decode(field, 0, field.length, target.scale(), target.signed());
      int dmax = 2; // largest scale among receiving fields and non-divisor operands
      BigDecimal v =
          switch (op) {
            case "D1" -> Num.div(a.multiply(b), LIT_1200);
            case "D2" -> Num.div(a.multiply(b), c);
            case "D3" -> Num.align(Num.div(a, c), dmax).multiply(c);
            case "D4" -> Num.div(a, b).multiply(TWO);
            case "D5" -> TWO.multiply(Num.align(Num.div(a, b), dmax));
            case "D6" -> Num.div(a, c);
            case "M1" -> a.multiply(b);
            case "S1" -> a.subtract(tv);
            case "AD" -> before.add(a);
            case "SB" -> before.subtract(a);
            default -> throw new IllegalArgumentException("unknown op " + op);
          };
      boolean overflow =
          target.onSize() && Num.sizeError(v, target.intDigits(), target.scale(), target.rounded());
      if (!overflow) {
        Zoned.encode(field, 0, field.length, target.scale(), target.signed(), v, target.rounded());
        BigDecimal fit =
            Num.fit(v, target.intDigits(), target.scale(), target.signed(), target.rounded());
        assertEquals(fit, Zoned.decode(field, 0, field.length, target.scale(), target.signed()));
      }
      expected.append(" ");
      if (target.onSize()) {
        expected.append(overflow ? 'Y' : 'N');
      }
      expected.append(Alpha.get(field, 0, field.length));
    }
    assertEquals(line, expected.toString());
  }

  private static byte[] bytes(String s) {
    return s.getBytes(StandardCharsets.ISO_8859_1);
  }

  private static BigDecimal decode(String s, int scale) {
    byte[] b = bytes(s);
    return Zoned.decode(b, 0, b.length, scale, true);
  }
}
