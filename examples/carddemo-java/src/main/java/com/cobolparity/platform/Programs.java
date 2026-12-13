package com.cobolparity.platform;

import com.cobolparity.runtime.CobRecord;
import java.util.Locale;

/** Program registry: resolves a COBOL program name to its translated class by naming convention. */
public final class Programs {
  private static volatile String basePackage = "com.cobolparity.app.programs";

  private Programs() {}

  public static void setBasePackage(String pkg) {
    basePackage = pkg;
  }

  /** Java class name for a COBOL program id: CBACT04C -> Cbact04c, CO-SGN00C -> CoSgn00c. */
  public static String className(String programId) {
    StringBuilder sb = new StringBuilder();
    for (String part : programId.trim().toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
      if (!part.isEmpty()) {
        sb.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
      }
    }
    if (sb.length() == 0 || !Character.isLetter(sb.charAt(0))) {
      sb.insert(0, 'P');
    }
    return sb.toString();
  }

  /** A fresh instance of the named program. */
  public static CobolProgram get(String programId) {
    String name = basePackage + "." + className(programId);
    try {
      return (CobolProgram) Class.forName(name).getDeclaredConstructor().newInstance();
    } catch (ReflectiveOperationException e) {
      throw new IllegalStateException("program not found: " + programId + " (" + name + ")", e);
    }
  }

  /** CALL 'programId' USING args (dynamic or static CALL). */
  public static int call(String programId, CobRecord... using) {
    return get(programId).call(using);
  }
}
