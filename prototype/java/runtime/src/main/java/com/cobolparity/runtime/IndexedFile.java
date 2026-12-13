package com.cobolparity.runtime;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * In-memory emulation of an ORGANIZATION INDEXED file, with the file statuses GnuCOBOL 3.2 (BDB
 * handler) returns.
 *
 * <p>Records are kept in primary-key order. Keys compare as unsigned bytes, like BDB's memcmp on
 * the key bytes (so {@code 'k'} sorts after {@code 'K'} and 0xE9 after both). An optional alternate
 * key allows duplicates; duplicates are kept in insertion order.
 *
 * <p>Statuses, verified against GnuCOBOL by the files probe:
 *
 * <table>
 *   <caption>File status per operation</caption>
 *   <tr><td>{@link #write}</td><td>00, or 22 for a duplicate primary key (a duplicate alternate
 *       key is still 00)</td></tr>
 *   <tr><td>{@link #read}, {@link #readAlt}</td><td>00, or 23 when not found (00 even when more
 *       alternate duplicates follow)</td></tr>
 *   <tr><td>{@link #rewrite}</td><td>00, or 21 when no record has that primary key</td></tr>
 *   <tr><td>{@link #next}</td><td>00, then 10 at the end, then 46 for a READ after the end</td></tr>
 * </table>
 *
 * <p>This class keeps no OPEN/CLOSE state and does not check the ACCESS MODE.
 */
public final class IndexedFile {
  private final int recordLength;
  private final int keyOffset;
  private final int keyLength;
  private final int altOffset;
  private final int altLength;
  // ponytail: ISO-8859-1 strings as keys; String order on chars 0..255 is unsigned byte order.
  private final TreeMap<String, byte[]> records = new TreeMap<>();
  private final Map<String, List<String>> alternate = new HashMap<>();
  private String lastKey;
  private boolean atEnd;

  /** An empty file without an alternate key. */
  public IndexedFile(int recordLength, int keyOffset, int keyLength) {
    this(recordLength, keyOffset, keyLength, -1, 0);
  }

  /**
   * An empty file with an alternate key (WITH DUPLICATES).
   *
   * @param altOffset offset of the alternate key, or -1 for none
   */
  public IndexedFile(int recordLength, int keyOffset, int keyLength, int altOffset, int altLength) {
    if (keyOffset < 0 || keyLength < 1 || keyOffset + keyLength > recordLength) {
      throw new IllegalArgumentException("primary key outside the record");
    }
    if (altOffset >= 0 && (altLength < 1 || altOffset + altLength > recordLength)) {
      throw new IllegalArgumentException("alternate key outside the record");
    }
    this.recordLength = recordLength;
    this.keyOffset = keyOffset;
    this.keyLength = keyLength;
    this.altOffset = altOffset;
    this.altLength = altLength;
  }

  /** Load from a line sequential file; see {@link #load(Path, int, int, int, int, int)}. */
  public static IndexedFile load(Path txt, int recordLength, int keyOffset, int keyLength)
      throws IOException {
    return load(txt, recordLength, keyOffset, keyLength, -1, 0);
  }

  /**
   * Load from a line sequential file ({@link LineSeq}), writing the records in file order, like the
   * harness loaders do before the COBOL program runs.
   *
   * @throws IllegalArgumentException on a duplicate primary key (GnuCOBOL status 22: the record
   *     would be missing from the COBOL side), or input {@link LineSeq} rejects
   */
  public static IndexedFile load(
      Path txt, int recordLength, int keyOffset, int keyLength, int altOffset, int altLength)
      throws IOException {
    IndexedFile file = new IndexedFile(recordLength, keyOffset, keyLength, altOffset, altLength);
    int line = 0;
    for (byte[] rec : LineSeq.read(txt, recordLength)) {
      line++;
      if (!"00".equals(file.write(rec))) {
        throw new IllegalArgumentException(
            txt + ": record " + line + ": duplicate primary key " + file.primaryKey(rec));
      }
    }
    return file;
  }

  /** Number of records. */
  public int size() {
    return records.size();
  }

  /** WRITE a record: status 00, or 22 if the primary key exists (the record is not added). */
  public String write(byte[] record) {
    checkLength(record);
    String key = primaryKey(record);
    if (records.containsKey(key)) {
      return "22";
    }
    records.put(key, record.clone());
    if (altOffset >= 0) {
      alternate.computeIfAbsent(altKey(record), k -> new ArrayList<>()).add(key);
    }
    return "00";
  }

  /**
   * Random READ by primary key ({@code READ file INTO into}): on 00 the record is moved into {@code
   * into} (group move); on 23 {@code into} is unchanged.
   */
  public String read(byte[] key, Record into) {
    byte[] rec = records.get(text(key, keyLength));
    if (rec == null) {
      return "23";
    }
    into.copyFrom(rec);
    return "00";
  }

  /**
   * Random READ by the alternate key ({@code READ file INTO into KEY IS alt-key}): the first record
   * written with that key value. Status 00 or 23, as {@link #read}.
   */
  public String readAlt(byte[] altKey, Record into) {
    if (altOffset < 0) {
      throw new IllegalStateException("file has no alternate key");
    }
    List<String> keys = alternate.get(text(altKey, altLength));
    if (keys == null || keys.isEmpty()) {
      return "23";
    }
    into.copyFrom(records.get(keys.get(0)));
    return "00";
  }

  /**
   * REWRITE the record with the same primary key: 00, or 21 when there is none. When the alternate
   * key changes, the record moves to the end of the new key's duplicates.
   */
  public String rewrite(byte[] record) {
    checkLength(record);
    String key = primaryKey(record);
    byte[] old = records.get(key);
    if (old == null) {
      return "21";
    }
    records.put(key, record.clone());
    if (altOffset >= 0 && !altKey(old).equals(altKey(record))) {
      alternate.get(altKey(old)).remove(key);
      alternate.computeIfAbsent(altKey(record), k -> new ArrayList<>()).add(key);
    }
    return "00";
  }

  /** REWRITE from a record buffer. */
  public String rewrite(Record record) {
    return rewrite(record.bytes());
  }

  /**
   * Sequential READ NEXT ({@code READ file INTO into} with ACCESS SEQUENTIAL): records in
   * primary-key order from the first. Status 00, 10 at the end, 46 for a READ after the end. A
   * record rewritten during the scan is seen with its new contents.
   */
  public String next(Record into) {
    if (atEnd) {
      return "46";
    }
    String key =
        lastKey == null
            ? (records.isEmpty() ? null : records.firstKey())
            : records.higherKey(lastKey);
    if (key == null) {
      atEnd = true;
      return "10";
    }
    lastKey = key;
    into.copyFrom(records.get(key));
    return "00";
  }

  /**
   * Write all records in primary-key order as fixed-length records without newlines (how the
   * harness unloads the final file state).
   */
  public void writeFixed(Path out) throws IOException {
    try (FixedWriter w = new FixedWriter(out, recordLength)) {
      for (byte[] rec : records.values()) {
        w.write(rec);
      }
    }
  }

  private void checkLength(byte[] record) {
    if (record.length != recordLength) {
      throw new IllegalArgumentException(
          "record is " + record.length + " bytes, file record length is " + recordLength);
    }
  }

  private String primaryKey(byte[] record) {
    return Alpha.get(record, keyOffset, keyLength);
  }

  private String altKey(byte[] record) {
    return Alpha.get(record, altOffset, altLength);
  }

  private static String text(byte[] key, int length) {
    if (key.length != length) {
      throw new IllegalArgumentException("key is " + key.length + " bytes, expected " + length);
    }
    return Alpha.get(key, 0, length);
  }
}
