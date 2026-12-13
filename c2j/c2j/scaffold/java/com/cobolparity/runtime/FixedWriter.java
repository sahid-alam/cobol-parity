package com.cobolparity.runtime;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writer for ORGANIZATION SEQUENTIAL (record sequential) files as GnuCOBOL writes fixed-length
 * records, one per line (c2j convention, so every converted program can read every file). Opening truncates the file
 * (OPEN OUTPUT).
 */
public final class FixedWriter implements AutoCloseable {
  private final OutputStream out;
  private final int recordLength;

  /** OPEN OUTPUT: create or truncate {@code path}. */
  public FixedWriter(Path path, int recordLength) throws IOException {
    this.out = new BufferedOutputStream(Files.newOutputStream(path));
    this.recordLength = recordLength;
  }

  /**
   * WRITE one record.
   *
   * @throws IllegalArgumentException if the record is not exactly the record length
   */
  public void write(byte[] record) throws IOException {
    if (record.length != recordLength) {
      throw new IllegalArgumentException(
          "record is " + record.length + " bytes, file record length is " + recordLength);
    }
    out.write(record);
    out.write('\n'); // c2j: every data file is one fixed-length record per line
  }

  /** WRITE ... FROM a record buffer. */
  public void write(CobRecord record) throws IOException {
    write(record.bytes());
  }

  /** CLOSE. */
  @Override
  public void close() throws IOException {
    out.close();
  }
}
