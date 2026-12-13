package com.cobolparity.platform;

import java.util.Map;

/**
 * What a translated CICS program may ask of the transaction monitor (replaces EXEC CICS). Files are
 * keyed VSAM-style datasets; maps are BMS symbolic maps, as field name to value.
 */
public interface CicsContext {
  /** Response codes, as EXEC CICS RESP gives them (DFHRESP values). */
  int NORMAL = 0;

  int NOTFND = 13;
  int DUPREC = 14;
  int DUPKEY = 15;
  int ENDFILE = 20;
  int INVREQ = 16;
  int LENGERR = 22;
  int MAPFAIL = 36;

  /** EIBCALEN: length of the COMMAREA passed in (0 on first entry). */
  int eibcalen();

  /** DFHCOMMAREA bytes (empty array when eibcalen() == 0). */
  byte[] commarea();

  /** EIBAID: the attention key, e.g. "ENTER", "PF3", "CLEAR". */
  String eibaid();

  /** EIBTRNID: the current transaction id. */
  String transactionId();

  /** RECEIVE MAP: field values the user typed (names as in the symbolic map, without I/O suffix). */
  Map<String, String> receiveMap(String map, String mapset);

  /** SEND MAP: field values to show (names without suffix); erase = ERASE option. */
  void sendMap(String map, String mapset, Map<String, String> fields, boolean erase);

  /** SEND TEXT. */
  void sendText(String text);

  /** RETURN TRANSID(transid) COMMAREA(commarea); transid null for a plain RETURN. */
  void returnTo(String transid, byte[] commarea);

  /** XCTL PROGRAM(program) COMMAREA(commarea). */
  void xctl(String program, byte[] commarea);

  /** LINK PROGRAM(program) COMMAREA(commarea): the callee may update commarea in place. */
  int link(String program, byte[] commarea);

  /** READ FILE(file) RIDFLD(key) INTO(into): returns the RESP code. update = UPDATE option. */
  int read(String file, byte[] key, byte[] into, boolean update);

  /** WRITE FILE(file) RIDFLD(key) FROM(from). */
  int write(String file, byte[] key, byte[] from);

  /** REWRITE FILE(file) FROM(from). */
  int rewrite(String file, byte[] from);

  /** DELETE FILE(file) RIDFLD(key). */
  int delete(String file, byte[] key);

  /** STARTBR FILE(file) RIDFLD(key) (GTEQ). */
  int startBrowse(String file, byte[] key);

  /** READNEXT FILE(file) INTO(into) RIDFLD(key): key is updated with the record's key. */
  int readNext(String file, byte[] key, byte[] into);

  /** READPREV FILE(file) INTO(into) RIDFLD(key). */
  int readPrev(String file, byte[] key, byte[] into);

  /** ENDBR FILE(file). */
  int endBrowse(String file);

  /** ASKTIME/FORMATTIME: current date-time "yyyyMMddHHmmss". */
  String now();

  /** SYNCPOINT / SYNCPOINT ROLLBACK. */
  void syncpoint(boolean rollback);

  /** ABEND ABCODE(code). */
  void abend(String code);
}
