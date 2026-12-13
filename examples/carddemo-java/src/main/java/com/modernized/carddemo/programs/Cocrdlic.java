package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Cocrdlic implements CobolProgram {

    // ---- constants (WS-CONSTANTS) ----
    private static final int MAX_SCREEN_LINES = 7;
    private static final String LIT_THISPGM = "COCRDLIC";
    private static final String LIT_THISTRANID = "CCLI";
    private static final String LIT_THISMAPSET = "COCRDLI";
    private static final String LIT_THISMAP = "CCRDLIA";
    private static final String LIT_MENUPGM = "COMEN01C";
    private static final String LIT_MENUMAPSET = "COMEN01";
    private static final String LIT_CARDDTLPGM = "COCRDSLC";
    private static final String LIT_CARDDTLMAPSET = "COCRDSL";
    private static final String LIT_CARDDTLMAP = "CCRDSLA";
    private static final String LIT_CARDUPDPGM = "COCRDUPC";
    private static final String LIT_CARDUPDMAPSET = "COCRDUP";
    private static final String LIT_CARDUPDMAP = "CCRDUPA";
    private static final String LIT_CARD_FILE = "CARDDAT";

    private static final String TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String TITLE02 = "              CardDemo                  ";

    private static final String MSG_INFORM = "TYPE S FOR DETAIL, U TO UPDATE ANY RECORD";
    private static final String MSG_NO_RECORDS = "NO RECORDS FOUND FOR THIS SEARCH CONDITION.";
    private static final String MSG_MORE_THAN_1 = "PLEASE SELECT ONLY ONE RECORD TO VIEW OR UPDATE";
    private static final String MSG_INVALID_ACTION = "INVALID ACTION CODE";

    // CARDDEMO-COMMAREA offsets (length 160)
    private static final int CD_LEN = 160;
    private static final int CD_FROM_TRANID = 0;
    private static final int CD_FROM_PROGRAM = 4;
    private static final int CD_TO_PROGRAM = 16;
    private static final int CD_USER_TYPE = 32;
    private static final int CD_PGM_CONTEXT = 33;
    private static final int CD_CUST_ID = 34;
    private static final int CD_ACCT_ID = 118;
    private static final int CD_CARD_NUM = 130;
    private static final int CD_LAST_MAP = 146;
    private static final int CD_LAST_MAPSET = 153;

    // WS-THIS-PROGCOMMAREA offsets (length 58)
    private static final int PA_LEN = 58;
    private static final int PA_LAST_KEY = 0;
    private static final int PA_LAST_NUM = 0;
    private static final int PA_LAST_ACCT = 16;
    private static final int PA_FIRST_KEY = 27;
    private static final int PA_FIRST_NUM = 27;
    private static final int PA_FIRST_ACCT = 43;
    private static final int PA_SCREEN = 54;
    private static final int PA_LASTPAGE = 55;
    private static final int PA_NEXT = 56;
    private static final int PA_RETURN = 57;

    // card record offsets (150)
    private static final int CARD_NUM = 0;
    private static final int CARD_ACCT = 16;
    private static final int CARD_STATUS = 90;

    // ---- state ----
    private CicsContext cics;
    private int eibcalen;

    private final CobRecord cdemo = new CobRecord(CD_LEN);
    private final CobRecord prog = new CobRecord(PA_LEN);
    private final CobRecord rows = new CobRecord(196);
    private final CobRecord card = new CobRecord(150);

    private int respCd;
    private int reasCd;
    private char inputFlag;
    private char acctFlag;
    private char cardFlag;
    private char protectRows;
    private byte[] sel = new byte[7];
    private byte[] selErr = new byte[7];
    private int idx;
    private int iSelected;
    private byte[] ridKey = new byte[16];
    private int scrnCounter;
    private boolean excludeRecord;
    private boolean moreRecords;
    private String errorMsg = fix("", 75);
    private String infoMsg = fix("", 45);
    private byte[] ccAcctId = new byte[11];
    private byte[] ccCardNum = new byte[16];
    private String ccardAid = "     ";
    private String ccardNextProg = "";
    private String ccardNextMapset = "";
    private String ccardNextMap = "";
    private String ccardErrorMsg = "";
    private final Map<String, String> scr = new LinkedHashMap<>();

    public Cocrdlic() {
    }

    // ---- helpers ----
    private static String fix(String s, int n) {
        if (s.length() >= n) {
            return s.substring(0, n);
        }
        return s + " ".repeat(n - s.length());
    }

    private static boolean allBytes(byte[] b, byte v) {
        for (byte x : b) {
            if (x != v) {
                return false;
            }
        }
        return true;
    }

    private static boolean isNumeric(byte[] b) {
        for (byte x : b) {
            if (x < '0' || x > '9') {
                return false;
            }
        }
        return b.length > 0;
    }

    private static String str(byte[] b) {
        return new String(b, StandardCharsets.ISO_8859_1);
    }

    private boolean errMsgOff() {
        for (int k = 0; k < errorMsg.length(); k++) {
            if (errorMsg.charAt(k) != ' ') {
                return false;
            }
        }
        return true;
    }

    private void setError(String s) {
        errorMsg = fix(s, 75);
    }

    private boolean noInfoMessage() {
        boolean sp = true;
        boolean lv = true;
        for (int k = 0; k < infoMsg.length(); k++) {
            char c = infoMsg.charAt(k);
            if (c != ' ') {
                sp = false;
            }
            if (c != 0) {
                lv = false;
            }
        }
        return sp || lv;
    }

    private String respField(int r) {
        return fix(String.format("%09d", Math.abs(r)), 10);
    }

    private void putOut(String name, String value) {
        boolean allLow = true;
        for (int k = 0; k < value.length(); k++) {
            if (value.charAt(k) != 0) {
                allLow = false;
                break;
            }
        }
        if (allLow) {
            scr.remove(name);
        } else {
            scr.put(name, value);
        }
    }

    // cdemo accessors
    private String fromProgram() {
        return cdemo.getAlpha(CD_FROM_PROGRAM, 8);
    }

    private boolean fromThis() {
        return fromProgram().equals(LIT_THISPGM);
    }

    private boolean pgmEnter() {
        return cdemo.bytes()[CD_PGM_CONTEXT] == '0';
    }

    private boolean pgmReenter() {
        return cdemo.bytes()[CD_PGM_CONTEXT] == '1';
    }

    private void setPgmEnter() {
        cdemo.bytes()[CD_PGM_CONTEXT] = '0';
    }

    private void setUsrTypUser() {
        cdemo.bytes()[CD_USER_TYPE] = 'U';
    }

    // prog accessors
    private boolean firstPage() {
        return prog.bytes()[PA_SCREEN] == '1';
    }

    private void setFirstPage() {
        prog.bytes()[PA_SCREEN] = '1';
    }

    private void setLastPageNotShown() {
        prog.bytes()[PA_LASTPAGE] = '9';
    }

    private boolean lastPageShown() {
        return prog.bytes()[PA_LASTPAGE] == '0';
    }

    private void setLastPageShown() {
        prog.bytes()[PA_LASTPAGE] = '0';
    }

    private boolean nextPageExists() {
        return prog.bytes()[PA_NEXT] == 'Y';
    }

    private boolean nextPageNotExists() {
        return prog.bytes()[PA_NEXT] == 0;
    }

    private void setNextPageExists() {
        prog.bytes()[PA_NEXT] = 'Y';
    }

    private void setNextPageNotExists() {
        prog.bytes()[PA_NEXT] = 0;
    }

    private int screenNum() {
        int c = prog.bytes()[PA_SCREEN];
        return (c >= '0' && c <= '9') ? c - '0' : 0;
    }

    private void setScreenNum(int v) {
        prog.bytes()[PA_SCREEN] = (byte) ('0' + (Math.abs(v) % 10));
    }

    private void initCarddemo() {
        cdemo.fill((byte) ' ');
        Arrays.fill(cdemo.bytes(), CD_PGM_CONTEXT, CD_PGM_CONTEXT + 1, (byte) '0');
        Arrays.fill(cdemo.bytes(), CD_CUST_ID, CD_CUST_ID + 9, (byte) '0');
        Arrays.fill(cdemo.bytes(), CD_ACCT_ID, CD_ACCT_ID + 11, (byte) '0');
        Arrays.fill(cdemo.bytes(), CD_CARD_NUM, CD_CARD_NUM + 16, (byte) '0');
    }

    private void initProg() {
        prog.fill((byte) ' ');
        Arrays.fill(prog.bytes(), PA_LAST_ACCT, PA_LAST_ACCT + 11, (byte) '0');
        Arrays.fill(prog.bytes(), PA_FIRST_ACCT, PA_FIRST_ACCT + 11, (byte) '0');
        prog.bytes()[PA_SCREEN] = '0';
        prog.bytes()[PA_LASTPAGE] = '0';
    }

    // aid
    private boolean aidIs(String s) {
        return ccardAid.equals(fix(s, 5));
    }

    private void setAid(String s) {
        ccardAid = fix(s, 5);
    }

    // rows
    private int rowOff(int i) {
        return (i - 1) * 28;
    }

    private boolean eachCardLowValues(int i) {
        byte[] b = rows.get(rowOff(i), 28);
        return allBytes(b, (byte) 0);
    }

    // 88-levels on select
    private boolean viewRequestedOn() {
        return iSelected >= 1 && iSelected <= 7 && sel[iSelected - 1] == 'S';
    }

    private boolean updateRequestedOn() {
        return iSelected >= 1 && iSelected <= 7 && sel[iSelected - 1] == 'U';
    }

    private boolean inputError() {
        return inputFlag == '1';
    }

    private boolean inputOk() {
        return inputFlag == '0' || inputFlag == ' ' || inputFlag == 0;
    }

    // ---- entry ----
    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        p0000Main();
    }

    // COBOL: 0000-MAIN
    private void p0000Main() {
        eibcalen = cics.eibcalen();
        // INITIALIZE CC-WORK-AREA WS-MISC-STORAGE WS-COMMAREA
        ccardAid = "     ";
        ccardNextProg = "";
        ccardNextMapset = "";
        ccardNextMap = "";
        ccardErrorMsg = "";
        Arrays.fill(ccAcctId, (byte) ' ');
        Arrays.fill(ccCardNum, (byte) ' ');
        respCd = 0;
        reasCd = 0;
        inputFlag = ' ';
        acctFlag = ' ';
        cardFlag = ' ';
        protectRows = ' ';
        Arrays.fill(sel, (byte) ' ');
        Arrays.fill(selErr, (byte) ' ');
        idx = 0;
        iSelected = 0;
        Arrays.fill(ridKey, (byte) ' ');
        scrnCounter = 0;
        excludeRecord = false;
        moreRecords = false;
        infoMsg = fix("", 45);
        rows.fill((byte) 0);
        card.fill((byte) ' ');
        scr.clear();
        initCarddemo();
        initProg();

        setError("");

        if (eibcalen == 0) {
            initCarddemo();
            initProg();
            cdemo.putAlpha(CD_FROM_TRANID, 4, LIT_THISTRANID);
            cdemo.putAlpha(CD_FROM_PROGRAM, 8, LIT_THISPGM);
            setUsrTypUser();
            setPgmEnter();
            cdemo.putAlpha(CD_LAST_MAP, 7, LIT_THISMAP);
            cdemo.putAlpha(CD_LAST_MAPSET, 7, LIT_THISMAPSET);
            setFirstPage();
            setLastPageNotShown();
        } else {
            byte[] ca = cics.commarea();
            int n1 = Math.min(CD_LEN, ca.length);
            System.arraycopy(ca, 0, cdemo.bytes(), 0, n1);
            if (ca.length > CD_LEN) {
                int n2 = Math.min(PA_LEN, ca.length - CD_LEN);
                System.arraycopy(ca, CD_LEN, prog.bytes(), 0, n2);
            }
        }

        if (pgmEnter() && !fromThis()) {
            initProg();
            setPgmEnter();
            cdemo.putAlpha(CD_LAST_MAP, 7, LIT_THISMAP);
            setFirstPage();
            setLastPageNotShown();
        }

        yyyyStorePfkey();

        if (eibcalen > 0 && fromThis()) {
            p2000ReceiveMap();
        }

        boolean pfkValid = false;
        if (aidIs("ENTER") || aidIs("PFK03") || aidIs("PFK07") || aidIs("PFK08")) {
            pfkValid = true;
        }
        if (!pfkValid) {
            setAid("ENTER");
        }

        if (aidIs("PFK03") && fromThis()) {
            cdemo.putAlpha(CD_FROM_TRANID, 4, LIT_THISTRANID);
            cdemo.putAlpha(CD_FROM_PROGRAM, 8, LIT_THISPGM);
            setUsrTypUser();
            setPgmEnter();
            cdemo.putAlpha(CD_LAST_MAPSET, 7, LIT_THISMAPSET);
            cdemo.putAlpha(CD_LAST_MAP, 7, LIT_THISMAP);
            cdemo.putAlpha(CD_TO_PROGRAM, 8, LIT_MENUPGM);
            ccardNextMapset = LIT_MENUMAPSET;
            ccardNextMap = LIT_THISMAP;
            setError("PF03 PRESSED.EXITING");
            setPgmEnter();
            cics.xctl(LIT_MENUPGM, cdemo.copyOut());
            return;
        }

        if (!aidIs("PFK08")) {
            setLastPageNotShown();
        }

        if (inputError()) {
            ccardErrorMsg = errorMsg;
            cdemo.putAlpha(CD_FROM_PROGRAM, 8, LIT_THISPGM);
            cdemo.putAlpha(CD_LAST_MAPSET, 7, LIT_THISMAPSET);
            cdemo.putAlpha(CD_LAST_MAP, 7, LIT_THISMAP);
            ccardNextProg = LIT_THISPGM;
            ccardNextMapset = LIT_THISMAPSET;
            ccardNextMap = LIT_THISMAP;
            if (acctFlag != '0' && cardFlag != '0') {
                p9000ReadForward();
            }
            p1000SendMap();
            commonReturn();
            return;
        } else if (aidIs("PFK07") && firstPage()) {
            Alpha.move(ridKey, 0, 16, prog.get(PA_FIRST_NUM, 16));
            p9000ReadForward();
            p1000SendMap();
            commonReturn();
            return;
        } else if (aidIs("PFK03") || (pgmReenter() && !fromThis())) {
            initCarddemo();
            initProg();
            cdemo.putAlpha(CD_FROM_TRANID, 4, LIT_THISTRANID);
            cdemo.putAlpha(CD_FROM_PROGRAM, 8, LIT_THISPGM);
            setUsrTypUser();
            setPgmEnter();
            cdemo.putAlpha(CD_LAST_MAP, 7, LIT_THISMAP);
            cdemo.putAlpha(CD_LAST_MAPSET, 7, LIT_THISMAPSET);
            setFirstPage();
            setLastPageNotShown();
            Alpha.move(ridKey, 0, 16, prog.get(PA_FIRST_NUM, 16));
            p9000ReadForward();
            p1000SendMap();
            commonReturn();
            return;
        } else if (aidIs("PFK08") && nextPageExists()) {
            Alpha.move(ridKey, 0, 16, prog.get(PA_LAST_NUM, 16));
            setScreenNum(screenNum() + 1);
            p9000ReadForward();
            p1000SendMap();
            commonReturn();
            return;
        } else if (aidIs("PFK07") && !firstPage()) {
            Alpha.move(ridKey, 0, 16, prog.get(PA_FIRST_NUM, 16));
            setScreenNum(screenNum() - 1);
            p9100ReadBackwards();
            p1000SendMap();
            commonReturn();
            return;
        } else if (aidIs("ENTER") && viewRequestedOn() && fromThis()) {
            cdemo.putAlpha(CD_FROM_TRANID, 4, LIT_THISTRANID);
            cdemo.putAlpha(CD_FROM_PROGRAM, 8, LIT_THISPGM);
            setUsrTypUser();
            setPgmEnter();
            cdemo.putAlpha(CD_LAST_MAPSET, 7, LIT_THISMAPSET);
            cdemo.putAlpha(CD_LAST_MAP, 7, LIT_THISMAP);
            ccardNextProg = LIT_CARDDTLPGM;
            ccardNextMapset = LIT_CARDDTLMAPSET;
            ccardNextMap = LIT_CARDDTLMAP;
            cdemo.putAlpha(CD_ACCT_ID, 11, rows.get(rowOff(iSelected), 11));
            cdemo.putAlpha(CD_CARD_NUM, 16, rows.get(rowOff(iSelected) + 11, 16));
            cics.xctl(ccardNextProg, cdemo.copyOut());
            return;
        } else if (aidIs("ENTER") && updateRequestedOn() && fromThis()) {
            cdemo.putAlpha(CD_FROM_TRANID, 4, LIT_THISTRANID);
            cdemo.putAlpha(CD_FROM_PROGRAM, 8, LIT_THISPGM);
            setUsrTypUser();
            setPgmEnter();
            cdemo.putAlpha(CD_LAST_MAPSET, 7, LIT_THISMAPSET);
            cdemo.putAlpha(CD_LAST_MAP, 7, LIT_THISMAP);
            ccardNextProg = LIT_CARDUPDPGM;
            ccardNextMapset = LIT_CARDUPDMAPSET;
            ccardNextMap = LIT_CARDUPDMAP;
            cdemo.putAlpha(CD_ACCT_ID, 11, rows.get(rowOff(iSelected), 11));
            cdemo.putAlpha(CD_CARD_NUM, 16, rows.get(rowOff(iSelected) + 11, 16));
            cics.xctl(ccardNextProg, cdemo.copyOut());
            return;
        } else {
            Alpha.move(ridKey, 0, 16, prog.get(PA_FIRST_NUM, 16));
            p9000ReadForward();
            p1000SendMap();
            commonReturn();
            return;
        }
    }

    // COBOL: COMMON-RETURN
    private void commonReturn() {
        cdemo.putAlpha(CD_FROM_TRANID, 4, LIT_THISTRANID);
        cdemo.putAlpha(CD_FROM_PROGRAM, 8, LIT_THISPGM);
        cdemo.putAlpha(CD_LAST_MAPSET, 7, LIT_THISMAPSET);
        cdemo.putAlpha(CD_LAST_MAP, 7, LIT_THISMAP);
        byte[] wsCommarea = new byte[2000];
        Arrays.fill(wsCommarea, (byte) ' ');
        System.arraycopy(cdemo.bytes(), 0, wsCommarea, 0, CD_LEN);
        System.arraycopy(prog.bytes(), 0, wsCommarea, CD_LEN, PA_LEN);
        cics.returnTo(LIT_THISTRANID, wsCommarea);
    }

    // COBOL: 1000-SEND-MAP
    private void p1000SendMap() {
        p1100ScreenInit();
        p1200ScreenArrayInit();
        p1250SetupArrayAttribs();
        p1300SetupScreenAttrs();
        p1400SetupMessage();
        p1500SendScreen();
    }

    // COBOL: 1100-SCREEN-INIT
    private void p1100ScreenInit() {
        scr.clear();
        LocalDateTime now = LocalDateTime.now();
        putOut("TITLE01", TITLE01);
        putOut("TITLE02", TITLE02);
        putOut("TRNNAME", LIT_THISTRANID);
        putOut("PGMNAME", LIT_THISPGM);
        String mm = String.format("%02d", now.getMonthValue());
        String dd = String.format("%02d", now.getDayOfMonth());
        String yy = String.format("%02d", now.getYear() % 100);
        putOut("CURDATE", mm + "/" + dd + "/" + yy);
        String hh = String.format("%02d", now.getHour());
        String mi = String.format("%02d", now.getMinute());
        String ss = String.format("%02d", now.getSecond());
        putOut("CURTIME", hh + ":" + mi + ":" + ss);
        putOut("PAGENO", fix(String.valueOf((char) prog.bytes()[PA_SCREEN]), 3));
        infoMsg = fix("", 45); // SET WS-NO-INFO-MESSAGE
        putOut("INFOMSG", infoMsg);
        scr.put("INFOMSGC", "<"); // DFHBMDAR
    }

    // COBOL: 1200-SCREEN-ARRAY-INIT
    private void p1200ScreenArrayInit() {
        for (int i = 1; i <= 7; i++) {
            if (eachCardLowValues(i)) {
                continue;
            }
            putOut("CRDSEL" + i, String.valueOf((char) (sel[i - 1] & 0xFF)));
            putOut("ACCTNO" + i, rows.getAlpha(rowOff(i), 11));
            putOut("CRDNUM" + i, rows.getAlpha(rowOff(i) + 11, 16));
            putOut("CRDSTS" + i, rows.getAlpha(rowOff(i) + 27, 1));
        }
    }

    // COBOL: 1250-SETUP-ARRAY-ATTRIBS
    private void p1250SetupArrayAttribs() {
        for (int i = 1; i <= 7; i++) {
            if (eachCardLowValues(i) || protectRows == '1') {
                scr.put("CRDSEL" + i + "A", i == 1 ? "/" : "-"); // DFHBMPRF / DFHBMPRO
            } else {
                if (selErr[i - 1] == '1') {
                    scr.put("CRDSEL" + i + "C", "2"); // DFHRED
                    if (i == 1) {
                        byte s = sel[0];
                        if (s == ' ' || s == 0) {
                            putOut("CRDSEL1", "*");
                        }
                    } else {
                        scr.put("CRDSEL" + i + "L", "-1");
                    }
                }
                scr.put("CRDSEL" + i + "A", "A"); // DFHBMFSE
            }
        }
    }

    // COBOL: 1300-SETUP-SCREEN-ATTRS
    private void p1300SetupScreenAttrs() {
        if (eibcalen == 0 || (pgmEnter() && fromProgram().equals(LIT_MENUPGM))) {
            // CONTINUE
        } else {
            if (acctFlag == '1' || acctFlag == '0') {
                putOut("ACCTSID", str(ccAcctId));
                scr.put("ACCTSIDA", "A");
            } else if (allBytes(cdemo.get(CD_ACCT_ID, 11), (byte) '0')) {
                scr.remove("ACCTSID");
            } else {
                putOut("ACCTSID", cdemo.getAlpha(CD_ACCT_ID, 11));
                scr.put("ACCTSIDA", "A");
            }

            if (cardFlag == '1' || cardFlag == '0') {
                putOut("CARDSID", str(ccCardNum));
                scr.put("CARDSIDA", "A");
            } else if (allBytes(cdemo.get(CD_CARD_NUM, 16), (byte) '0')) {
                scr.remove("CARDSID");
            } else {
                putOut("CARDSID", cdemo.getAlpha(CD_CARD_NUM, 16));
                scr.put("CARDSIDA", "A");
            }
        }

        if (acctFlag == '0') {
            scr.put("ACCTSIDC", "2");
            scr.put("ACCTSIDL", "-1");
        }
        if (cardFlag == '0') {
            scr.put("CARDSIDC", "2");
            scr.put("CARDSIDL", "-1");
        }
        if (inputOk()) {
            scr.put("ACCTSIDL", "-1");
        }
    }

    // COBOL: 1400-SETUP-MESSAGE
    private void p1400SetupMessage() {
        if (acctFlag == '0' || cardFlag == '0') {
            // CONTINUE
        } else if (aidIs("PFK07") && firstPage()) {
            setError("NO PREVIOUS PAGES TO DISPLAY");
        } else if (aidIs("PFK08") && nextPageNotExists() && lastPageShown()) {
            setError("NO MORE PAGES TO DISPLAY");
        } else if (aidIs("PFK08") && nextPageNotExists()) {
            infoMsg = fix(MSG_INFORM, 45);
            if (!lastPageShown() && nextPageNotExists()) {
                setLastPageShown();
            }
        } else if (noInfoMessage() || nextPageExists()) {
            infoMsg = fix(MSG_INFORM, 45);
        } else {
            infoMsg = fix("", 45);
        }

        putOut("ERRMSG", fix(errorMsg, 78));

        if (!noInfoMessage() && !errorMsg.equals(fix(MSG_NO_RECORDS, 75))) {
            putOut("INFOMSG", infoMsg);
            scr.put("INFOMSGC", "7"); // DFHNEUTR
        }
    }

    // COBOL: 1500-SEND-SCREEN
    private void p1500SendScreen() {
        cics.sendMap(LIT_THISMAP, LIT_THISMAPSET, new LinkedHashMap<>(scr), true);
    }

    // COBOL: 2000-RECEIVE-MAP
    private void p2000ReceiveMap() {
        p2100ReceiveScreen();
        p2200EditInputs();
    }

    private byte[] recv(Map<String, String> m, String name, int len) {
        byte[] out = new byte[len];
        String v = (m == null) ? null : m.get(name);
        if (v == null || v.isEmpty()) {
            Arrays.fill(out, (byte) 0);
        } else {
            Arrays.fill(out, (byte) ' ');
            byte[] b = v.getBytes(StandardCharsets.ISO_8859_1);
            System.arraycopy(b, 0, out, 0, Math.min(len, b.length));
        }
        return out;
    }

    // COBOL: 2100-RECEIVE-SCREEN
    private void p2100ReceiveScreen() {
        Map<String, String> m = cics.receiveMap(LIT_THISMAP, LIT_THISMAPSET);
        ccAcctId = recv(m, "ACCTSID", 11);
        ccCardNum = recv(m, "CARDSID", 16);
        for (int i = 1; i <= 7; i++) {
            sel[i - 1] = recv(m, "CRDSEL" + i, 1)[0];
        }
    }

    // COBOL: 2200-EDIT-INPUTS
    private void p2200EditInputs() {
        inputFlag = '0';
        protectRows = '0';
        p2210EditAccount();
        p2220EditCard();
        p2250EditArray();
    }

    // COBOL: 2210-EDIT-ACCOUNT
    private void p2210EditAccount() {
        acctFlag = ' ';
        if (allBytes(ccAcctId, (byte) 0) || allBytes(ccAcctId, (byte) ' ')
                || allBytes(ccAcctId, (byte) '0')) {
            acctFlag = ' ';
            Arrays.fill(cdemo.bytes(), CD_ACCT_ID, CD_ACCT_ID + 11, (byte) '0');
            return;
        }
        if (!isNumeric(ccAcctId)) {
            inputFlag = '1';
            acctFlag = '0';
            protectRows = '1';
            setError("ACCOUNT FILTER,IF SUPPLIED MUST BE A 11 DIGIT NUMBER");
            Arrays.fill(cdemo.bytes(), CD_ACCT_ID, CD_ACCT_ID + 11, (byte) '0');
        } else {
            cdemo.putAlpha(CD_ACCT_ID, 11, ccAcctId);
            acctFlag = '1';
        }
    }

    // COBOL: 2220-EDIT-CARD
    private void p2220EditCard() {
        cardFlag = ' ';
        if (allBytes(ccCardNum, (byte) 0) || allBytes(ccCardNum, (byte) ' ')
                || allBytes(ccCardNum, (byte) '0')) {
            cardFlag = ' ';
            Arrays.fill(cdemo.bytes(), CD_CARD_NUM, CD_CARD_NUM + 16, (byte) '0');
            return;
        }
        if (!isNumeric(ccCardNum)) {
            inputFlag = '1';
            cardFlag = '0';
            protectRows = '1';
            if (errMsgOff()) {
                setError("CARD ID FILTER,IF SUPPLIED MUST BE A 16 DIGIT NUMBER");
            }
            Arrays.fill(cdemo.bytes(), CD_CARD_NUM, CD_CARD_NUM + 16, (byte) '0');
        } else {
            cdemo.putAlpha(CD_CARD_NUM, 16, ccCardNum);
            cardFlag = '1';
        }
    }

    // COBOL: 2250-EDIT-ARRAY
    private void p2250EditArray() {
        if (inputError()) {
            return;
        }
        int count = idx;
        for (byte b : sel) {
            if (b == 'S' || b == 'U') {
                count++;
            }
        }
        idx = count;

        if (idx > 1) {
            inputFlag = '1';
            setError(MSG_MORE_THAN_1);
            for (int k = 0; k < 7; k++) {
                selErr[k] = (byte) ((sel[k] == 'S' || sel[k] == 'U') ? '1' : '0');
            }
        }

        iSelected = 0;
        for (idx = 1; idx <= 7; idx++) {
            byte s = sel[idx - 1];
            if (s == 'S' || s == 'U') {
                iSelected = idx;
                if (errorMsg.equals(fix(MSG_MORE_THAN_1, 75))) {
                    selErr[idx - 1] = '1';
                }
            } else if (s == ' ' || s == 0) {
                // CONTINUE
            } else {
                inputFlag = '1';
                selErr[idx - 1] = '1';
                if (errMsgOff()) {
                    setError(MSG_INVALID_ACTION);
                }
            }
        }
    }

    private void fileError() {
        String m = fix("File Error:", 12)
                + fix("READ", 8)
                + " on "
                + fix("CARDDAT ", 9)
                + " returned RESP "
                + respField(respCd)
                + ",RESP2 "
                + respField(reasCd)
                + fix("", 5);
        setError(m);
    }

    // COBOL: 9000-READ-FORWARD
    private void p9000ReadForward() {
        rows.fill((byte) 0);

        respCd = cics.startBrowse(LIT_CARD_FILE, ridKey);

        scrnCounter = 0;
        setNextPageExists();
        moreRecords = true;

        while (moreRecords) {
            respCd = cics.readNext(LIT_CARD_FILE, ridKey, card.bytes());

            if (respCd == CicsContext.NORMAL || respCd == CicsContext.DUPREC) {
                p9500FilterRecords();

                if (!excludeRecord) {
                    scrnCounter++;
                    int off = rowOff(scrnCounter);
                    rows.putAlpha(off + 11, 16, card.get(CARD_NUM, 16));
                    rows.putAlpha(off, 11, card.get(CARD_ACCT, 11));
                    rows.putAlpha(off + 27, 1, card.get(CARD_STATUS, 1));

                    if (scrnCounter == 1) {
                        prog.putAlpha(PA_FIRST_ACCT, 11, card.get(CARD_ACCT, 11));
                        prog.putAlpha(PA_FIRST_NUM, 16, card.get(CARD_NUM, 16));
                        if (screenNum() == 0) {
                            setScreenNum(screenNum() + 1);
                        }
                    }
                }

                if (scrnCounter == MAX_SCREEN_LINES) {
                    moreRecords = false;
                    prog.putAlpha(PA_LAST_ACCT, 11, card.get(CARD_ACCT, 11));
                    prog.putAlpha(PA_LAST_NUM, 16, card.get(CARD_NUM, 16));

                    respCd = cics.readNext(LIT_CARD_FILE, ridKey, card.bytes());

                    if (respCd == CicsContext.NORMAL || respCd == CicsContext.DUPREC) {
                        setNextPageExists();
                        prog.putAlpha(PA_LAST_ACCT, 11, card.get(CARD_ACCT, 11));
                        prog.putAlpha(PA_LAST_NUM, 16, card.get(CARD_NUM, 16));
                    } else if (respCd == CicsContext.ENDFILE) {
                        setNextPageNotExists();
                        if (errMsgOff()) {
                            setError("NO MORE RECORDS TO SHOW");
                        }
                    } else {
                        moreRecords = false;
                        fileError();
                    }
                }
            } else if (respCd == CicsContext.ENDFILE) {
                moreRecords = false;
                setNextPageNotExists();
                prog.putAlpha(PA_LAST_ACCT, 11, card.get(CARD_ACCT, 11));
                prog.putAlpha(PA_LAST_NUM, 16, card.get(CARD_NUM, 16));
                if (errMsgOff()) {
                    setError("NO MORE RECORDS TO SHOW");
                }
                if (screenNum() == 1 && scrnCounter == 0) {
                    setError(MSG_NO_RECORDS);
                }
            } else {
                moreRecords = false;
                fileError();
            }
        }

        cics.endBrowse(LIT_CARD_FILE);
    }

    // COBOL: 9100-READ-BACKWARDS
    private void p9100ReadBackwards() {
        rows.fill((byte) 0);

        prog.putAlpha(PA_LAST_KEY, 27, prog.get(PA_FIRST_KEY, 27));

        respCd = cics.startBrowse(LIT_CARD_FILE, ridKey);

        scrnCounter = MAX_SCREEN_LINES + 1;
        setNextPageExists();
        moreRecords = true;

        respCd = cics.readPrev(LIT_CARD_FILE, ridKey, card.bytes());

        if (respCd == CicsContext.NORMAL || respCd == CicsContext.DUPREC) {
            scrnCounter--;
        } else {
            moreRecords = false;
            fileError();
            // GO TO 9100-READ-BACKWARDS-EXIT
            cics.endBrowse(LIT_CARD_FILE);
            return;
        }

        while (moreRecords) {
            respCd = cics.readPrev(LIT_CARD_FILE, ridKey, card.bytes());

            if (respCd == CicsContext.NORMAL || respCd == CicsContext.DUPREC) {
                p9500FilterRecords();
                if (!excludeRecord) {
                    int off = rowOff(scrnCounter);
                    rows.putAlpha(off + 11, 16, card.get(CARD_NUM, 16));
                    rows.putAlpha(off, 11, card.get(CARD_ACCT, 11));
                    rows.putAlpha(off + 27, 1, card.get(CARD_STATUS, 1));

                    scrnCounter--;
                    if (scrnCounter == 0) {
                        moreRecords = false;
                        prog.putAlpha(PA_FIRST_ACCT, 11, card.get(CARD_ACCT, 11));
                        prog.putAlpha(PA_FIRST_NUM, 16, card.get(CARD_NUM, 16));
                    }
                }
            } else {
                moreRecords = false;
                fileError();
            }
        }

        // COBOL: 9100-READ-BACKWARDS-EXIT
        cics.endBrowse(LIT_CARD_FILE);
    }

    // COBOL: 9500-FILTER-RECORDS
    private void p9500FilterRecords() {
        excludeRecord = false;

        if (acctFlag == '1') {
            if (!card.getAlpha(CARD_ACCT, 11).equals(str(ccAcctId))) {
                excludeRecord = true;
                return;
            }
        }

        if (cardFlag == '1') {
            if (!card.getAlpha(CARD_NUM, 16).equals(str(ccCardNum))) {
                excludeRecord = true;
                return;
            }
        }
    }

    // COBOL: YYYY-STORE-PFKEY
    private void yyyyStorePfkey() {
        String aid = cics.eibaid();
        if (aid == null) {
            return;
        }
        String a = aid.trim().toUpperCase();
        if (a.equals("ENTER")) {
            setAid("ENTER");
        } else if (a.equals("CLEAR")) {
            setAid("CLEAR");
        } else if (a.equals("PA1")) {
            setAid("PA1");
        } else if (a.equals("PA2")) {
            setAid("PA2");
        } else if (a.startsWith("PF")) {
            String digits = a.replaceAll("[^0-9]", "");
            if (!digits.isEmpty()) {
                int n = Integer.parseInt(digits);
                if (n >= 1 && n <= 24) {
                    int k = n > 12 ? n - 12 : n;
                    setAid("PFK" + String.format("%02d", k));
                }
            }
        }
    }
}
