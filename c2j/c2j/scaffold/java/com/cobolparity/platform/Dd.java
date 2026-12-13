package com.cobolparity.platform;

import java.nio.file.Path;

/**
 * DD-name to file resolution (replaces JCL DD statements / ASSIGN TO). Looks up the system property
 * {@code dd.<NAME>}, then the environment variable {@code <NAME>}, then {@code data/<NAME>.txt}.
 */
public final class Dd {
  private Dd() {}

  public static Path path(String ddName) {
    String v = System.getProperty("dd." + ddName);
    if (v == null || v.isEmpty()) {
      v = System.getenv(ddName);
    }
    if (v == null || v.isEmpty()) {
      v = "data/" + ddName + ".txt";
    }
    return Path.of(v);
  }
}
