package com.cobolparity.platform;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A terminal stand-in for CICS: maps print as field lists, input is read as {@code FIELD=value}
 * lines, files are in-memory key-ordered datasets loaded from {@code data/<FILE>.txt} (one fixed
 * record per line; the key is the first {@code cics.keylen.<FILE>} bytes, default 16).
 */
public final class ConsoleCics implements CicsContext {
  private static final Map<String, TreeMap<String, byte[]>> FILES = new LinkedHashMap<>();
  private static final BufferedReader IN =
      new BufferedReader(new InputStreamReader(System.in, StandardCharsets.ISO_8859_1));
  private final byte[] commarea;
  private final String transid;
  private String aid;
  private final Map<String, String> pendingInput;
  private final Map<String, String> browse = new LinkedHashMap<>();

  /** What the program asked for at the end of the task. */
  public String nextTransid;

  public byte[] nextCommarea = new byte[0];
  public String xctlProgram;

  public ConsoleCics(String transid, byte[] commarea) {
    this(transid, commarea, "ENTER", new LinkedHashMap<>());
  }

  public ConsoleCics(String transid, byte[] commarea, String aid, Map<String, String> input) {
    this.transid = transid;
    this.commarea = commarea == null ? new byte[0] : commarea;
    this.aid = aid;
    this.pendingInput = input;
  }

  private static synchronized TreeMap<String, byte[]> file(String name) {
    return FILES.computeIfAbsent(
        name.trim(),
        n -> {
          TreeMap<String, byte[]> m = new TreeMap<>();
          Path p = Dd.path(n);
          int kl = Integer.getInteger("cics.keylen." + n, 16);
          if (Files.exists(p)) {
            try {
              for (String line : Files.readAllLines(p, StandardCharsets.ISO_8859_1)) {
                byte[] b = line.getBytes(StandardCharsets.ISO_8859_1);
                m.put(line.substring(0, Math.min(kl, line.length())), b);
              }
            } catch (IOException e) {
              throw new IllegalStateException(e);
            }
          }
          return m;
        });
  }

  private static String k(byte[] key) {
    return new String(key, StandardCharsets.ISO_8859_1);
  }

  private static void copy(byte[] src, byte[] dst) {
    Arrays.fill(dst, (byte) ' ');
    System.arraycopy(src, 0, dst, 0, Math.min(src.length, dst.length));
  }

  @Override
  public int eibcalen() {
    return commarea.length;
  }

  @Override
  public byte[] commarea() {
    return commarea;
  }

  @Override
  public String eibaid() {
    return aid;
  }

  @Override
  public String transactionId() {
    return transid;
  }

  @Override
  public Map<String, String> receiveMap(String map, String mapset) {
    return pendingInput;
  }

  @Override
  public void sendMap(String map, String mapset, Map<String, String> fields, boolean erase) {
    System.out.println("+-- " + mapset + "/" + map + " --");
    fields.forEach(
        (f, v) -> {
          if (v != null && !v.isBlank()) {
            System.out.println("| " + f + " = " + v.trim());
          }
        });
    System.out.println("+-- type FIELD=value lines, then a key (ENTER, PF3, CLEAR ...)");
  }

  /** Reads the next screen's input: FIELD=value lines, then the attention key. Null at EOF. */
  private static String readInput(Map<String, String> into) {
    try {
      String line;
      while ((line = IN.readLine()) != null) {
        line = line.trim();
        int eq = line.indexOf('=');
        if (eq > 0) {
          into.put(line.substring(0, eq).trim().toUpperCase(), line.substring(eq + 1));
        } else if (!line.isEmpty()) {
          return line.toUpperCase();
        }
      }
    } catch (IOException e) {
      return null;
    }
    return null;
  }

  @Override
  public void sendText(String text) {
    System.out.println(text);
  }

  @Override
  public void returnTo(String transid, byte[] commarea) {
    nextTransid = transid;
    nextCommarea = commarea == null ? new byte[0] : commarea.clone();
  }

