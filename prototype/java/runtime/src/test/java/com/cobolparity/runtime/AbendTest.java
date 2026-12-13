package com.cobolparity.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The abend sequence of CONTRACTS fact 11: ABEND line, implicit CLOSE, exit 16. */
class AbendTest {
  @TempDir Path tmp;

  @Test
  void displaysClosesInOrderThenExits() {
    ByteArrayOutputStream sink = new ByteArrayOutputStream();
    List<String> events = new ArrayList<>();
    Abend.cee3abd(
        new PrintStream(sink, false, StandardCharsets.UTF_8),
        code -> events.add("exit " + code),
        999,
        () -> events.add("close 1"),
        () -> {
          throw new IOException("disk full");
        },
        () -> events.add("close 3"));
    assertEquals("ABEND +0000000999\n", sink.toString(StandardCharsets.ISO_8859_1));
    assertEquals(List.of("close 1", "close 3", "exit 16"), events);
  }

  /** In a real JVM: buffered records survive System.exit, like libcob's implicit CLOSE. */
  @Test
  void subprocessKeepsOutputAndReturns16() throws Exception {
    Path transact = tmp.resolve("transact.out");
    Path acct = tmp.resolve("acct.out");
    Path java = Path.of(System.getProperty("java.home"), "bin", "java");
    Process p =
        new ProcessBuilder(
                java.toString(),
                "-cp",
                System.getProperty("java.class.path"),
                AbendMain.class.getName(),
                transact.toString(),
                acct.toString())
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start();
    String stdout = new String(p.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1);
    assertEquals(16, p.waitFor());
    assertEquals("ABENDING PROGRAM\nABEND +0000000999\n", stdout);
    assertEquals(3 * 350, Files.size(transact));
    assertArrayEquals("A1x!B1y_".getBytes(StandardCharsets.ISO_8859_1), Files.readAllBytes(acct));
  }

  /** A translated program that writes 3 records, rewrites one account, then abends. */
  static final class AbendMain {
    private AbendMain() {}

    public static void main(String[] args) throws IOException {
      FixedWriter transact = new FixedWriter(Path.of(args[0]), 350);
      for (int i = 0; i < 3; i++) {
        transact.write(new CobRecord(350));
      }
      IndexedFile acct = new IndexedFile(4, 0, 2);
      acct.write("B1y_".getBytes(StandardCharsets.ISO_8859_1));
      acct.write("A1x_".getBytes(StandardCharsets.ISO_8859_1));
      acct.rewrite("A1x!".getBytes(StandardCharsets.ISO_8859_1));
      Path acctOut = Path.of(args[1]);
      Display.line("ABENDING PROGRAM");
      Abend.cee3abd(999, transact, () -> acct.writeFixed(acctOut));
    }
  }
}
