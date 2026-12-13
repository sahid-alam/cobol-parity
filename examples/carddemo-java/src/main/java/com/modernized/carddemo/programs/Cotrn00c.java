package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Cotrn00c implements CobolProgram {

    // CARDDEMO-COMMAREA (COCOM01Y + CDEMO-CT00-INFO) offsets
    private static final int COMM_LEN = 218;
    private static final int O_FROM_TRANID = 0;
    private static final int O_FROM_PROGRAM = 4;
    private static final int O_TO_PROGRAM = 16;
    private static final int O_PGM_CONTEXT = 33;
    private static final int O_TRNID_FIRST = 160;
    private static final int O_TRNID_LAST = 176;
    private static final int O_PAGE_NUM = 192;
    private static final int O_NEXT_PAGE_FLG = 200;
    private static final int O_SEL_FLG = 201;
    private static final int O_SELECTED = 202;

    // TRAN-RECORD offsets
    private static final int TRAN_LEN = 350;
    private static final int O_TRAN_DESC = 32;
    private static final int O_TRAN_AMT = 132;
    private static final int O_TRAN_ORIG_TS = 278;

    private static final String WS_PGMNAME = "COTRN00C";
    private static final String WS_TRANID = "CT00";
    private static final String WS_TRANSACT_FILE = "TRANSACT";

    private static final String CCDA_TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String CCDA_TITLE02 = "              CardDemo                  ";
    private static final String CCDA_MSG_INVALID_KEY = "Invalid key pressed. Please see below...         ";

    // working storage
    private CicsContext cics;
    private String aid;
    private CobRecord comm;
    private CobRecord tran;
    private byte[] tranId;
    private Map<String, String> map;
    private String wsMessage;
    private boolean errFlg;
    private boolean transactEof;
    private boolean sendErase;
    private int wsIdx;
    private int wsRespCd;
    private boolean done;

    public Cotrn00c() {
    }

    private static String fix(String s, int len) {
        if (s == null) s = "";
        if (s.length() >= len) return s.substring(0, len);
        return s + " ".repeat(len - s.length());
    }

    private static boolean allOf(String s, char c) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) != c) return false;
        }
        return true;
    }

    // true when value is SPACES or LOW-VALUES
    private static boolean spacesOrLow(String s) {
        return allOf(s, ' ') || allOf(s, '\0');
    }

    private String in(String name, int len) {
        return fix(map.get(name), len);
    }

    private void put(String name, int len, String v) {
        map.put(name, fix(v, len));
    }

    private boolean nextPageYes() {
        return comm.getAlpha(O_NEXT_PAGE_FLG, 1).equals("Y");
    }

    private void setNextPage(boolean yes) {
        comm.putAlpha(O_NEXT_PAGE_FLG, 1, yes ? "Y" : "N");
    }

    private long pageNum() {
        return comm.getUnsigned(O_PAGE_NUM, 8);
    }

    private void setPageNum(long v) {
        comm.putUnsigned(O_PAGE_NUM, 8, v % 100000000L);
    }

    private void setTranId(String s) {
        byte[] b = fix(s, 16).getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(b, 0, tranId, 0, 16);
    }

    private void fillTranId(byte b) {
        java.util.Arrays.fill(tranId, b);
    }

    private boolean aidIs(String a) {
        return a.equals(aid);
    }

    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        this.aid = c.eibaid();
        this.comm = new CobRecord(COMM_LEN);
        this.comm.fill((byte) ' ');
        this.comm.putUnsigned(O_PAGE_NUM, 8, 0);
        this.comm.putAlpha(O_NEXT_PAGE_FLG, 1, "N");
        this.tran = new CobRecord(TRAN_LEN);
        this.tran.fill((byte) ' ');
        this.tranId = new byte[16];
        java.util.Arrays.fill(this.tranId, (byte) ' ');
        this.map = new LinkedHashMap<>();
        this.wsMessage = fix("", 80);
        this.errFlg = false;
        this.transactEof = false;
        this.sendErase = true;
        this.wsIdx = 0;
        this.wsRespCd = 0;
        this.done = false;

        mainPara();
    }

    // COBOL: MAIN-PARA
    private void mainPara() {
        errFlg = false;
        transactEof = false;
        setNextPage(false);
        sendErase = true;

        wsMessage = fix("", 80);
        put("ERRMSG", 78, "");
        // MOVE -1 TO TRNIDINL: cursor positioning only, no data effect

        int eibcalen = cics.eibcalen();
        if (eibcalen == 0) {
            comm.putAlpha(O_TO_PROGRAM, 8, "COSGN00C");
            returnToPrevScreen();
        } else {
            byte[] ca = cics.commarea();
            int n = Math.min(Math.min(eibcalen, ca == null ? 0 : ca.length), COMM_LEN);
            comm.fill((byte) ' ');
            if (n > 0) {
                System.arraycopy(ca, 0, comm.bytes(), 0, n);
            }
            if (comm.getUnsigned(O_PGM_CONTEXT, 1) != 1) {
                comm.putUnsigned(O_PGM_CONTEXT, 1, 1);
                map.clear(); // MOVE LOW-VALUES TO COTRN0AO
                processEnterKey();
                if (done) return;
                sendTrnlstScreen();
            } else {
                receiveTrnlstScreen();
                if (aidIs("ENTER")) {
                    processEnterKey();
                } else if (aidIs("PF3")) {
                    comm.putAlpha(O_TO_PROGRAM, 8, "COMEN01C");
                    returnToPrevScreen();
                } else if (aidIs("PF7")) {
                    processPf7Key();
                } else if (aidIs("PF8")) {
                    processPf8Key();
                } else {
                    errFlg = true;
                    wsMessage = fix(CCDA_MSG_INVALID_KEY, 80);
                    sendTrnlstScreen();
                }
            }
        }
        if (done) return;

        cics.returnTo(WS_TRANID, comm.copyOut());
    }

    // COBOL: PROCESS-ENTER-KEY
    private void processEnterKey() {
        boolean matched = false;
        for (int i = 1; i <= 10; i++) {
            String nn = String.format("%02d", i);
            String sel = in("SEL00" + nn, 1);
            if (!spacesOrLow(sel)) {
                comm.putAlpha(O_SEL_FLG, 1, sel);
                comm.putAlpha(O_SELECTED, 16, in("TRNID" + nn, 16));
                matched = true;
                break;
            }
        }
        if (!matched) {
            comm.putAlpha(O_SEL_FLG, 1, " ");
            comm.putAlpha(O_SELECTED, 16, " ".repeat(16));
        }

        String selFlg = comm.getAlpha(O_SEL_FLG, 1);
        String selected = comm.getAlpha(O_SELECTED, 16);
        if (!spacesOrLow(selFlg) && !spacesOrLow(selected)) {
            if (selFlg.equals("S") || selFlg.equals("s")) {
                comm.putAlpha(O_TO_PROGRAM, 8, "COTRN01C");
                comm.putAlpha(O_FROM_TRANID, 4, WS_TRANID);
                comm.putAlpha(O_FROM_PROGRAM, 8, WS_PGMNAME);
                comm.putUnsigned(O_PGM_CONTEXT, 1, 0);
                cics.xctl(comm.getAlpha(O_TO_PROGRAM, 8).trim(), comm.copyOut());
                done = true;
                return;
            } else {
                wsMessage = fix("Invalid selection. Valid value is S", 80);
            }
        }

        String trnIdIn = in("TRNIDIN", 16);
        if (spacesOrLow(trnIdIn)) {
            fillTranId((byte) 0);
        } else {
            boolean numeric = true;
            for (int i = 0; i < trnIdIn.length(); i++) {
                char ch = trnIdIn.charAt(i);
                if (ch < '0' || ch > '9') {
                    numeric = false;
                    break;
                }
            }
            if (numeric) {
                setTranId(trnIdIn);
            } else {
                errFlg = true;
                wsMessage = fix("Tran ID must be Numeric ...", 80);
                sendTrnlstScreen();
            }
        }

        setPageNum(0);
        processPageForward();

        if (!errFlg) {
            put("TRNIDIN", 16, " ");
        }
    }

    // COBOL: PROCESS-PF7-KEY
    private void processPf7Key() {
        String first = comm.getAlpha(O_TRNID_FIRST, 16);
        if (spacesOrLow(first)) {
            fillTranId((byte) 0);
        } else {
            setTranId(first);
        }

        setNextPage(true);

        if (pageNum() > 1) {
            processPageBackward();
        } else {
            wsMessage = fix("You are already at the top of the page...", 80);
            sendErase = false;
            sendTrnlstScreen();
        }
    }

    // COBOL: PROCESS-PF8-KEY
    private void processPf8Key() {
        String last = comm.getAlpha(O_TRNID_LAST, 16);
        if (spacesOrLow(last)) {
            fillTranId((byte) 0xFF);
        } else {
            setTranId(last);
        }

        if (nextPageYes()) {
            processPageForward();
        } else {
            wsMessage = fix("You are already at the bottom of the page...", 80);
            sendErase = false;
            sendTrnlstScreen();
        }
    }

    // COBOL: PROCESS-PAGE-FORWARD
    private void processPageForward() {
        startbrTransactFile();

        if (!errFlg) {
            if (!aidIs("ENTER") && !aidIs("PF7") && !aidIs("PF3")) {
                readnextTransactFile();
            }

            if (!transactEof && !errFlg) {
                for (wsIdx = 1; wsIdx <= 10; wsIdx++) {
                    initializeTranData();
                }
            }

            wsIdx = 1;

            while (!(wsIdx >= 11 || transactEof || errFlg)) {
                readnextTransactFile();
                if (!transactEof && !errFlg) {
                    populateTranData();
                    wsIdx = wsIdx + 1;
                }
            }

            if (!transactEof && !errFlg) {
                setPageNum(pageNum() + 1);
                readnextTransactFile();
                if (!transactEof && !errFlg) {
                    setNextPage(true);
                } else {
                    setNextPage(false);
                }
            } else {
                setNextPage(false);
                if (wsIdx > 1) {
                    setPageNum(pageNum() + 1);
                }
            }

            endbrTransactFile();

            put("PAGENUM", 8, String.format("%08d", pageNum()));
            put("TRNIDIN", 16, " ");
            sendTrnlstScreen();
        }
    }

    // COBOL: PROCESS-PAGE-BACKWARD
    private void processPageBackward() {
        startbrTransactFile();

        if (!errFlg) {
            if (!aidIs("ENTER") && !aidIs("PF8")) {
                readprevTransactFile();
            }

            if (!transactEof && !errFlg) {
                for (wsIdx = 1; wsIdx <= 10; wsIdx++) {
                    initializeTranData();
                }
            }

            wsIdx = 10;

            while (!(wsIdx <= 0 || transactEof || errFlg)) {
                readprevTransactFile();
                if (!transactEof && !errFlg) {
                    populateTranData();
                    wsIdx = wsIdx - 1;
                }
            }

            if (!transactEof && !errFlg) {
                readprevTransactFile();
                if (nextPageYes()) {
                    if (!transactEof && !errFlg && pageNum() > 1) {
                        setPageNum(pageNum() - 1);
                    } else {
                        setPageNum(1);
                    }
                }
            }

            endbrTransactFile();

            put("PAGENUM", 8, String.format("%08d", pageNum()));
            sendTrnlstScreen();
        }
    }

    private static String editAmt(BigDecimal amt) {
        String sign = amt.signum() < 0 ? "-" : "+";
        BigInteger units = amt.abs().movePointRight(2).toBigInteger()
                .mod(BigInteger.TEN.pow(10));
        String digits = units.toString();
        digits = "0".repeat(10 - digits.length()) + digits;
        return sign + digits.substring(0, 8) + "." + digits.substring(8, 10);
    }

    // COBOL: POPULATE-TRAN-DATA
    private void populateTranData() {
        BigDecimal amt = tran.getZoned(O_TRAN_AMT, 11, 2, true);
        String wsTranAmt = editAmt(amt);
        String ts = tran.getAlpha(O_TRAN_ORIG_TS, 26);
        String yy = ts.substring(2, 4);
        String mm = ts.substring(5, 7);
        String dd = ts.substring(8, 10);
        String wsTranDate = mm + "/" + dd + "/" + yy;

        if (wsIdx < 1 || wsIdx > 10) {
            return;
        }
        String nn = String.format("%02d", wsIdx);
        String id = tran.getAlpha(0, 16);
        put("TRNID" + nn, 16, id);
        if (wsIdx == 1) {
            comm.putAlpha(O_TRNID_FIRST, 16, id);
        }
        if (wsIdx == 10) {
            comm.putAlpha(O_TRNID_LAST, 16, id);
        }
        put("TDATE" + nn, 8, wsTranDate);
        put("TDESC" + nn, 26, tran.getAlpha(O_TRAN_DESC, 100));
        put(String.format("TAMT%03d", wsIdx), 12, wsTranAmt);
    }

    // COBOL: INITIALIZE-TRAN-DATA
    private void initializeTranData() {
        if (wsIdx < 1 || wsIdx > 10) {
            return;
        }
        String nn = String.format("%02d", wsIdx);
        put("TRNID" + nn, 16, "");
        put("TDATE" + nn, 8, "");
        put("TDESC" + nn, 26, "");
        put(String.format("TAMT%03d", wsIdx), 12, "");
    }

    // COBOL: RETURN-TO-PREV-SCREEN
    private void returnToPrevScreen() {
        String to = comm.getAlpha(O_TO_PROGRAM, 8);
        if (spacesOrLow(to)) {
            comm.putAlpha(O_TO_PROGRAM, 8, "COSGN00C");
        }
        comm.putAlpha(O_FROM_TRANID, 4, WS_TRANID);
        comm.putAlpha(O_FROM_PROGRAM, 8, WS_PGMNAME);
        comm.putUnsigned(O_PGM_CONTEXT, 1, 0);
        cics.xctl(comm.getAlpha(O_TO_PROGRAM, 8).trim(), comm.copyOut());
        done = true;
    }

    // COBOL: SEND-TRNLST-SCREEN
    private void sendTrnlstScreen() {
        populateHeaderInfo();

        put("ERRMSG", 78, wsMessage);

        cics.sendMap("COTRN0A", "COTRN00", new LinkedHashMap<>(map), sendErase);
    }

    // COBOL: RECEIVE-TRNLST-SCREEN
    private void receiveTrnlstScreen() {
        Map<String, String> got = cics.receiveMap("COTRN0A", "COTRN00");
        if (got != null) {
            map.putAll(got);
        }
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo() {
        LocalDateTime now = LocalDateTime.now();
        String mm = String.format("%02d", now.getMonthValue());
        String dd = String.format("%02d", now.getDayOfMonth());
        String yy = String.format("%04d", now.getYear()).substring(2, 4);
        String hh = String.format("%02d", now.getHour());
        String mi = String.format("%02d", now.getMinute());
        String ss = String.format("%02d", now.getSecond());

        put("TITLE01", 40, CCDA_TITLE01);
        put("TITLE02", 40, CCDA_TITLE02);
        put("TRNNAME", 4, WS_TRANID);
        put("PGMNAME", 8, WS_PGMNAME);
        put("CURDATE", 8, mm + "/" + dd + "/" + yy);
        put("CURTIME", 8, hh + ":" + mi + ":" + ss);
    }

    private void displayRespError() {
        Display.line("RESP:", Display.binary(wsRespCd, 4, true),
                "REAS:", Display.binary(0, 4, true));
    }

    // COBOL: STARTBR-TRANSACT-FILE
    private void startbrTransactFile() {
        wsRespCd = cics.startBrowse(WS_TRANSACT_FILE, tranId);

        if (wsRespCd == CicsContext.NORMAL) {
            // CONTINUE
        } else if (wsRespCd == CicsContext.NOTFND) {
            transactEof = true;
            wsMessage = fix("You are at the top of the page...", 80);
            sendTrnlstScreen();
        } else {
            displayRespError();
            errFlg = true;
            wsMessage = fix("Unable to lookup transaction...", 80);
            sendTrnlstScreen();
        }
    }

    // COBOL: READNEXT-TRANSACT-FILE
    private void readnextTransactFile() {
        wsRespCd = cics.readNext(WS_TRANSACT_FILE, tranId, tran.bytes());

        if (wsRespCd == CicsContext.NORMAL) {
            System.arraycopy(tran.bytes(), 0, tranId, 0, 16);
        } else if (wsRespCd == CicsContext.ENDFILE) {
            transactEof = true;
            wsMessage = fix("You have reached the bottom of the page...", 80);
            sendTrnlstScreen();
        } else {
            displayRespError();
            errFlg = true;
            wsMessage = fix("Unable to lookup transaction...", 80);
            sendTrnlstScreen();
        }
    }

    // COBOL: READPREV-TRANSACT-FILE
    private void readprevTransactFile() {
        wsRespCd = cics.readPrev(WS_TRANSACT_FILE, tranId, tran.bytes());

        if (wsRespCd == CicsContext.NORMAL) {
            System.arraycopy(tran.bytes(), 0, tranId, 0, 16);
        } else if (wsRespCd == CicsContext.ENDFILE) {
            transactEof = true;
            wsMessage = fix("You have reached the top of the page...", 80);
            sendTrnlstScreen();
        } else {
            displayRespError();
            errFlg = true;
            wsMessage = fix("Unable to lookup transaction...", 80);
            sendTrnlstScreen();
        }
    }

    // COBOL: ENDBR-TRANSACT-FILE
    private void endbrTransactFile() {
        cics.endBrowse(WS_TRANSACT_FILE);
    }
}
