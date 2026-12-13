package com.cobolparity.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Edge cases of CobRecord, Str, LineSeq, FixedWriter and IndexedFile. */
class RecordsAndFilesTest {
  @TempDir Path tmp;

  private static byte[] b(String s) {
    return s.getBytes(StandardCharsets.ISO_8859_1);
  }

  private static String s(byte[] b) {
    return new String(b, StandardCharsets.ISO_8859_1);
  }

  private Path file(String content) throws IOException {
    Path p = Files.createTempFile(tmp, "in", ".txt");
    Files.write(p, b(content));
    return p;
  }

  @Test
  void recordStartsAsLowValuesWithTypedFields() {
    CobRecord r = new CobRecord(20);
    assertArrayEquals(new byte[20], r.bytes());
    r.putAlpha(0, 5, "AB");
    r.putZoned(5, 6, 2, true, new BigDecimal("-12.345"));
    r.putZoned(11, 3, 1, true, new BigDecimal("1.25"), true);
    r.putUnsigned(14, 4, 12345);
    assertEquals("AB   00123t013" + "2345", s(r.get(0, 18)));
    assertEquals("AB   ", r.getAlpha(0, 5));
    assertEquals(new BigDecimal("-12.34"), r.getZoned(5, 6, 2, true));
    assertEquals(2345, r.getUnsigned(14, 4));
    assertEquals(0, r.bytes()[19]);
    assertThrows(IllegalArgumentException.class, () -> r.getUnsigned(0, 19));
  }

  @Test
  void zonedMoveKeepsNegativeZeroWhereDecodeEncodeLosesIt() {
    CobRecord src = new CobRecord(11);
    src.putAlpha(0, 11, "0000000000p"); // -1000000000.00 after high-order truncation
    CobRecord viaMove = new CobRecord(11);
    viaMove.moveZoned(0, 11, 2, true, src, 0, 11, 2, true);
    assertEquals("0000000000p", viaMove.getAlpha(0, 11)); // GnuCOBOL MOVE (misc probe MZ8)
    CobRecord viaValue = new CobRecord(11);
    viaValue.putZoned(0, 11, 2, true, src.getZoned(0, 11, 2, true));
    assertEquals("00000000000", viaValue.getAlpha(0, 11)); // the value alone has no sign
  }

  @Test
  void putAlphaBytesAndLength() {
    CobRecord r = new CobRecord(6);
    assertEquals(6, r.length());
    r.putAlpha(1, 4, new byte[] {0, (byte) 0xE9});
    assertArrayEquals(new byte[] {0, 0, (byte) 0xE9, ' ', ' ', 0}, r.bytes());
  }

  @Test
  void displayLineWritesRawBytesAndOneNewline() {
    ByteArrayOutputStream sink = new ByteArrayOutputStream();
    PrintStream out = new PrintStream(sink, false, StandardCharsets.UTF_8);
    CobRecord group = new CobRecord(2);
    group.bytes()[1] = (byte) 0xE9;
    Display.line(out, "A:", group, new byte[] {'z'});
    Display.line(out);
    assertArrayEquals(new byte[] {'A', ':', 0, (byte) 0xE9, 'z', '\n', '\n'}, sink.toByteArray());

    PrintStream saved = System.out;
    ByteArrayOutputStream stdout = new ByteArrayOutputStream();
    try {
      System.setOut(new PrintStream(stdout, false, StandardCharsets.UTF_8));
      Display.line("END OF EXECUTION OF PROGRAM CBACT04C");
    } finally {
      System.setOut(saved);
    }
    assertEquals("END OF EXECUTION OF PROGRAM CBACT04C\n", s(stdout.toByteArray()));
  }

  @Test
  void groupMovePadsAndTruncates() {
    CobRecord r = new CobRecord(6);
    r.copyFrom(b("abc"));
    assertEquals("abc   ", s(r.copyOut()));
    r.copyFrom(b("abcdefgh"));
    assertEquals("abcdef", s(r.copyOut()));
    CobRecord other = new CobRecord(6);
    other.copyFrom(r);
    assertArrayEquals(r.bytes(), other.bytes());
    r.fill((byte) ' ');
    assertEquals("      ", s(r.bytes()));
  }

  @Test
  void stringLeavesTailUntouchedAndReportsOverflow() {
    CobRecord r = new CobRecord(10);
    assertFalse(Str.delimitedBySize(r, 2, 6, "AB", "CD"));
    assertArrayEquals(new byte[] {0, 0, 'A', 'B', 'C', 'D', 0, 0, 0, 0}, r.bytes());
    assertFalse(Str.delimitedBySize(r, 2, 6, "ABCDEF"));
    assertTrue(Str.delimitedBySize(r, 2, 6, "ABCDE", "FG"));
    assertEquals("ABCDEF", r.getAlpha(2, 6));
    assertEquals(0, r.bytes()[8]);
  }

