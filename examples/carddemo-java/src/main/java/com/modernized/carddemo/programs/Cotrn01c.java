package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Cotrn01c implements CobolProgram {

    // ---- constants (WORKING-STORAGE VALUE clauses) ----
    private static final String WS_PGMNAME = "COTRN01C";
    private static final String WS_TRANID = "CT01";
    private static final String WS_TRANSACT_FILE = "TRANSACT";
    private static final String CCDA_TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String CCDA_TITLE02 = "              CardDemo                  ";
    private static final String CCDA_MSG_INVALID_KEY =
            "Invalid key pressed. Please see below...         ";

    // ---- CARDDEMO-COMMAREA layout (218 bytes incl. CDEMO-CT01-INFO) ----
    private static final int CA_LEN = 218;
    private static final int CA_FROM_TRANID = 0;     // X(4)
    private static final int CA_FROM_PROGRAM = 4;    // X(8)
    private static final int CA_TO_TRANID = 12;      // X(4)
    private static final int CA_TO_PROGRAM = 16;     // X(8)
    private static final int CA_PGM_CONTEXT = 33;    // 9(1)
    private static final int CA_TRN_SELECTED = 202;  // X(16)

    // ---- TRAN-RECORD layout (350 bytes) ----
    private static final int TR_LEN = 350;
    private static final int TR_ID = 0;
    private static final int TR_TYPE_CD = 16;
    private static final int TR_CAT_CD = 18;
    private static final int TR_SOURCE = 22;
    private static final int TR_DESC = 32;
    private static final int TR_AMT = 132;
    private static final int TR_MERCHANT_ID = 143;
    private static final int TR_MERCHANT_NAME = 152;
    private static final int TR_MERCHANT_CITY = 202;
    private static final int TR_MERCHANT_ZIP = 252;
    private static final int TR_CARD_NUM = 262;
    private static final int TR_ORIG_TS = 278;
    private static final int TR_PROC_TS = 304;

    // ---- COTRN1AI / COTRN1AO map buffer layout ----
    private static final String[] MAP_NAMES = {
        "TRNNAME", "TITLE01", "CURDATE", "PGMNAME", "TITLE02", "CURTIME",
        "TRNIDIN", "TRNID", "CARDNUM", "TTYPCD", "TCATCD", "TRNSRC", "TDESC",
        "TRNAMT", "TORIGDT", "TPROCDT", "MID", "MNAME", "MCITY", "MZIP", "ERRMSG"
    };
    private static final int[] MAP_LENS = {
        4, 40, 8, 8, 40, 8,
        16, 16, 16, 2, 4, 10, 60,
        12, 10, 10, 9, 30, 25, 10, 78
    };
    private static final int[] MAP_BASE = new int[MAP_NAMES.length];
    private static final int MAP_LEN;
    static {
        int p = 12;
        for (int i = 0; i < MAP_NAMES.length; i++) {
            MAP_BASE[i] = p;
            p += 7 + MAP_LENS[i];
        }
        MAP_LEN = p;
    }

    // ---- working storage ----
    private CobRecord commarea;
    private CobRecord tranRecord;
    private CobRecord map;
    private String wsMessage;
    private boolean errFlg;
    private int wsRespCd;
    private int wsReasCd;
    private boolean xctlDone;

    public Cotrn01c() {
    }

    private static int idx(String name) {
        for (int i = 0; i < MAP_NAMES.length; i++) {
            if (MAP_NAMES[i].equals(name)) {
                return i;
            }
        }
        throw new IllegalArgumentException(name);
    }

    private void mapPut(String name, String value) {
        int i = idx(name);
        map.putAlpha(MAP_BASE[i] + 7, MAP_LENS[i], value);
    }

    private void mapPut(String name, byte[] value) {
        int i = idx(name);
        map.putAlpha(MAP_BASE[i] + 7, MAP_LENS[i], value);
    }

    private String mapGet(String name) {
        int i = idx(name);
        return map.getAlpha(MAP_BASE[i] + 7, MAP_LENS[i]);
    }

    private byte[] mapGetBytes(String name) {
        int i = idx(name);
        return map.get(MAP_BASE[i] + 7, MAP_LENS[i]);
    }

    private void mapSetL(String name, int value) {
        int i = idx(name);
        int v = value & 0xFFFF;
        map.bytes()[MAP_BASE[i]] = (byte) ((v >> 8) & 0xFF);
        map.bytes()[MAP_BASE[i] + 1] = (byte) (v & 0xFF);
    }

    private static boolean isSpacesOrLowValues(byte[] b) {
        boolean allSpace = true;
        boolean allLow = true;
        for (byte x : b) {
            if (x != 0x20) {
                allSpace = false;
            }
            if (x != 0x00) {
                allLow = false;
            }
        }
        return allSpace || allLow;
    }

    private static boolean isNeitherSpacesNorLowValues(byte[] b) {
        boolean anySpaceOnly = true;
        boolean anyLowOnly = true;
        for (byte x : b) {
            if (x != 0x20) {
                anySpaceOnly = false;
            }
            if (x != 0x00) {
                anyLowOnly = false;
            }
        }
        return !anySpaceOnly && !anyLowOnly;
    }

    // COBOL: MAIN-PARA
    @Override
    public void handle(CicsContext cics) {
        commarea = new CobRecord(CA_LEN);
        commarea.fill((byte) 0x20);
        tranRecord = new CobRecord(TR_LEN);
        tranRecord.fill((byte) 0x20);
        map = new CobRecord(MAP_LEN);
        map.fill((byte) 0x20);
        wsMessage = "";
        errFlg = false;
        wsRespCd = 0;
        wsReasCd = 0;
        xctlDone = false;

        // SET ERR-FLG-OFF, USR-MODIFIED-NO
        errFlg = false;
        wsMessage = "";
        mapPut("ERRMSG", "");

        int eibcalen = cics.eibcalen();
        if (eibcalen == 0) {
            commarea.putAlpha(CA_TO_PROGRAM, 8, "COSGN00C");
            returnToPrevScreen(cics);
            return;
        } else {
            byte[] lk = cics.commarea();
            int n = Math.min(eibcalen, lk == null ? 0 : lk.length);
            byte[] src = Arrays.copyOf(lk == null ? new byte[0] : lk, n);
            Alpha.move(commarea.bytes(), 0, CA_LEN, src);
            // CDEMO-PGM-REENTER: context = 1
            if (commarea.bytes()[CA_PGM_CONTEXT] != (byte) '1') {
                commarea.bytes()[CA_PGM_CONTEXT] = (byte) '1';
                map.fill((byte) 0x00);
                mapSetL("TRNIDIN", -1);
                if (isNeitherSpacesNorLowValues(commarea.get(CA_TRN_SELECTED, 16))) {
                    mapPut("TRNIDIN", commarea.get(CA_TRN_SELECTED, 16));
                    processEnterKey(cics);
                }
                sendTrnviewScreen(cics);
            } else {
                receiveTrnviewScreen(cics);
                String aid = cics.eibaid();
                if ("ENTER".equals(aid)) {
                    processEnterKey(cics);
                } else if ("PF3".equals(aid)) {
                    if (isSpacesOrLowValues(commarea.get(CA_FROM_PROGRAM, 8))) {
                        commarea.putAlpha(CA_TO_PROGRAM, 8, "COMEN01C");
                    } else {
                        commarea.putAlpha(CA_TO_PROGRAM, 8, commarea.get(CA_FROM_PROGRAM, 8));
                    }
                    returnToPrevScreen(cics);
                } else if ("PF4".equals(aid)) {
                    clearCurrentScreen(cics);
                } else if ("PF5".equals(aid)) {
                    commarea.putAlpha(CA_TO_PROGRAM, 8, "COTRN00C");
                    returnToPrevScreen(cics);
                } else {
                    errFlg = true;
                    wsMessage = CCDA_MSG_INVALID_KEY;
                    sendTrnviewScreen(cics);
                }
            }
        }

        if (xctlDone) {
            return;
        }
        cics.returnTo(WS_TRANID, commarea.copyOut());
    }

    // COBOL: PROCESS-ENTER-KEY
    private void processEnterKey(CicsContext cics) {
        if (isSpacesOrLowValues(mapGetBytes("TRNIDIN"))) {
            errFlg = true;
            wsMessage = "Tran ID can NOT be empty...";
            mapSetL("TRNIDIN", -1);
            sendTrnviewScreen(cics);
        } else {
            mapSetL("TRNIDIN", -1);
        }

        if (!errFlg) {
            mapPut("TRNID", "");
            mapPut("CARDNUM", "");
            mapPut("TTYPCD", "");
            mapPut("TCATCD", "");
            mapPut("TRNSRC", "");
            mapPut("TRNAMT", "");
            mapPut("TDESC", "");
            mapPut("TORIGDT", "");
            mapPut("TPROCDT", "");
            mapPut("MID", "");
            mapPut("MNAME", "");
            mapPut("MCITY", "");
            mapPut("MZIP", "");
            tranRecord.putAlpha(TR_ID, 16, mapGetBytes("TRNIDIN"));
            readTransactFile(cics);
        }

        if (!errFlg) {
            String wsTranAmt = formatTranAmt(tranRecord.getZoned(TR_AMT, 11, 2, true));
            mapPut("TRNID", tranRecord.get(TR_ID, 16));
            mapPut("CARDNUM", tranRecord.get(TR_CARD_NUM, 16));
            mapPut("TTYPCD", tranRecord.get(TR_TYPE_CD, 2));
            mapPut("TCATCD", tranRecord.get(TR_CAT_CD, 4));
            mapPut("TRNSRC", tranRecord.get(TR_SOURCE, 10));
            mapPut("TRNAMT", wsTranAmt);
            mapPut("TDESC", tranRecord.get(TR_DESC, 100));
            mapPut("TORIGDT", tranRecord.get(TR_ORIG_TS, 26));
            mapPut("TPROCDT", tranRecord.get(TR_PROC_TS, 26));
            mapPut("MID", tranRecord.get(TR_MERCHANT_ID, 9));
            mapPut("MNAME", tranRecord.get(TR_MERCHANT_NAME, 50));
            mapPut("MCITY", tranRecord.get(TR_MERCHANT_CITY, 50));
            mapPut("MZIP", tranRecord.get(TR_MERCHANT_ZIP, 10));
            sendTrnviewScreen(cics);
        }
    }

    // PIC +99999999.99 edit (sign, 8 integer digits truncated, '.', 2 decimals)
    private static String formatTranAmt(BigDecimal v) {
        boolean neg = v.signum() < 0;
        long units = v.abs().movePointRight(2).longValue();
        units = units % 10_000_000_000L;
        long ip = units / 100;
        long fp = units % 100;
        if (units == 0) {
            neg = false;
        }
        String is = String.valueOf(ip);
        is = "0".repeat(8 - is.length()) + is;
        String fs = String.valueOf(fp);
        fs = "0".repeat(2 - fs.length()) + fs;
        return (neg ? "-" : "+") + is + "." + fs;
    }

    // COBOL: RETURN-TO-PREV-SCREEN
    private void returnToPrevScreen(CicsContext cics) {
        if (isSpacesOrLowValues(commarea.get(CA_TO_PROGRAM, 8))) {
            commarea.putAlpha(CA_TO_PROGRAM, 8, "COSGN00C");
        }
        commarea.putAlpha(CA_FROM_TRANID, 4, WS_TRANID);
        commarea.putAlpha(CA_FROM_PROGRAM, 8, WS_PGMNAME);
        commarea.bytes()[CA_PGM_CONTEXT] = (byte) '0';
        String prog = commarea.getAlpha(CA_TO_PROGRAM, 8).stripTrailing();
        xctlDone = true;
        cics.xctl(prog, commarea.copyOut());
    }

    // COBOL: SEND-TRNVIEW-SCREEN
    private void sendTrnviewScreen(CicsContext cics) {
        populateHeaderInfo();
        mapPut("ERRMSG", wsMessage);
        Map<String, String> fields = new LinkedHashMap<>();
        for (String name : MAP_NAMES) {
            fields.put(name, mapGet(name));
        }
        cics.sendMap("COTRN1A", "COTRN01", fields, true);
    }

    // COBOL: RECEIVE-TRNVIEW-SCREEN
    private void receiveTrnviewScreen(CicsContext cics) {
        Map<String, String> m = cics.receiveMap("COTRN1A", "COTRN01");
        wsRespCd = (m == null) ? CicsContext.MAPFAIL : CicsContext.NORMAL;
        wsReasCd = 0;
        if (m != null) {
            for (String name : MAP_NAMES) {
                String v = m.get(name);
                if (v != null) {
                    mapPut(name, v);
                }
            }
        }
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo() {
        LocalDateTime now = LocalDateTime.now();
        mapPut("TITLE01", CCDA_TITLE01);
        mapPut("TITLE02", CCDA_TITLE02);
        mapPut("TRNNAME", WS_TRANID);
        mapPut("PGMNAME", WS_PGMNAME);
        mapPut("CURDATE", String.format("%02d/%02d/%02d",
                now.getMonthValue(), now.getDayOfMonth(), now.getYear() % 100));
        mapPut("CURTIME", String.format("%02d:%02d:%02d",
                now.getHour(), now.getMinute(), now.getSecond()));
    }

    // COBOL: READ-TRANSACT-FILE
    private void readTransactFile(CicsContext cics) {
        byte[] key = tranRecord.get(TR_ID, 16);
        wsRespCd = cics.read(WS_TRANSACT_FILE, key, tranRecord.bytes(), true);
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            // CONTINUE
        } else if (wsRespCd == CicsContext.NOTFND) {
            errFlg = true;
            wsMessage = "Transaction ID NOT found...";
            mapSetL("TRNIDIN", -1);
            sendTrnviewScreen(cics);
        } else {
            Display.line("RESP:", Display.binary(wsRespCd, 4, true),
                    "REAS:", Display.binary(wsReasCd, 4, true));
            errFlg = true;
            wsMessage = "Unable to lookup Transaction...";
            mapSetL("TRNIDIN", -1);
            sendTrnviewScreen(cics);
        }
    }

    // COBOL: CLEAR-CURRENT-SCREEN
    private void clearCurrentScreen(CicsContext cics) {
        initializeAllFields();
        sendTrnviewScreen(cics);
    }

    // COBOL: INITIALIZE-ALL-FIELDS
    private void initializeAllFields() {
        mapSetL("TRNIDIN", -1);
        mapPut("TRNIDIN", "");
        mapPut("TRNID", "");
        mapPut("CARDNUM", "");
        mapPut("TTYPCD", "");
        mapPut("TCATCD", "");
        mapPut("TRNSRC", "");
        mapPut("TRNAMT", "");
        mapPut("TDESC", "");
        mapPut("TORIGDT", "");
        mapPut("TPROCDT", "");
        mapPut("MID", "");
        mapPut("MNAME", "");
        mapPut("MCITY", "");
        mapPut("MZIP", "");
        wsMessage = "";
    }
}
