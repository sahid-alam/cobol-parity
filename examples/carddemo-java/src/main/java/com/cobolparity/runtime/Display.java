package com.cobolparity.runtime;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

/**
 * Byte-exact COBOL DISPLAY output, as GnuCOBOL 3.2 with {@code -std=ibm} ({@code pretty-display:
 * no}) writes it.
 *
 * <ul>
 *   <li>Alphanumeric items and groups: their raw bytes, unchanged (low-values included).
 *   <li>Unsigned zoned items: their digit bytes. Signed zoned items: the digits without decimal
 *       point, then a trailing {@code +} or {@code -} (S9(9)V99 -12.34 shows {@code 00000001234-});
 *       see {@link #zoned}.
 *   <li>Binary (COMP/BINARY) items: a leading sign when signed, then the value zero-padded to the
 *       digits that the storage size can hold: 5 for 2 bytes, 10 for 4, 20 for 8 (S9(9) COMP 42
 *       shows {@code +0000000042}); see {@link #binary}.
 * </ul>
 *
 * Each DISPLAY statement ends with a single {@code \n}.
 */
public final class Display {
  private Display() {}

  /**
   * One DISPLAY statement on {@code System.out}: the parts' bytes, then {@code \n}. See {@link
   * #bytes} for the part types.
   */
  public static void line(Object... parts) {
    line(System.out, parts);
  }

  /** One DISPLAY statement on {@code out}. */
  public static void line(PrintStream out, Object... parts) {
    byte[] b = bytes(parts);
    out.write(b, 0, b.length);
    out.write('\n');
    out.flush();
  }

  /**
   * The bytes of a DISPLAY's items, concatenated: a {@code String} as ISO-8859-1 (literals, values
   * from {@link Alpha#get}, {@link #zoned} or {@link #binary}), a {@code byte[]} raw, a {@link
   * CobRecord} as its raw bytes (a group item).
   */
  public static byte[] bytes(Object... parts) {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (Object part : parts) {
      byte[] b =
          switch (part) {
            case String s -> s.getBytes(StandardCharsets.ISO_8859_1);
            case byte[] raw -> raw;
            case CobRecord r -> r.bytes();
            default ->
                throw new IllegalArgumentException(
                    "DISPLAY part must be String, byte[] or CobRecord: " + part.getClass());
          };
      out.write(b, 0, b.length);
    }
    return out.toByteArray();
  }

  /**
   * How DISPLAY shows a zoned (USAGE DISPLAY) numeric item: unsigned as its digits; signed as its
   * digits followed by {@code -} when the sign is negative (including a negative zero) or {@code
   * +}.
   */
  public static String zoned(byte[] buf, int off, int len, boolean signed) {
    boolean negative = Zoned.isNegative(buf, off, len, signed);
    if (!signed) {
      return Alpha.get(buf, off, len);
    }
    char[] digits = new char[len];
    for (int i = 0; i < len; i++) {
      digits[i] = (char) ('0' + Zoned.digitOf(buf[off + i]));
    }
    return new String(digits) + (negative ? '-' : '+');
  }

  /**
   * How DISPLAY shows a binary (COMP, BINARY) item of {@code bytes} storage bytes (2, 4 or 8 under
   * {@code binary-size: 2-4-8}; S9(1)-S9(4) take 2, S9(5)-S9(9) take 4, S9(10)-S9(18) take 8).
   */
  public static String binary(long value, int bytes, boolean signed) {
    int digits =
        switch (bytes) {
          case 2 -> 5;
          case 4 -> 10;
          case 8 -> 20;
          default -> throw new IllegalArgumentException("binary size must be 2, 4 or 8: " + bytes);
        };
    String magnitude =
        signed ? Long.toString(value).replace("-", "") : Long.toUnsignedString(value);
    String text = "0".repeat(digits - magnitude.length()) + magnitude;
    return signed ? (value < 0 ? "-" : "+") + text : text;
  }
}
