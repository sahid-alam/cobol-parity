package com.cobolparity.platform;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The z/OS utilities CardDemo-style JCL relies on, over the c2j data layout (one record per line):
 * IEFBR14, IDCAMS (DELETE, DEFINE, REPRO, SET), and SORT (SORT/MERGE FIELDS, INCLUDE/OMIT COND,
 * OUTREC/INREC FIELDS, SYMNAMES).
 */
public final class Utilities {
  private Utilities() {}

  public static boolean handles(String pgm) {
    return switch (pgm) {
      case "IEFBR14", "IDCAMS", "SORT", "ICEMAN", "DFSORT", "SYNCSORT", "IEBGENER" -> true;
      default -> false;
    };
  }

  /** Runs a utility step. dds: DD name -> file; inline: DD name -> control cards. */
  public static int run(String pgm, Map<String, Path> dds, Map<String, String> inline)
      throws IOException {
    return switch (pgm) {
      case "IEFBR14" -> {
        for (Path p : dds.values()) {
          if (!Files.exists(p)) {
            Files.createDirectories(p.toAbsolutePath().getParent());
            Files.createFile(p);
          }
        }
        yield 0;
      }
      case "IDCAMS" -> idcams(dds, inline.getOrDefault("SYSIN", ""));
      case "IEBGENER" -> copy(dds.get("SYSUT1"), dds.get("SYSUT2"));
      default -> sort(dds, inline.getOrDefault("SYSIN", ""), inline.getOrDefault("SYMNAMES", ""));
    };
  }

  private static List<String> read(Path p) throws IOException {
    return p != null && Files.exists(p)
        ? new ArrayList<>(Files.readAllLines(p, StandardCharsets.ISO_8859_1))
        : new ArrayList<>();
  }

  private static void write(Path p, List<String> lines) throws IOException {
    Files.createDirectories(p.toAbsolutePath().getParent());
    Files.write(p, lines, StandardCharsets.ISO_8859_1);
  }

  private static int copy(Path in, Path out) throws IOException {
    if (in == null || out == null || !Files.exists(in)) {
      System.out.println("   utility: input missing, nothing copied");
      return 12;
    }
    write(out, read(in));
    return 0;
  }

  private static Path dsn(String name) {
    return Path.of("data/" + name.toUpperCase() + ".txt");
  }

  private static String joined(String cards) {
    StringBuilder sb = new StringBuilder();
    for (String line : cards.split("\n")) {
      String l = line.strip();
      if (l.startsWith("/*") || l.startsWith("*")) {
        continue;
      }
      sb.append(l.endsWith("-") ? l.substring(0, l.length() - 1) : l).append(l.endsWith("-") ? " " : "\n");
    }
    return sb.toString();
  }

  static int idcams(Map<String, Path> dds, String sysin) throws IOException {
    int maxcc = 0;
    for (String cmd : joined(sysin).split("\n")) {
      String c = cmd.trim().toUpperCase();
      if (c.isEmpty()) {
        continue;
      }
      Matcher m;
      if (c.startsWith("REPRO")) {
        Path in = arg(c, "INFILE") != null ? dds.get(arg(c, "INFILE")) : dsnArg(c, "INDATASET", "IDS");
        Path out = arg(c, "OUTFILE") != null ? dds.get(arg(c, "OUTFILE")) : dsnArg(c, "OUTDATASET", "ODS");
        int rc = copy(in, out);
        System.out.println("   IDCAMS REPRO -> rc " + rc);
        maxcc = Math.max(maxcc, rc);
      } else if ((m = Pattern.compile("^DELETE\\s+([A-Z0-9.$#@]+)").matcher(c)).find()) {
        Files.deleteIfExists(dsn(m.group(1)));
        System.out.println("   IDCAMS DELETE " + m.group(1));
      } else if ((m = Pattern.compile("DEFINE\\s+\\w+\\s*\\(\\s*NAME\\(([A-Z0-9.$#@]+)\\)").matcher(c)).find()) {
        Path p = dsn(m.group(1));
        if (!Files.exists(p)) {
          write(p, List.of());
        }
        System.out.println("   IDCAMS DEFINE " + m.group(1));
      } else if (c.startsWith("SET")) {
        maxcc = 0;
      } else {
        System.out.println("   IDCAMS (ignored): " + c);
      }
    }
    return maxcc;
  }

  private static String arg(String c, String key) {
    Matcher m = Pattern.compile("\\b" + key + "\\(\\s*([A-Z0-9.$#@]+)\\s*\\)").matcher(c);
    return m.find() ? m.group(1) : null;
  }

  private static Path dsnArg(String c, String k1, String k2) {
    String v = arg(c, k1);
    if (v == null) {
      v = arg(c, k2);
    }
    return v == null ? null : dsn(v);
  }

  // ------------------------------------------------------------------ SORT

  record Key(int start, int len, String fmt, boolean asc) {}