  @Test
  void lineSeqEdgeCases() throws IOException {
    assertEquals(List.of(), LineSeq.read(file(""), 4));
    List<byte[]> one = LineSeq.read(file("\n"), 4);
    assertEquals(1, one.size());
    assertEquals("    ", s(one.get(0)));
    List<byte[]> recs = LineSeq.read(file("ab\r\nabcd\nx"), 4);
    assertEquals(
        List.of("ab  ", "abcd", "x   "), recs.stream().map(RecordsAndFilesTest::s).toList());
    assertThrows(IllegalArgumentException.class, () -> LineSeq.read(file("abcde\n"), 4));
    assertThrows(IllegalArgumentException.class, () -> LineSeq.read(file("abcd"), 4));
    assertThrows(IllegalArgumentException.class, () -> LineSeq.read(file("a\0b\n"), 4));
    assertThrows(IllegalArgumentException.class, () -> LineSeq.read(file("ab\r"), 4));
  }

  @Test
  void fixedWriterWritesRecordsBackToBack() throws IOException {
    Path out = tmp.resolve("f.out");
    try (FixedWriter w = new FixedWriter(out, 3)) {
      w.write(b("abc"));
      CobRecord r = new CobRecord(3);
      w.write(r);
      assertThrows(IllegalArgumentException.class, () -> w.write(b("ab")));
    }
    assertArrayEquals(new byte[] {'a', 'b', 'c', 0, 0, 0}, Files.readAllBytes(out));
  }

  @Test
  void emptyIndexedFile() throws IOException {
    IndexedFile ix = IndexedFile.load(file(""), 5, 0, 2);
    CobRecord area = new CobRecord(5);
    assertEquals(0, ix.size());
    assertEquals("23", ix.read(b("AA"), area));
    assertEquals("10", ix.next(area));
    assertEquals("46", ix.next(area));
    assertThrows(IllegalStateException.class, () -> ix.readAlt(b("x"), area));
    Path out = tmp.resolve("empty.out");
    ix.writeFixed(out);
    assertEquals(0, Files.size(out));
  }

  @Test
  void indexedFileReadsRewritesAndUnloadsInKeyOrder() throws IOException {
    IndexedFile ix = IndexedFile.load(file("B1x11\nA2x22\nC3y33\nD4x44\n"), 5, 0, 2, 2, 1);
    CobRecord area = new CobRecord(5);
    area.copyFrom(b("-----"));
    assertEquals("23", ix.read(b("ZZ"), area));
    assertEquals("-----", s(area.bytes())); // unchanged on 23
    assertEquals("00", ix.read(b("C3"), area));
    assertEquals("C3y33", s(area.bytes()));
    assertEquals("00", ix.readAlt(b("x"), area));
    assertEquals("B1x11", s(area.bytes())); // first duplicate in insertion order, not key order
    assertEquals("23", ix.readAlt(b("q"), area));
    assertEquals("00", ix.rewrite(b("B1z99")));
    assertEquals("00", ix.readAlt(b("x"), area));
    assertEquals("A2x22", s(area.bytes()));
    assertEquals("21", ix.rewrite(b("E5x55")));
    area.copyFrom(b("A2x2!"));
    assertEquals("00", ix.rewrite(area));
    Path out = tmp.resolve("ix.out");
    ix.writeFixed(out);
    assertEquals("A2x2!B1z99C3y33D4x44", s(Files.readAllBytes(out)));
    assertThrows(IllegalArgumentException.class, () -> ix.read(b("A"), area));
    assertThrows(IllegalArgumentException.class, () -> ix.rewrite(b("A2")));
  }

  @Test
  void sequentialReadSeesRewritesDuringTheScan() throws IOException {
    IndexedFile ix = IndexedFile.load(file("A1\nB1\nC1\n"), 2, 0, 1);
    CobRecord area = new CobRecord(2);
    assertEquals("00", ix.next(area));
    assertEquals("00", ix.rewrite(b("B2")));
    assertEquals("00", ix.next(area));
    assertEquals("B2", s(area.bytes()));
    assertEquals("00", ix.next(area));
    assertEquals("10", ix.next(area));
  }

  @Test
  void loadRejectsDuplicatePrimaryKeysAndBadKeyLayout() throws IOException {
    Path dup = file("A1\nA2\n");
    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> IndexedFile.load(dup, 2, 0, 1));
    assertTrue(e.getMessage().contains("record 2"), e.getMessage());
    Path dupAlt = file("A1x\nB2x\n");
    assertEquals(2, IndexedFile.load(dupAlt, 3, 0, 2, 2, 1).size()); // WITH DUPLICATES
    assertThrows(
        IllegalArgumentException.class, () -> IndexedFile.load(dupAlt, 3, 0, 2, 2, 1, false));
    assertThrows(IllegalArgumentException.class, () -> new IndexedFile(4, 2, 3));
    assertThrows(IllegalArgumentException.class, () -> new IndexedFile(4, 0, 2, 3, 2));
  }
}
