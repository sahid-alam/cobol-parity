package com.cobolparity.runtime;

import java.io.PrintStream;
import java.util.function.IntConsumer;

/**
 * The abend path: CardDemo's {@code CALL 'CEE3ABD' USING ABCODE, TIMING}, as the harness stub
 * ({@code cobol/CEE3ABD.cbl}) implements it, followed by GnuCOBOL's implicit CLOSE at STOP RUN.
 *
 * <p>The whole sequence, as cobc runs it (CONTRACTS fact 11):
 *
 * <ol>
 *   <li>The program itself DISPLAYs {@code ABENDING PROGRAM} (9999-ABEND-PROGRAM); translate that
 *       with {@link Display#line}.
 *   <li>The stub DISPLAYs {@code ABEND } and ABCODE as S9(9) COMP: {@code ABEND +0000000999}.
 *   <li>STOP RUN RETURNING 16: libcob closes every open file, so records written before the abend
 *       stay in the output files, and an I-O indexed file keeps its rewrites (the harness then
 *       unloads it).
 *   <li>The process exits with 16. No END line is printed.
 * </ol>
 *
 * {@link #cee3abd} does steps 2 to 4. Pass every open output: a {@link FixedWriter} directly, an
 * in-out {@link IndexedFile} as {@code () -> file.writeFixed(outPath)}.
 */
public final class Abend {
  /** Exit code of the stub's STOP RUN RETURNING 16, whatever the ABCODE. */
  public static final int RETURN_CODE = 16;

  private Abend() {}

  /**
   * CALL 'CEE3ABD': display the ABEND line, close {@code open} in order, flush stdout and exit the
   * JVM with 16. Never returns. A resource that fails to close is reported on stderr (not compared)
   * and the others are still closed.
   */
  public static void cee3abd(int abcode, AutoCloseable... open) {
    cee3abd(System.out, System::exit, abcode, open);
  }

  /** {@link #cee3abd(int, AutoCloseable...)} with the output and exit injectable, for tests. */
  static void cee3abd(PrintStream out, IntConsumer exit, int abcode, AutoCloseable... open) {
    Display.line(out, "ABEND ", Display.binary(abcode, 4, true));
    for (AutoCloseable resource : open) {
      try {
        resource.close();
      } catch (Exception e) {
        System.err.println("abend: close failed: " + e);
      }
    }
    out.flush();
    exit.accept(RETURN_CODE);
  }
}
