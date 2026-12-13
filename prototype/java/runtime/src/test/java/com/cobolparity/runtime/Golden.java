package com.cobolparity.runtime;

import java.io.IOException;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Access to the GnuCOBOL golden files under {@code src/test/resources/probe} (see regen.sh). */
final class Golden {
  private Golden() {}

  static Path path(String name) {
    URL url = Golden.class.getResource("/probe/" + name);
    if (url == null) {
      throw new IllegalStateException("missing probe resource " + name + "; run probe/regen.sh");
    }
    try {
      return Path.of(url.toURI());
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The file's lines, one char per byte (ISO-8859-1), without the trailing newline. */
  static List<String> lines(String name) throws IOException {
    String text = Files.readString(path(name), StandardCharsets.ISO_8859_1);
    // not Files.readAllLines: that would also split on \r
    return List.of(text.substring(0, text.length() - 1).split("\n", -1));
  }
}
