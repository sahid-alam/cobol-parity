package com.cobolparity.runtime;

import java.math.BigDecimal;
import java.util.Arrays;

/**
 * A fixed-length record buffer (an 01 level item) with typed field access by offset.
 *
 * <p>A new record is all low-values (0x00), like WORKING-STORAGE without VALUE under GnuCOBOL (fact
 * 5). Field methods take the field's offset and length in bytes, as in the copybook layout.
 */
public final class CobRecord {
  private final byte[] data;

  /** A record of {@code length} low-value bytes. */
  public CobRecord(int length) {
    data = new byte[length];
  }

  /** The live buffer (not a copy): writes to it change the record. */
  public byte[] bytes() {
    return data;
  }

  /** Record length in bytes. */
  public int length() {
    return data.length;
  }

  /** A copy of the whole record (for WRITE ... FROM, or to keep a snapshot). */
  public byte[] copyOut() {
    return data.clone();
  }

  /**
   * Group MOVE into this record ({@code MOVE src TO record}, {@code READ ... INTO record}): copy
   * from the start, pad with spaces when {@code src} is shorter, truncate when longer.
   */
  public void copyFrom(byte[] src) {
    Alpha.move(data, 0, data.length, src);
  }

  /** Group MOVE from another record. */
  public void copyFrom(CobRecord src) {
    copyFrom(src.data);
  }

  /** Fill the whole record with one byte value (MOVE LOW-VALUES / SPACES / HIGH-VALUES). */
  public void fill(byte b) {
    Arrays.fill(data, b);
  }

  /** A copy of the bytes of a field (or group) at {@code off}. */
  public byte[] get(int off, int len) {
    return Arrays.copyOfRange(data, off, off + len);
  }

  /** PIC X field as text, see {@link Alpha#get}. */
  public String getAlpha(int off, int len) {
    return Alpha.get(data, off, len);
  }

  /** MOVE to a PIC X field, see {@link Alpha#move(byte[], int, int, String)}. */
  public void putAlpha(int off, int len, String s) {
    Alpha.move(data, off, len, s);
  }

  /** MOVE raw bytes to a PIC X field or group, see {@link Alpha#move(byte[], int, int, byte[])}. */
  public void putAlpha(int off, int len, byte[] src) {
    Alpha.move(data, off, len, src);
  }

  /** Zoned field value, see {@link Zoned#decode}. */
  public BigDecimal getZoned(int off, int len, int scale, boolean signed) {
    return Zoned.decode(data, off, len, scale, signed);
  }

  /**
   * Store an arithmetic result without ROUNDED, see {@link Zoned#encode}. Not a MOVE: for {@code
   * MOVE field-a TO field-b} use {@link #moveZoned}, which keeps a negative zero's sign.
   */
  public void putZoned(int off, int len, int scale, boolean signed, BigDecimal v) {
    Zoned.encode(data, off, len, scale, signed, v, false);
  }

  /**
   * Store an arithmetic result, see {@link Zoned#encode}. Not a MOVE: see {@link #putZoned(int,
   * int, int, boolean, BigDecimal)}.
   */
  public void putZoned(int off, int len, int scale, boolean signed, BigDecimal v, boolean rounded) {
    Zoned.encode(data, off, len, scale, signed, v, rounded);
  }

  /**
   * {@code MOVE src-field TO field} between zoned fields, see {@link Zoned#move(byte[], int, int,
   * int, boolean, byte[], int, int, int, boolean)}. Unlike {@code putZoned(getZoned(...))} it
   * copies the source sign even for a negative zero ({@code 0000000000p}), as GnuCOBOL does.
   */
  public void moveZoned(
      int off,
      int len,
      int scale,
      boolean signed,
      CobRecord src,
      int srcOff,
      int srcLen,
      int srcScale,
      boolean srcSigned) {
    Zoned.move(src.data, srcOff, srcLen, srcScale, srcSigned, data, off, len, scale, signed);
  }

  /**
   * {@code MOVE alpha-field TO field} where the source is PIC X and the target zoned, see {@link
   * Zoned#moveFromAlpha} (field sources only; a digit-only literal goes through {@link
   * Zoned#move(byte[], int, int, int, boolean, java.math.BigDecimal)}).
   *
   * @param src the PIC X field's bytes
   */
  public void moveFromAlpha(int off, int len, int scale, boolean signed, byte[] src) {
    Zoned.moveFromAlpha(src, 0, src.length, data, off, len, scale, signed);
  }

  /**
   * Unsigned integer zoned field (PIC 9(n)) as a long.
   *
   * @throws IllegalArgumentException if the field is not all digits or has more than 18 digits
   */
  public long getUnsigned(int off, int len) {
    if (len > 18) {
      throw new IllegalArgumentException("PIC 9(" + len + ") does not fit a long");
    }
    return Zoned.decode(data, off, len, 0, false).longValueExact();
  }

  /**
   * Store into an unsigned integer zoned field (PIC 9(n)), e.g. {@code MOVE 0} or {@code ADD 1}:
   * high-order digits are dropped (999999 + 1 in PIC 9(6) is 000000) and the sign is lost.
   */
  public void putUnsigned(int off, int len, long v) {
    Zoned.encode(data, off, len, 0, false, BigDecimal.valueOf(v));
  }
}
