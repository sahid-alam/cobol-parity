package com.cobolparity.runtime;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Alphanumeric (PIC X) fields on a byte buffer. Text is ISO-8859-1, so every byte value 0x00..0xFF
 * maps to exactly one char and back: low-values and raw bytes survive a round trip through String.
 */
public final class Alpha {
  private Alpha() {}

  /**
   * MOVE to a PIC X field: left-justified, padded with spaces on the right, truncated on the right.
   * Also covers MOVE of an unsigned integer zoned field to PIC X (its digit bytes are the source).
   */
  public static void move(byte[] dst, int off, int len, String src) {
    move(dst, off, len, src.getBytes(StandardCharsets.ISO_8859_1));
  }

  /** MOVE of raw bytes to a PIC X field (or a group): pad with spaces, truncate on the right. */
  public static void move(byte[] dst, int off, int len, byte[] src) {
    int n = Math.min(len, src.length);
    System.arraycopy(src, 0, dst, off, n);
    Arrays.fill(dst, off + n, off + len, (byte) ' ');
  }

  /** The field's bytes as a String (ISO-8859-1, one char per byte). */
  public static String get(byte[] buf, int off, int len) {
    return new String(buf, off, len, StandardCharsets.ISO_8859_1);
  }
}
