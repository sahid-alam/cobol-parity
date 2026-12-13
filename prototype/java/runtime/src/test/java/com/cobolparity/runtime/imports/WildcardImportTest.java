package com.cobolparity.runtime.imports;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.cobolparity.runtime.*;
import org.junit.jupiter.api.Test;

/** Translated programs may import the runtime with a wildcard; no name may clash with java.lang. */
class WildcardImportTest {
  @Test
  void compilesAndRunsWithWildcardImport() {
    CobRecord r = new CobRecord(4);
    r.putUnsigned(0, 4, 42);
    assertEquals("0042", r.getAlpha(0, 4));
  }
}
