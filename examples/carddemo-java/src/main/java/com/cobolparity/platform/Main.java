package com.cobolparity.platform;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Entry point of the converted application.
 *
 * <pre>
 *   java -jar app.jar list                    programs and jobs
 *   java -jar app.jar run  PROGRAM [PARM]     run one batch program (DDs from -Ddd.NAME=path or env)
 *   java -jar app.jar job  JOBNAME            run a JCL job's steps in order (DSN -> data/DSN.txt)
 *   java -jar app.jar cics PROGRAM            run a CICS program on the console
 * </pre>
 */
public final class Main {
  private static final java.util.Set<String> UTILITIES =
      java.util.Set.of(
          "IEFBR14", "IDCAMS", "SORT", "ICETOOL", "IEBGENER", "IEBCOPY", "DFSRRC00", "IKJEFT01",
          "IKJEFT1B", "DSNUTILB", "FTP", "TXT2PDF", "IGYCRCTL", "HEWL", "ASMA90", "DSNHPC");

  private Main() {}

  public static void main(String[] args) throws IOException {
    String manifest = resource("/c2j/manifest.txt");
    Map<String, String> meta = new LinkedHashMap<>();
    List<String[]> programs = new ArrayList<>();
    Map<String, List<String[]>> jobs = new LinkedHashMap<>();
    Map<String, String> transids = new LinkedHashMap<>();
    for (String line : manifest.split("\n")) {
      String[] f = line.split("\t", -1);
      switch (f[0]) {
        case "meta" -> meta.put(f[1], f[2]);
        case "program" -> programs.add(f);
        case "step" -> jobs.computeIfAbsent(f[1], j -> new ArrayList<>()).add(f);
        case "transid" -> transids.put(f[1], f[2]);
        default -> {}
      }
    }
    Programs.setBasePackage(meta.getOrDefault("package", "com.cobolparity.app.programs"));
    String cmd = args.length == 0 ? "list" : args[0];
    switch (cmd) {
      case "list" -> {
        System.out.println("Programs (" + programs.size() + "):");
        for (String[] p : programs) {
          System.out.printf("  %-10s %-8s %s%n", p[1], p[2], p[3]);
        }
        System.out.println("Jobs (" + jobs.size() + "):");
        jobs.forEach(
            (j, steps) ->
                System.out.printf(
                    "  %-10s %s%n",
                    j,
                    String.join(" -> ", steps.stream().map(s -> s[3]).toList())));
      }
      case "run" -> {
        need(args, 2);
        String[] rest = Arrays.copyOfRange(args, 2, args.length);
        System.exit(Programs.get(args[1]).run(rest));
      }
      case "job" -> {
        need(args, 2);
        List<String[]> steps = jobs.get(args[1].toUpperCase());
        if (steps == null) {
          System.err.println("no such job: " + args[1]);
          System.exit(2);
        }
        int maxRc = 0;
        for (String[] s : steps) {
          // step \t JOB \t STEP \t PGM \t PARM \t DD=DSN;DD=DSN \t DD=base64(cards);...
          System.getProperties().stringPropertyNames().stream()
              .filter(k -> k.startsWith("dd."))
              .toList()
              .forEach(System::clearProperty);
          Map<String, java.nio.file.Path> dds = new LinkedHashMap<>();
          for (String dd : s[5].split(";")) {
            int eq = dd.indexOf('=');
            if (eq > 0) {
              String path = "data/" + dd.substring(eq + 1) + ".txt";
              System.setProperty("dd." + dd.substring(0, eq), path);
              dds.put(dd.substring(0, eq), java.nio.file.Path.of(path));
            }
          }
          Map<String, String> inline = new LinkedHashMap<>();
          if (s.length > 6) {
            for (String kv : s[6].split(";")) {
              int eq = kv.indexOf('=');
              if (eq > 0) {
                inline.put(
                    kv.substring(0, eq),
                    new String(
                        java.util.Base64.getDecoder().decode(kv.substring(eq + 1)),
                        StandardCharsets.UTF_8));
              }
            }
          }
          System.out.println("== " + args[1] + " step " + s[2] + " : " + s[3]);
          if (Utilities.handles(s[3])) {
            int urc = Utilities.run(s[3], dds, inline);
            System.out.println("== step " + s[2] + " rc=" + urc);
            maxRc = Math.max(maxRc, urc);
            if (urc >= 8) {
              break;
            }
            continue;
          }
          if (UTILITIES.contains(s[3]) || s[3].startsWith("PROC=")) {
            System.out.println("   system utility step: not part of the converted code, skipped");
            continue;
          }
          // ACCEPT reads the step's SYSIN (inline DD * cards); no SYSIN means end-of-file at once
          System.setIn(
              new java.io.ByteArrayInputStream(
                  inline.getOrDefault("SYSIN", "").getBytes(StandardCharsets.ISO_8859_1)));
          int rc;
          try {
            rc = Programs.get(s[3]).run(s[4].isEmpty() ? new String[0] : new String[] {s[4]});
          } catch (IllegalStateException e) {
            System.out.println("   skipped: " + e.getMessage());
            continue;
          }
          System.out.println("== step " + s[2] + " rc=" + rc);
          maxRc = Math.max(maxRc, rc);
          if (rc >= 8) {
            break;
          }
        }
        System.exit(maxRc);
      }
      case "cics" -> {
        need(args, 2);
        ConsoleCics.converse(args[1], transids);
      }
      default -> {
        System.err.println("usage: list | run PROGRAM [PARM] | job JOB | cics PROGRAM");
        System.exit(2);
      }
    }
  }

  private static void need(String[] args, int n) {
    if (args.length < n) {
      System.err.println("usage: list | run PROGRAM [PARM] | job JOB | cics PROGRAM");
      System.exit(2);
    }
  }

  private static String resource(String name) throws IOException {
    try (InputStream in = Main.class.getResourceAsStream(name)) {
      return in == null ? "" : new String(in.readAllBytes(), StandardCharsets.UTF_8);
    }
  }
}
