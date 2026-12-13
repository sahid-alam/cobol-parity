package com.cobolparity.app;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.cobolparity.app.Cbact04c.Field;
import com.cobolparity.runtime.CobRecord;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for the pieces factored out of the CBACT04C translation. The program as a whole is
 * proved by the differential run against GnuCOBOL ({@code parity verify CBACT04C}).
 */
class Cbact04cTest {

  @Test
  void ioStatus04NumericStatus() {
    assertEquals("0023", Cbact04c.ioStatus04("23"));
    assertEquals("0035", Cbact04c.ioStatus04("35"));
  }

  @Test
  void ioStatus04NonNumericOrNineStatus() {
    assertEquals("9001", Cbact04c.ioStatus04("9\u0001")); // second byte moved via a binary halfword
    assertEquals("9255", Cbact04c.ioStatus04("9ÿ"));
    assertEquals("9048", Cbact04c.ioStatus04("90")); // '0' is byte 48
    assertEquals("A066", Cbact04c.ioStatus04("AB"));
  }

  @Test
  void storeTruncatesAndDropsHighOrderDigits() {
    CobRecord rec = new CobRecord(11);
    Field f = Field.zoned(rec, 0, 11, 2, true);
    f.store(new BigDecimal("-24.6858"));
    assertEquals("0000000246x", f.text());
    f.store(new BigDecimal("8333324999.9166"));
    assertEquals("33332499991", f.text());
    f.store(new BigDecimal("-1000000000.00")); // sign taken before high-order truncation
    assertEquals("0000000000p", f.text());
  }

  @Test
  void moveZonedKeepsNegativeZeroWhereStoreLosesIt() {
    CobRecord rec = new CobRecord(22);
    Field src = Field.zoned(rec, 0, 11, 2, true);
    Field dst = Field.zoned(rec, 11, 11, 2, true);
    src.store(new BigDecimal("-1000000000.00"));
    dst.moveZoned(src);
    assertEquals("0000000000p", dst.text());
    dst.store(src.value());
    assertEquals("00000000000", dst.text());
  }

  @Test
  void literalAndAlphaMoves() {
    CobRecord rec = new CobRecord(10);
    Field cat = Field.zoned(rec, 0, 4, 0, false);
    Field src = Field.alpha(rec, 4, 6);
    cat.moveLiteral("05");
    src.moveAlpha("Sys");
    assertEquals(
        "0005Sys   ", new String(rec.bytes(), java.nio.charset.StandardCharsets.ISO_8859_1));
  }

  @Test
  void stringLeavesTheTailUntouched() {
    CobRecord rec = new CobRecord(8);
    Field desc = Field.alpha(rec, 0, 8);
    desc.string("ab", "cd");
    assertEquals("abcd\0\0\0\0", desc.text());
  }
}
