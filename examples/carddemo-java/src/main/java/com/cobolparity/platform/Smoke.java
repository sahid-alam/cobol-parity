package com.cobolparity.platform;

/**
 * Sandbox smoke check: loads and instantiates a translated program, then (if asked) runs its batch
 * entry with the DD files set as system properties. Any Java exception fails the check.
 *
 * <pre>java -cp ... com.cobolparity.platform.Smoke &lt;fqcn&gt; [run [PARM]]</pre>
 */
public final class Smoke {
  private Smoke() {}

  public static void main(String[] args) throws Exception {
    Class<?> c = Class.forName(args[0]);
    CobolProgram p = (CobolProgram) c.getDeclaredConstructor().newInstance();
    System.out.println("SMOKE: instantiated " + c.getName());
    if (args.length > 1 && args[1].equals("run")) {
      Programs.setBasePackage(c.getPackageName());
      int rc = p.run(args.length > 2 ? new String[] {args[2]} : new String[0]);
      System.out.println("SMOKE: run finished rc=" + rc);
    }
  }
}
