package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Cousr00c implements CobolProgram {

    // ---- constants ------------------------------------------------------
    private static final String WS_PGMNAME = "COUSR00C";
    private static final String WS_TRANID = "CU00";
    private static final String WS_USRSEC_FILE = "USRSEC";
    private static final String MAP_NAME = "COUSR0A";
    private static final String MAPSET_NAME = "COUSR00";

    private static final String CCDA_TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String CCDA_TITLE02 = "              CardDemo                  ";
    private static final String CCDA_MSG_INVALID_KEY = "Invalid key pressed. Please see below...         ";

    // CARDDEMO-COMMAREA offsets
    private static final int COMM_LEN = 194;
    private static final int O_FROM_TRANID = 0;     // X(4)
    private static final int O_FROM_PROGRAM = 4;    // X(8)
    private static final int O_TO_PROGRAM = 16;     // X(8)
    private static final int O_PGM_CONTEXT = 33;    // 9(1)
    private static final int O_USRID_FIRST = 160;   // X(8)
    private static final int O_USRID_LAST = 168;    // X(8)
    private static final int O_PAGE_NUM = 176;      // 9(8)
    private static final int O_NEXT_PAGE_FLG = 184; // X(1)
    private static final int O_USR_SEL_FLG = 185;   // X(1)
    private static final int O_USR_SELECTED = 186;  // X(8)

    // SEC-USER-DATA offsets
    private static final int SEC_LEN = 80;
    private static final int S_ID = 0;
    private static final int S_FNAME = 8;
    private static final int S_LNAME = 28;
    private static final int S_TYPE = 56;

    /** Thrown after XCTL: control never returns to the program. */
    private static final class EndTask extends RuntimeException {
        private static final long serialVersionUID = 1L;
        EndTask() {
            super(null, null, false, false);
        }
    }

    // ---- working storage -------------------------------------------------
    private CicsContext cics;
    private String wsMessage;
    private boolean errFlg;
    private boolean userSecEof;
    private boolean sendErase;
    private int wsRespCd;
    private int wsReasCd;
    private int wsIdx;

    private CobRecord comm;           // CARDDEMO-COMMAREA
    private CobRecord sec;            // SEC-USER-DATA
    private Map<String, String> scr;  // COUSR0AI / COUSR0AO (shared storage)

    public Cousr00c() {
    }

    // ---- 88-levels -------------------------------------------------------
    private boolean errFlgOn() {
        return errFlg;
    }

    private boolean userSecNotEof() {
        return !userSecEof;
    }

    private boolean cdemoPgmReenter() {
        return comm.bytes()[O_PGM_CONTEXT] == (byte) '1';
    }

    private boolean nextPageYes() {
        return comm.bytes()[O_NEXT_PAGE_FLG] == (byte) 'Y';
    }

    private void setNextPage(boolean yes) {
        comm.bytes()[O_NEXT_PAGE_FLG] = (byte) (yes ? 'Y' : 'N');
    }

    // ---- helpers ---------------------------------------------------------
    private static int fieldLen(String name) {
        if (name.equals("USRIDIN")) return 8;
        if (name.startsWith("SEL")) return 1;
        if (name.startsWith("USRID")) return 8;
        if (name.startsWith("FNAME") || name.startsWith("LNAME")) return 20;
        if (name.startsWith("UTYPE")) return 1;
        switch (name) {
            case "PAGENUM": return 8;
            case "ERRMSG": return 78;
            case "TRNNAME": return 4;
            case "TITLE01": return 40;
            case "TITLE02": return 40;
            case "CURDATE": return 8;
            case "CURTIME": return 8;
            case "PGMNAME": return 8;
            default: return 8;
        }
    }

    private void setF(String name, String v) {
        int len = fieldLen(name);
        StringBuilder sb = new StringBuilder(len);
        if (v != null) {
            sb.append(v, 0, Math.min(len, v.length()));
        }
        while (sb.length() < len) sb.append(' ');
        scr.put(name, sb.toString());
    }

    private String getF(String name) {
        String v = scr.get(name);
        if (v == null) {
            return "\0".repeat(fieldLen(name));
        }
        return v;
    }

    private static boolean allOf(String v, char c) {
        for (int i = 0; i < v.length(); i++) {
            if (v.charAt(i) != c) return false;
        }
        return true;
    }

    /** true when field is equal to SPACES or equal to LOW-VALUES. */
    private boolean blankF(String name) {
        String v = scr.get(name);
        if (v == null) return true;
        return allOf(v, ' ') || allOf(v, '\0');
    }

    private boolean blankComm(int off, int len) {
        byte[] b = comm.bytes();
        boolean sp = true;
        boolean lo = true;
        for (int i = off; i < off + len; i++) {
            if (b[i] != (byte) ' ') sp = false;
            if (b[i] != 0) lo = false;
        }
        return sp || lo;
    }

    private void commPut(int off, int len, String s) {
        Alpha.move(comm.bytes(), off, len, s);
    }

    private void setSecIdLow() {
        for (int i = 0; i < 8; i++) sec.bytes()[S_ID + i] = 0;
    }

    private void setSecIdHigh() {
        for (int i = 0; i < 8; i++) sec.bytes()[S_ID + i] = (byte) 0xFF;
    }

    private void setSecIdFromComm(int off) {
        System.arraycopy(comm.bytes(), off, sec.bytes(), S_ID, 8);
    }

    private long getPageNum() {
        long v = 0;
        for (int i = 0; i < 8; i++) {
            v = v * 10 + (comm.bytes()[O_PAGE_NUM + i] & 0x0F);
        }
        return v;
    }

    private void putPageNum(long v) {
        long t = v % 100000000L;
        if (t < 0) t = -t;
        String s = String.format("%08d", t);
        for (int i = 0; i < 8; i++) {
            comm.bytes()[O_PAGE_NUM + i] = (byte) s.charAt(i);
        }
    }

    private static String nn(int idx) {
        return (idx < 10 ? "0" : "") + idx;
    }

    private String secStr(int off, int len) {
        return Alpha.get(sec.bytes(), off, len);
    }

    // ---- entry point -----------------------------------------------------
    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        this.wsMessage = "";
        this.errFlg = false;
        this.userSecEof = false;
        this.sendErase = true;
        this.wsRespCd = 0;
        this.wsReasCd = 0;
        this.wsIdx = 0;
        this.comm = new CobRecord(COMM_LEN);
        this.comm.fill((byte) ' ');
        this.sec = new CobRecord(SEC_LEN);
        this.sec.fill((byte) ' ');
        this.scr = new LinkedHashMap<>();
        try {
            mainPara();
        } catch (EndTask e) {
            // XCTL issued: task ends here
        }
    }

    // COBOL: MAIN-PARA
    private void mainPara() {
        errFlg = false;
        userSecEof = false;
        setNextPage(false);
        sendErase = true;

        wsMessage = "";
        setF("ERRMSG", "");

        int eibcalen = cics.eibcalen();
        if (eibcalen == 0) {
            commPut(O_TO_PROGRAM, 8, "COSGN00C");
            returnToPrevScreen();
        } else {
            byte[] ca = cics.commarea();
            comm.fill((byte) ' ');
            int n = Math.min(Math.min(eibcalen, ca == null ? 0 : ca.length), COMM_LEN);
            if (n > 0) {
                System.arraycopy(ca, 0, comm.bytes(), 0, n);
            }
            if (!cdemoPgmReenter()) {
                comm.bytes()[O_PGM_CONTEXT] = (byte) '1';
                scr.clear(); // MOVE LOW-VALUES TO COUSR0AO
                processEnterKey();
                sendUsrlstScreen();
            } else {
                receiveUsrlstScreen();
                String aid = cics.eibaid();
                if (aid == null) aid = "";
                switch (aid) {
                    case "ENTER":
                        processEnterKey();
                        break;
                    case "PF3":
                        commPut(O_TO_PROGRAM, 8, "COADM01C");
                        returnToPrevScreen();
                        break;
                    case "PF7":
                        processPf7Key();
                        break;
                    case "PF8":
                        processPf8Key();
                        break;
                    default:
                        errFlg = true;
                        wsMessage = CCDA_MSG_INVALID_KEY;
                        sendUsrlstScreen();
                        break;
                }
            }
        }

        cics.returnTo(WS_TRANID, comm.copyOut());
    }

    // COBOL: PROCESS-ENTER-KEY
    private void processEnterKey() {
        boolean found = false;
        for (int i = 1; i <= 10 && !found; i++) {
            String sel = "SEL00" + nn(i);
            if (!blankF(sel)) {
                commPut(O_USR_SEL_FLG, 1, getF(sel));
                commPut(O_USR_SELECTED, 8, getF("USRID" + nn(i)));
                found = true;
            }
        }
        if (!found) {
            commPut(O_USR_SEL_FLG, 1, " ");
            commPut(O_USR_SELECTED, 8, " ");
        }

        if (!blankComm(O_USR_SEL_FLG, 1) && !blankComm(O_USR_SELECTED, 8)) {
            char sel = (char) (comm.bytes()[O_USR_SEL_FLG] & 0xFF);
            if (sel == 'U' || sel == 'u') {
                commPut(O_TO_PROGRAM, 8, "COUSR02C");
                commPut(O_FROM_TRANID, 4, WS_TRANID);
                commPut(O_FROM_PROGRAM, 8, WS_PGMNAME);
                comm.bytes()[O_PGM_CONTEXT] = (byte) '0';
                cics.xctl("COUSR02C", comm.copyOut());
                throw new EndTask();
            } else if (sel == 'D' || sel == 'd') {
                commPut(O_TO_PROGRAM, 8, "COUSR03C");
                commPut(O_FROM_TRANID, 4, WS_TRANID);
                commPut(O_FROM_PROGRAM, 8, WS_PGMNAME);
                comm.bytes()[O_PGM_CONTEXT] = (byte) '0';
                cics.xctl("COUSR03C", comm.copyOut());
                throw new EndTask();
            } else {
                wsMessage = "Invalid selection. Valid values are U and D";
            }
        }

        if (blankF("USRIDIN")) {
            setSecIdLow();
        } else {
            Alpha.move(sec.bytes(), S_ID, 8, getF("USRIDIN"));
        }

        putPageNum(0);
        processPageForward();

        if (!errFlgOn()) {
            setF("USRIDIN", " ");
        }
    }

    // COBOL: PROCESS-PF7-KEY
    private void processPf7Key() {
        if (blankComm(O_USRID_FIRST, 8)) {
            setSecIdLow();
        } else {
            setSecIdFromComm(O_USRID_FIRST);
        }

        setNextPage(true);

        if (getPageNum() > 1) {
            processPageBackward();
        } else {
            wsMessage = "You are already at the top of the page...";
            sendErase = false;
            sendUsrlstScreen();
        }
    }

    // COBOL: PROCESS-PF8-KEY
    private void processPf8Key() {
        if (blankComm(O_USRID_LAST, 8)) {
            setSecIdHigh();
        } else {
            setSecIdFromComm(O_USRID_LAST);
        }

        if (nextPageYes()) {
            processPageForward();
        } else {
            wsMessage = "You are already at the bottom of the page...";
            sendErase = false;
            sendUsrlstScreen();
        }
    }

    // COBOL: PROCESS-PAGE-FORWARD
    private void processPageForward() {
        startbrUserSecFile();

        if (!errFlgOn()) {
            String aid = cics.eibaid();
            if (!"ENTER".equals(aid) && !"PF7".equals(aid) && !"PF3".equals(aid)) {
                readnextUserSecFile();
            }

            if (userSecNotEof() && !errFlgOn()) {
                for (wsIdx = 1; !(wsIdx > 10); wsIdx++) {
                    initializeUserData();
                }
            }

            wsIdx = 1;

            while (!(wsIdx >= 11 || userSecEof || errFlgOn())) {
                readnextUserSecFile();
                if (userSecNotEof() && !errFlgOn()) {
                    populateUserData();
                    wsIdx = wsIdx + 1;
                }
            }

            if (userSecNotEof() && !errFlgOn()) {
                putPageNum(getPageNum() + 1);
                readnextUserSecFile();
                if (userSecNotEof() && !errFlgOn()) {
                    setNextPage(true);
                } else {
                    setNextPage(false);
                }
            } else {
                setNextPage(false);
                if (wsIdx > 1) {
                    putPageNum(getPageNum() + 1);
                }
            }

            endbrUserSecFile();

            setF("PAGENUM", Alpha.get(comm.bytes(), O_PAGE_NUM, 8));
            setF("USRIDIN", " ");
            sendUsrlstScreen();
        }
    }

    // COBOL: PROCESS-PAGE-BACKWARD
    private void processPageBackward() {
        startbrUserSecFile();

        if (!errFlgOn()) {
            String aid = cics.eibaid();
            if (!"ENTER".equals(aid) && !"PF8".equals(aid)) {
                readprevUserSecFile();
            }

            if (userSecNotEof() && !errFlgOn()) {
                for (wsIdx = 1; !(wsIdx > 10); wsIdx++) {
                    initializeUserData();
                }
            }

            wsIdx = 10;

            while (!(wsIdx <= 0 || userSecEof || errFlgOn())) {
                readprevUserSecFile();
                if (userSecNotEof() && !errFlgOn()) {
                    populateUserData();
                    wsIdx = wsIdx - 1;
                }
            }

            if (userSecNotEof() && !errFlgOn()) {
                readprevUserSecFile();
                if (nextPageYes()) {
                    if (userSecNotEof() && !errFlgOn() && getPageNum() > 1) {
                        putPageNum(getPageNum() - 1);
                    } else {
                        putPageNum(1);
                    }
                }
            }

            endbrUserSecFile();

            setF("PAGENUM", Alpha.get(comm.bytes(), O_PAGE_NUM, 8));
            sendUsrlstScreen();
        }
    }

    // COBOL: POPULATE-USER-DATA
    private void populateUserData() {
        if (wsIdx < 1 || wsIdx > 10) {
            return; // WHEN OTHER: CONTINUE
        }
        String n = nn(wsIdx);
        setF("USRID" + n, secStr(S_ID, 8));
        if (wsIdx == 1) {
            System.arraycopy(sec.bytes(), S_ID, comm.bytes(), O_USRID_FIRST, 8);
        }
        if (wsIdx == 10) {
            System.arraycopy(sec.bytes(), S_ID, comm.bytes(), O_USRID_LAST, 8);
        }
        setF("FNAME" + n, secStr(S_FNAME, 20));
        setF("LNAME" + n, secStr(S_LNAME, 20));
        setF("UTYPE" + n, secStr(S_TYPE, 1));
    }

    // COBOL: INITIALIZE-USER-DATA
    private void initializeUserData() {
        if (wsIdx < 1 || wsIdx > 10) {
            return; // WHEN OTHER: CONTINUE
        }
        String n = nn(wsIdx);
        setF("USRID" + n, " ");
        setF("FNAME" + n, " ");
        setF("LNAME" + n, " ");
        setF("UTYPE" + n, " ");
    }

    // COBOL: RETURN-TO-PREV-SCREEN
    private void returnToPrevScreen() {
        if (blankComm(O_TO_PROGRAM, 8)) {
            commPut(O_TO_PROGRAM, 8, "COSGN00C");
        }
        commPut(O_FROM_TRANID, 4, WS_TRANID);
        commPut(O_FROM_PROGRAM, 8, WS_PGMNAME);
        comm.bytes()[O_PGM_CONTEXT] = (byte) '0';
        String to = Alpha.get(comm.bytes(), O_TO_PROGRAM, 8).trim();
        cics.xctl(to, comm.copyOut());
        throw new EndTask();
    }

    // COBOL: SEND-USRLST-SCREEN
    private void sendUsrlstScreen() {
        populateHeaderInfo();

        setF("ERRMSG", wsMessage);

        cics.sendMap(MAP_NAME, MAPSET_NAME, new LinkedHashMap<>(scr), sendErase);
    }

    // COBOL: RECEIVE-USRLST-SCREEN
    private void receiveUsrlstScreen() {
        Map<String, String> in = cics.receiveMap(MAP_NAME, MAPSET_NAME);
        if (in != null) {
            for (Map.Entry<String, String> e : in.entrySet()) {
                if (e.getValue() != null) {
                    setF(e.getKey(), e.getValue());
                }
            }
        }
        wsRespCd = 0;
        wsReasCd = 0;
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo() {
        LocalDateTime now = LocalDateTime.now();

        setF("TITLE01", CCDA_TITLE01);
        setF("TITLE02", CCDA_TITLE02);
        setF("TRNNAME", WS_TRANID);
        setF("PGMNAME", WS_PGMNAME);

        String date = String.format("%02d/%02d/%02d",
                now.getMonthValue(), now.getDayOfMonth(), now.getYear() % 100);
        setF("CURDATE", date);

        String time = String.format("%02d:%02d:%02d",
                now.getHour(), now.getMinute(), now.getSecond());
        setF("CURTIME", time);
    }

    // COBOL: STARTBR-USER-SEC-FILE
    private void startbrUserSecFile() {
        byte[] key = sec.get(S_ID, 8);
        wsRespCd = cics.startBrowse(WS_USRSEC_FILE, key);
        wsReasCd = 0;

        if (wsRespCd == CicsContext.NORMAL) {
            // CONTINUE
        } else if (wsRespCd == CicsContext.NOTFND) {
            userSecEof = true;
            wsMessage = "You are at the top of the page...";
            sendUsrlstScreen();
        } else {
            Display.line("RESP:", Display.binary(wsRespCd, 4, true),
                    "REAS:", Display.binary(wsReasCd, 4, true));
            errFlg = true;
            wsMessage = "Unable to lookup User...";
            sendUsrlstScreen();
        }
    }

    // COBOL: READNEXT-USER-SEC-FILE
    private void readnextUserSecFile() {
        byte[] key = sec.get(S_ID, 8);
        byte[] into = new byte[SEC_LEN];
        wsRespCd = cics.readNext(WS_USRSEC_FILE, key, into);
        wsReasCd = 0;

        if (wsRespCd == CicsContext.NORMAL) {
            sec.copyFrom(into);
        } else if (wsRespCd == CicsContext.ENDFILE) {
            userSecEof = true;
            wsMessage = "You have reached the bottom of the page...";
            sendUsrlstScreen();
        } else {
            Display.line("RESP:", Display.binary(wsRespCd, 4, true),
                    "REAS:", Display.binary(wsReasCd, 4, true));
            errFlg = true;
            wsMessage = "Unable to lookup User...";
            sendUsrlstScreen();
        }
    }

    // COBOL: READPREV-USER-SEC-FILE
    private void readprevUserSecFile() {
        byte[] key = sec.get(S_ID, 8);
        byte[] into = new byte[SEC_LEN];
        wsRespCd = cics.readPrev(WS_USRSEC_FILE, key, into);
        wsReasCd = 0;

        if (wsRespCd == CicsContext.NORMAL) {
            sec.copyFrom(into);
        } else if (wsRespCd == CicsContext.ENDFILE) {
            userSecEof = true;
            wsMessage = "You have reached the top of the page...";
            sendUsrlstScreen();
        } else {
            Display.line("RESP:", Display.binary(wsRespCd, 4, true),
                    "REAS:", Display.binary(wsReasCd, 4, true));
            errFlg = true;
            wsMessage = "Unable to lookup User...";
            sendUsrlstScreen();
        }
    }

    // COBOL: ENDBR-USER-SEC-FILE
    private void endbrUserSecFile() {
        cics.endBrowse(WS_USRSEC_FILE);
    }
}
