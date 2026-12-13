package com.cobolparity.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Replays files.cbl on LineSeq and IndexedFile and compares with files.golden (GnuCOBOL's output),
 * line by line.
 */
class FilesProbeTest {
  @TempDir Path tmp;

  @Test
  void lineSequentialMatchesGnuCobol() throws IOException {
    List<String> java = new ArrayList<>();
    for (byte[] rec : LineSeq.read(Golden.path("lineseq.txt"), 10)) {
      java.add("LS 00 [" + text(rec) + "]");
    }
    java.add("LS 10");
    List<String> golden =
        Golden.lines("files.golden").stream().filter(l -> l.startsWith("LS ")).toList();
    assertEquals(golden, java);
  }

  @Test
  void rejectsWhatGnuCobolDoesNotReadCleanly() throws IOException {
    Set<String> bad = new LinkedHashSet<>();
    for (String line : Golden.lines("lineseq-bad.golden")) {
      String[] f = line.split(" ");
      if (!f[2].equals("00") && !f[2].equals("10")) {
        bad.add(f[0]);
      }
    }
    assertEquals(4, bad.size());
    for (String file : bad) {
      assertThrows(IllegalArgumentException.class, () -> LineSeq.read(Golden.path(file), 10), file);
    }
  }

  @Test
  void indexedFileMatchesGnuCobol() throws IOException {
    List<String> out = new ArrayList<>();
    IndexedFile ix = new IndexedFile(12, 0, 4, 4, 3);
    for (byte[] rec : LineSeq.read(Golden.path("indexed.txt"), 12)) {
      out.add("W " + ix.write(rec) + " " + text(rec));
    }
    CobRecord area = new CobRecord(12);
    readKey(ix, area, out, "K003");
    readKey(ix, area, out, "K009");
    readKey(ix, area, out, "k002");
    readKey(ix, area, out, "Ké01");
    readAlt(ix, area, out, "AAA");
    readAlt(ix, area, out, "BBB");
    readAlt(ix, area, out, "CCC");
    readAlt(ix, area, out, "ZZZ");
    rewrite(ix, out, "K005QQQnewd1");
    readAlt(ix, area, out, "AAA");
    readAlt(ix, area, out, "QQQ");
    rewrite(ix, out, "K009XXXnope1");
    rewrite(ix, out, "K003AAAupd03");
    readAlt(ix, area, out, "AAA");
    rewrite(ix, out, "K005AAAback1");
    rewrite(ix, out, "K003MMMupd03");
    readAlt(ix, area, out, "AAA");
    readKey(ix, area, out, "K005");

    ByteArrayOutputStream scanned = new ByteArrayOutputStream();
    String status;
    do {
      status = ix.next(area);
      out.add(seq(status, area));
      if (status.equals("00")) {
        scanned.write(area.bytes(), 0, 12);
      }
    } while (status.equals("00"));
    out.add(seq(ix.next(area), area));

    // Unique alternate key (no WITH DUPLICATES).
    IndexedFile ixu = new IndexedFile(8, 0, 4, 4, 3, false);
    for (String rec : List.of("U001AAAa", "U002BBBb", "U003AAAc")) {
      out.add("UW " + rec + " " + ixu.write(bytes(rec)));
    }
    for (String rec : List.of("U002AAAx", "U001AAAy", "U002CCCz")) {
      out.add("URW " + rec + " " + ixu.rewrite(bytes(rec)));
    }
    out.add("UW U003AAAc " + ixu.write(bytes("U003AAAc")));
    CobRecord u = new CobRecord(8);
    out.add("URA BBB " + ixu.readAlt(bytes("BBB"), u));
    out.add("URA AAA " + ixu.readAlt(bytes("AAA"), u) + " " + text(u.bytes()));

    List<String> golden =
        Golden.lines("files.golden").stream().filter(l -> !l.startsWith("LS ")).toList();
    assertEquals(golden, out);

    // writeFixed after the rewrites gives the same records as the sequential scan, no newlines.
    Path fixed = tmp.resolve("ix.out");
    ix.writeFixed(fixed);
    assertArrayEquals(scanned.toByteArray(), Files.readAllBytes(fixed));
    assertFalse(new String(Files.readAllBytes(fixed), StandardCharsets.ISO_8859_1).contains("\n"));
  }

  private static void readKey(IndexedFile ix, CobRecord area, List<String> out, String key) {
    String status = ix.read(bytes(key), area);
    out.add("RK " + key + " " + status + (status.equals("00") ? " " + text(area.bytes()) : ""));
  }

  private static void readAlt(IndexedFile ix, CobRecord area, List<String> out, String key) {
    String status = ix.readAlt(bytes(key), area);
    out.add("RA " + key + " " + status + (status.equals("00") ? " " + text(area.bytes()) : ""));
  }

  private static void rewrite(IndexedFile ix, List<String> out, String rec) {
    out.add("RW " + rec + " " + ix.rewrite(bytes(rec)));
  }

  private static String seq(String status, CobRecord area) {
    return "S " + status + (status.equals("00") ? " " + text(area.bytes()) : "");
  }

  private static byte[] bytes(String s) {
    return s.getBytes(StandardCharsets.ISO_8859_1);
  }

  private static String text(byte[] b) {
    return new String(b, StandardCharsets.ISO_8859_1);
  }
}
