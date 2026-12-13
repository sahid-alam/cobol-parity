package com.cobolparity.runtime;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Reader for ORGANIZATION LINE SEQUENTIAL files, matching what GnuCOBOL 3.2 READ returns with
 * status 00.
 *
 * <ul>
 *   <li>A record ends at {@code \n}; a {@code \r} right before it is dropped (CRLF files).
 *   <li>A short line is padded with spaces to the record length (fact 9); an empty line is a record
 *       of spaces.
 *   <li>A trailing newline does not start another record; an empty file has no records; a short
 *       last line without a newline is a normal record.
 *   <li>Tab, backspace, form feed, SI and ESC are ordinary data bytes, as are bytes 0x7F..0xFF.
 * </ul>
 *
 * <p>Where GnuCOBOL does <em>not</em> return 00, this reader throws instead of guessing: a line
 * longer than the record (GnuCOBOL: status 06, and the rest of the line becomes the next record), a
 * last line of exactly the record length with no newline (status 06 and a spurious extra record), a
 * {@code \r} not followed by {@code \n} or any other control byte below 0x20 (status 09). Parity
 * test data must not contain these.
 */
public final class LineSeq {
  private LineSeq() {}

  /**
   * All records of a line sequential file.
   *
   * @return one array of exactly {@code recordLength} bytes per record
   * @throws IllegalArgumentException on input GnuCOBOL would not read with status 00
   */
  public static List<byte[]> read(Path path, int recordLength) throws IOException {
    byte[] data = Files.readAllBytes(path);
    List<byte[]> records = new ArrayList<>();
    int start = 0;
    while (start < data.length) {
      int nl = start;
      while (nl < data.length && data[nl] != '\n') {
        nl++;
      }
      boolean hasNewline = nl < data.length;
      int end = hasNewline && nl > start && data[nl - 1] == '\r' ? nl - 1 : nl;
      int line = records.size() + 1;
      for (int i = start; i < end; i++) {
        if (isBad(data[i])) {
          throw bad(path, line, String.format("control byte 0x%02x (GnuCOBOL status 09)", data[i]));
        }
      }
      int len = end - start;
      if (len > recordLength) {
        throw bad(path, line, len + " bytes, longer than the record (GnuCOBOL status 06)");
      }
      if (!hasNewline && len == recordLength) {
        throw bad(path, line, "full-length last line without newline (GnuCOBOL status 06)");
      }
      byte[] rec = new byte[recordLength];
      System.arraycopy(data, start, rec, 0, len);
      Arrays.fill(rec, len, recordLength, (byte) ' ');
      records.add(rec);
      start = nl + 1;
    }
    return records;
  }

  /** GnuCOBOL's IS_BAD_CHAR (libcob/fileio.c): below space, except BS, TAB, FF, SI, ESC. */
  private static boolean isBad(byte b) {
    return b >= 0 && b < ' ' && b != 0x08 && b != '\t' && b != 0x0C && b != 0x0F && b != 0x1B;
  }

  private static IllegalArgumentException bad(Path path, int line, String what) {
    return new IllegalArgumentException(path + ": record " + line + ": " + what);
  }
}