  static int sort(Map<String, Path> dds, String sysin, String symnames) throws IOException {
    Map<String, String> sym = new LinkedHashMap<>();
    for (String line : symnames.split("\n")) {
      String l = line.replaceAll("\\s+//.*$", "").trim();
      int comma = l.indexOf(',');
      if (comma > 0) {
        sym.put(l.substring(0, comma).trim().toUpperCase(), l.substring(comma + 1).trim());
      }
    }
    String cards = joined(sysin).replace("\n", " ").toUpperCase();
    for (Map.Entry<String, String> e : sym.entrySet()) { // symbol substitution, longest first
      cards = cards.replaceAll("\\b" + Pattern.quote(e.getKey()) + "\\b", Matcher.quoteReplacement(e.getValue()));
    }
    List<String> recs = new ArrayList<>();
    for (String dd : dds.keySet()) {
      if (dd.startsWith("SORTIN")) {
        recs.addAll(read(dds.get(dd)));
      }
    }
    Path out = dds.getOrDefault("SORTOUT", dds.get("SORTOF01"));
    if (out == null) {
      System.out.println("   SORT: no SORTOUT");
      return 16;
    }
    String cond = group(cards, "(INCLUDE|OMIT)\\s+COND=\\(");
    if (cond != null) {
      boolean omit = cards.contains("OMIT COND");
      Predicate<String> p = condition(cond);
      recs.removeIf(r -> omit == p.test(r));
    }
    String fields = group(cards, "(?:SORT|MERGE)\\s+FIELDS=\\(");
    if (fields != null && !fields.equals("COPY")) {
      List<Key> keys = new ArrayList<>();
      String[] f = fields.split(",");
      int i = 0;
      while (i < f.length) {
        int start = Integer.parseInt(f[i].trim());
        int len = Integer.parseInt(f[i + 1].trim());
        boolean short3 = f[i + 2].trim().matches("[AD]"); // (start,len,A) with FORMAT=CH
        String fmt = short3 ? "CH" : f[i + 2].trim();
        String dir = short3 ? f[i + 2].trim() : f[i + 3].trim();
        keys.add(new Key(start, len, fmt, dir.equals("A")));
        i += short3 ? 3 : 4;
      }
      Comparator<String> cmp = (a, b) -> 0;
      for (Key k : keys) {
        Comparator<String> one = Comparator.comparing(r -> field(r, k.start(), k.len()));
        cmp = cmp.thenComparing(k.asc() ? one : one.reversed());
      }
      recs.sort(cmp);
    }
    String outrec = group(cards, "(?:OUTREC|INREC)\\s+FIELDS=\\(");
    if (outrec != null) {
      List<String> mapped = new ArrayList<>();
      for (String r : recs) {
        StringBuilder sb = new StringBuilder();
        for (String part : outrec.split(",(?=\\s*\\d+:)")) {
          String[] pc = part.split(":");
          int pos = Integer.parseInt(pc[0].trim());
          String[] sl = pc[1].split(",");
          while (sb.length() < pos - 1) {
            sb.append(' ');
          }
          sb.append(field(r, Integer.parseInt(sl[0].trim()), Integer.parseInt(sl[1].trim())));
        }
        mapped.add(sb.toString());
      }
      recs = mapped;
    }
    write(out, recs);
    System.out.println("   SORT: " + recs.size() + " records -> " + out.getFileName());
    return 0;
  }

  private static String field(String r, int start, int len) {
    int s = Math.min(start - 1, r.length());
    String v = r.substring(s, Math.min(s + len, r.length()));
    return v + " ".repeat(len - v.length());
  }

  /** Text inside the balanced parentheses that follow the regex match. */
  private static String group(String s, String regex) {
    Matcher m = Pattern.compile(regex).matcher(s);
    if (!m.find()) {
      return null;
    }
    int depth = 1;
    int i = m.end();
    for (int j = i; j < s.length(); j++) {
      if (s.charAt(j) == '(') {
        depth++;
      } else if (s.charAt(j) == ')' && --depth == 0) {
        return s.substring(i, j);
      }
    }
    return s.substring(i);
  }

  /** INCLUDE COND: (start,len,fmt,op,value) terms joined by AND / OR, left to right. */
  static Predicate<String> condition(String cond) {
    Matcher m =
        Pattern.compile("(\\d+),(\\d+),(\\w+),(EQ|NE|GT|GE|LT|LE),(C'[^']*'|X'[^']*'|[+-]?\\d+|\\d+,\\d+,\\w+)(?:,(AND|OR))?")
            .matcher(cond.replace(" ", ""));
    Predicate<String> acc = null;
    String join = null;
    while (m.find()) {
      int start = Integer.parseInt(m.group(1));
      int len = Integer.parseInt(m.group(2));
      String op = m.group(4);
      String v = m.group(5);
      Predicate<String> term =
          r -> {
            String a = field(r, start, len);
            String b;
            if (v.startsWith("C'")) {
              b = v.substring(2, v.length() - 1);
            } else if (v.matches("\\d+,\\d+,\\w+")) {
              String[] o = v.split(",");
              b = field(r, Integer.parseInt(o[0]), Integer.parseInt(o[1]));
            } else {
              b = v;
            }
            int c = a.compareTo(b + " ".repeat(Math.max(0, a.length() - b.length())));
            return switch (op) {
              case "EQ" -> c == 0;
              case "NE" -> c != 0;
              case "GT" -> c > 0;
              case "GE" -> c >= 0;
              case "LT" -> c < 0;
              default -> c <= 0;
            };
          };
      acc = acc == null ? term : "OR".equals(join) ? acc.or(term) : acc.and(term);
      join = m.group(6);
    }
    return acc == null ? r -> true : acc;
  }
}
