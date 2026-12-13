package com.cobolparity.runtime;

import java.nio.charset.StandardCharsets;

/** The COBOL STRING statement. */
public final class Str {
  private Str() {}

  /**
   * {@code STRING part1 part2 ... DELIMITED BY SIZE INTO target}: the parts are written one after
   * another from the start of the field. Bytes after the last one written are left untouched (no
   * space padding), so a target that started as low-values keeps 0x00 bytes in its tail (fact 5).
   * Writing stops at the end of the field.
   *
   * @param parts the sending items, each as its bytes in ISO-8859-1 (a numeric DISPLAY field
   *     contributes its digit bytes)
   * @return whether ON OVERFLOW would fire (some part did not fit)
   */
  public static boolean delimitedBySize(CobRecord target, int off, int len, String... parts) {
    return delimitedBySize(target.bytes(), off, len, parts);
  }

  /** As {@link #delimitedBySize(CobRecord, int, int, String...)} on a raw buffer. */
  public static boolean delimitedBySize(byte[] target, int off, int len, String... parts) {
    int pos = 0;
    for (String part : parts) {
      byte[] b = part.getBytes(StandardCharsets.ISO_8859_1);
      int n = Math.min(b.length, len - pos);
      System.arraycopy(b, 0, target, off + pos, n);
      pos += n;
      if (n < b.length) {
        return true;
      }
    }
    return false;
  }
}