  @Override
  public void xctl(String program, byte[] commarea) {
    xctlProgram = program.trim();
    nextCommarea = commarea == null ? new byte[0] : commarea.clone();
  }

  @Override
  public int link(String program, byte[] commarea) {
    ConsoleCics sub = new ConsoleCics(transid, commarea);
    Programs.get(program.trim()).handle(sub);
    if (commarea != null) {
      System.arraycopy(
          sub.nextCommarea, 0, commarea, 0, Math.min(sub.nextCommarea.length, commarea.length));
    }
    return NORMAL;
  }

  @Override
  public int read(String f, byte[] key, byte[] into, boolean update) {
    byte[] r = file(f).get(k(key));
    if (r == null) {
      return NOTFND;
    }
    copy(r, into);
    return NORMAL;
  }

  @Override
  public int write(String f, byte[] key, byte[] from) {
    return file(f).putIfAbsent(k(key), from.clone()) == null ? NORMAL : DUPREC;
  }

  @Override
  public int rewrite(String f, byte[] from) {
    TreeMap<String, byte[]> m = file(f);
    for (String key : m.keySet()) {
      if (k(from).startsWith(key)) {
        m.put(key, from.clone());
        return NORMAL;
      }
    }
    return NOTFND;
  }

  @Override
  public int delete(String f, byte[] key) {
    return file(f).remove(k(key)) == null ? NOTFND : NORMAL;
  }

  @Override
  public int startBrowse(String f, byte[] key) {
    browse.put(f, k(key));
    return file(f).ceilingKey(k(key)) == null ? NOTFND : NORMAL;
  }

  @Override
  public int readNext(String f, byte[] key, byte[] into) {
    String cur = browse.getOrDefault(f, "");
    Map.Entry<String, byte[]> e = file(f).ceilingEntry(cur);
    if (e == null) {
      return ENDFILE;
    }
    copy(e.getValue(), into);
    copy(e.getKey().getBytes(StandardCharsets.ISO_8859_1), key);
    browse.put(f, e.getKey() + "\u0000");
    return NORMAL;
  }

  @Override
  public int readPrev(String f, byte[] key, byte[] into) {
    String cur = browse.getOrDefault(f, "￿");
    Map.Entry<String, byte[]> e = file(f).lowerEntry(cur);
    if (e == null) {
      return ENDFILE;
    }
    copy(e.getValue(), into);
    copy(e.getKey().getBytes(StandardCharsets.ISO_8859_1), key);
    browse.put(f, e.getKey());
    return NORMAL;
  }

  @Override
  public int endBrowse(String f) {
    browse.remove(f);
    return NORMAL;
  }

  @Override
  public String now() {
    return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
  }

  @Override
  public void syncpoint(boolean rollback) {}

  @Override
  public void abend(String code) {
    throw new IllegalStateException("CICS ABEND " + code);
  }

  /** Runs a pseudo-conversation starting at {@code program} until it returns without a TRANSID. */
  public static void converse(String program, Map<String, String> transidToProgram) {
    String prog = program;
    String tran = "TERM";
    byte[] ca = new byte[0];
    String aid = "ENTER";
    Map<String, String> input = new LinkedHashMap<>();
    for (int i = 0; i < 1000 && prog != null; i++) {
      ConsoleCics ctx = new ConsoleCics(tran, ca, aid, input);
      System.out.println("[" + prog + " - " + aid + "]");
      Programs.get(prog).handle(ctx);
      if (ctx.xctlProgram != null) { // same task continues in another program
        prog = ctx.xctlProgram;
        ca = ctx.nextCommarea;
        continue;
      }
      if (ctx.nextTransid == null || ctx.nextTransid.isBlank()) {
        System.out.println("[task ended]");
        return;
      }
      tran = ctx.nextTransid.trim();
      prog = transidToProgram.getOrDefault(tran, prog);
      ca = ctx.nextCommarea;
      input = new LinkedHashMap<>();
      aid = readInput(input);
      if (aid == null) {
        System.out.println("[end of input]");
        return;
      }
    }
  }

  static List<String> fileNames() {
    return List.copyOf(FILES.keySet());
  }
}
