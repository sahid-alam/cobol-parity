package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * COCRDSLC - Accept and process credit card detail request (CICS, transaction CCDL).
 * Map field keys: field name without I/O suffix (e.g. "ACCTSID"); attribute bytes use the
 * field name plus the attribute letter ("ACCTSIDA", "ACCTSIDL", "ACCTSIDC", "INFOMSGC").
 */
public final class Cocrdslc implements CobolProgram {

    // ---- literals ----
    private static final String LIT_THISPGM = "COCRDSLC";
    private static final String LIT_THISTRANID = "CCDL";
    private static final String LIT_THISMAPSET = "COCRDSL";
    private static final String LIT_THISMAP = "CCRDSLA";
    private static final String LIT_CCLISTPGM = "COCRDLIC";
    private static final String LIT_CCLISTMAPSET = "COCRDLI";
    private static final String LIT_MENUPGM = "COMEN01C";
    private static final String LIT_MENUTRANID = "CM00";
    private static final String LIT_CARDFILENAME = "CARDDAT";

    private static final String TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String TITLE02 = "              CardDemo                  ";

    private static final String MSG_FOUND = "   Displaying requested details";
    private static final String MSG_PROMPT_INPUT = "Please enter Account and Card Number";

    // attribute / color bytes
    private static final String DFHBMPRF = String.valueOf((char) 0x60);
    private static final String DFHBMFSE = String.valueOf((char) 0x01);
    private static final String DFHDFCOL = String.valueOf((char) 0x00);
    private static final String DFHRED = String.valueOf((char) 0xF2);
    private static final String DFHNEUTR = String.valueOf((char) 0xF7);
    private static final String DFHBMDAR = String.valueOf((char) 0x4C);

    // ---- CARDDEMO-COMMAREA offsets (length 160) ----
    private static final int CA_LEN = 160;
    private static final int PC_LEN = 12;
    private static final int FROM_TRANID = 0;     // X(4)
    private static final int FROM_PROGRAM = 4;    // X(8)
    private static final int TO_TRANID = 12;      // X(4)
    private static final int TO_PROGRAM = 16;     // X(8)
    private static final int USER_TYPE = 32;      // X(1)
    private static final int PGM_CONTEXT = 33;    // 9(1)
    private static final int CUST_ID = 34;        // 9(9)
    private static final int ACCT_ID = 118;       // 9(11)
    private static final int CARD_NUM = 130;      // 9(16)
    private static final int LAST_MAP = 146;      // X(7)
    private static final int LAST_MAPSET = 153;   // X(7)

    // ---- working storage ----
    private CobRecord ws = new CobRecord(CA_LEN);            // CARDDEMO-COMMAREA
    private CobRecord thisProg = new CobRecord(PC_LEN);      // WS-THIS-PROGCOMMAREA
    private char wsInputFlag = ' ';
    private char wsEditAcctFlag = ' ';
    private char wsEditCardFlag = ' ';
    private String wsReturnMsg = pad("", 75);
    private String wsInfoMsg = pad("", 40);
    private String ccardAid = pad("", 5);
    private String ccAcctId = pad("", 11);
    private String ccCardNum = pad("", 16);
    private String ccardErrorMsg = pad("", 75);
    private String ccardNextProg = pad("", 8);
    private String ccardNextMapset = pad("", 7);
    private String ccardNextMap = pad("", 7);
    private byte[] cardRecord = new byte[150];
    private String abendCode = pad("", 4);
    private String abendCulprit = pad("", 8);
    private String abendReason = pad("", 50);
    private String abendMsg = pad("", 72);
    private int wsRespCd = 0;
    private int wsReasCd = 0;
    private Map<String, String> out = new LinkedHashMap<>();
    private CicsContext cics;
    private boolean pfkValid;

    public Cocrdslc() {
    }

    // COBOL: 0000-MAIN (with HANDLE ABEND LABEL(ABEND-ROUTINE))
    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        try {
            p0000Main();
        } catch (RuntimeException e) {
            abendRoutine();
        }
    }

    // COBOL: 0000-MAIN
    private void p0000Main() {
        // INITIALIZE CC-WORK-AREA WS-MISC-STORAGE WS-COMMAREA
        ccardAid = pad("", 5);
        ccardNextProg = pad("", 8);
        ccardNextMapset = pad("", 7);
        ccardNextMap = pad("", 7);
        ccardErrorMsg = pad("", 75);
        ccAcctId = pad("", 11);
        ccCardNum = pad("", 16);
        wsInputFlag = ' ';
        wsEditAcctFlag = ' ';
        wsEditCardFlag = ' ';
        wsReturnMsg = pad("", 75);
        wsInfoMsg = pad("", 40);
        wsRespCd = 0;
        wsReasCd = 0;
        out = new LinkedHashMap<>();
        ws.fill((byte) ' ');
        thisProg.fill((byte) ' ');

        // SET WS-RETURN-MSG-OFF TO TRUE
        wsReturnMsg = pad("", 75);

        int eibcalen = cics.eibcalen();
        if (eibcalen == 0
                || (ws.getAlpha(FROM_PROGRAM, 8).equals(pad(LIT_MENUPGM, 8)) && !pgmReenter())) {
            initCommarea();
            thisProg.fill((byte) ' ');
        } else {
            byte[] ca = cics.commarea();
            if (ca == null) {
                ca = new byte[0];
            }
            int n1 = Math.min(CA_LEN, ca.length);
            for (int i = 0; i < n1; i++) {
                ws.bytes()[i] = ca[i];
            }
            if (ca.length > CA_LEN) {
                int n2 = Math.min(PC_LEN, ca.length - CA_LEN);
                for (int i = 0; i < n2; i++) {
                    thisProg.bytes()[i] = ca[CA_LEN + i];
                }
            }
        }

        yyyyStorePfkey();

        pfkValid = false;
        if (ccardAid.equals("ENTER") || ccardAid.equals("PFK03")) {
            pfkValid = true;
        }
        if (!pfkValid) {
            ccardAid = "ENTER";
        }

        if (ccardAid.equals("PFK03")) {
            if (isLowOrSpaces(FROM_TRANID, 4)) {
                ws.putAlpha(TO_TRANID, 4, LIT_MENUTRANID);
            } else {
                ws.putAlpha(TO_TRANID, 4, ws.getAlpha(FROM_TRANID, 4));
            }
            if (isLowOrSpaces(FROM_PROGRAM, 8)) {
                ws.putAlpha(TO_PROGRAM, 8, LIT_MENUPGM);
            } else {
                ws.putAlpha(TO_PROGRAM, 8, ws.getAlpha(FROM_PROGRAM, 8));
            }
            ws.putAlpha(FROM_TRANID, 4, LIT_THISTRANID);
            ws.putAlpha(FROM_PROGRAM, 8, LIT_THISPGM);
            ws.putAlpha(USER_TYPE, 1, "U");
            ws.putAlpha(PGM_CONTEXT, 1, "0");
            ws.putAlpha(LAST_MAPSET, 7, LIT_THISMAPSET);
            ws.putAlpha(LAST_MAP, 7, LIT_THISMAP);
            cics.xctl(ws.getAlpha(TO_PROGRAM, 8).trim(), ws.copyOut());
            return;
        } else if (pgmEnter() && ws.getAlpha(FROM_PROGRAM, 8).equals(pad(LIT_CCLISTPGM, 8))) {
            wsInputFlag = '0';
            ccAcctId = ws.getAlpha(ACCT_ID, 11);
            ccCardNum = ws.getAlpha(CARD_NUM, 16);
            p9000ReadData();
            p1000SendMap();
            commonReturn();
            return;
        } else if (pgmEnter()) {
            p1000SendMap();
            commonReturn();
            return;
        } else if (pgmReenter()) {
            p2000ProcessInputs();
            if (inputError()) {
                p1000SendMap();
                commonReturn();
                return;
            } else {
                p9000ReadData();
                p1000SendMap();
                commonReturn();
                return;
            }
        } else {
            abendCulprit = pad(LIT_THISPGM, 8);
            abendCode = "0001";
            abendReason = pad("", 50);
            wsReturnMsg = pad("UNEXPECTED DATA SCENARIO", 75);
            sendPlainText();
            return;
        }
    }

    // COBOL: COMMON-RETURN
    private void commonReturn() {
        ccardErrorMsg = wsReturnMsg;
        byte[] wsCommarea = new byte[2000];
        java.util.Arrays.fill(wsCommarea, (byte) ' ');
        System.arraycopy(ws.bytes(), 0, wsCommarea, 0, CA_LEN);
        System.arraycopy(thisProg.bytes(), 0, wsCommarea, CA_LEN, PC_LEN);
        cics.returnTo(LIT_THISTRANID, wsCommarea);
    }

    // COBOL: 1000-SEND-MAP
    private void p1000SendMap() {
        p1100ScreenInit();
        p1200SetupScreenVars();
        p1300SetupScreenAttrs();
        p1400SendScreen();
    }

    // COBOL: 1100-SCREEN-INIT
    private void p1100ScreenInit() {
        out = new LinkedHashMap<>();
        LocalDateTime now = LocalDateTime.now();
        out.put("TITLE01", pad(TITLE01, 40));
        out.put("TITLE02", pad(TITLE02, 40));
        out.put("TRNNAME", pad(LIT_THISTRANID, 4));
        out.put("PGMNAME", pad(LIT_THISPGM, 8));
        out.put("CURDATE", String.format("%02d/%02d/%02d",
                now.getMonthValue(), now.getDayOfMonth(), now.getYear() % 100));
        out.put("CURTIME", String.format("%02d:%02d:%02d",
                now.getHour(), now.getMinute(), now.getSecond()));
    }

    // COBOL: 1200-SETUP-SCREEN-VARS
    private void p1200SetupScreenVars() {
        if (cics.eibcalen() == 0) {
            wsInfoMsg = pad(MSG_PROMPT_INPUT, 40);
        } else {
            if (numIsZero(ACCT_ID, 11)) {
                out.put("ACCTSID", lowValues(11));
            } else {
                out.put("ACCTSID", pad(ccAcctId, 11));
            }
            if (numIsZero(CARD_NUM, 16)) {
                out.put("CARDSID", lowValues(16));
            } else {
                out.put("CARDSID", pad(ccCardNum, 16));
            }
            if (wsInfoMsg.equals(pad(MSG_FOUND, 40))) {
                String name = Alpha.get(cardRecord, 30, 50);
                String expiry = Alpha.get(cardRecord, 80, 10);
                String status = Alpha.get(cardRecord, 90, 1);
                out.put("CRDNAME", name);
                out.put("EXPMON", expiry.substring(5, 7));
                out.put("EXPYEAR", expiry.substring(0, 4));
                out.put("CRDSTCD", status);
            }
        }
        if (noInfoMessage()) {
            wsInfoMsg = pad(MSG_PROMPT_INPUT, 40);
        }
        out.put("ERRMSG", pad(wsReturnMsg, 80));
        out.put("INFOMSG", pad(wsInfoMsg, 40));
    }

    // COBOL: 1300-SETUP-SCREEN-ATTRS
    private void p1300SetupScreenAttrs() {
        boolean fromList = ws.getAlpha(LAST_MAPSET, 7).equals(pad(LIT_CCLISTMAPSET, 7))
                && ws.getAlpha(FROM_PROGRAM, 8).equals(pad(LIT_CCLISTPGM, 8));
        if (fromList) {
            out.put("ACCTSIDA", DFHBMPRF);
            out.put("CARDSIDA", DFHBMPRF);
        } else {
            out.put("ACCTSIDA", DFHBMFSE);
            out.put("CARDSIDA", DFHBMFSE);
        }

        if (wsEditAcctFlag == '0' || wsEditAcctFlag == ' ') {
            out.put("ACCTSIDL", "-1");
        } else if (wsEditCardFlag == '0' || wsEditCardFlag == ' ') {
            out.put("CARDSIDL", "-1");
        } else {
            out.put("ACCTSIDL", "-1");
        }

        if (fromList) {
            out.put("ACCTSIDC", DFHDFCOL);
            out.put("CARDSIDC", DFHDFCOL);
        }
        if (wsEditAcctFlag == '0') {
            out.put("ACCTSIDC", DFHRED);
        }
        if (wsEditCardFlag == '0') {
            out.put("CARDSIDC", DFHRED);
        }
        if (wsEditAcctFlag == ' ' && pgmReenter()) {
            out.put("ACCTSID", pad("*", 11));
            out.put("ACCTSIDC", DFHRED);
        }
        if (wsEditCardFlag == ' ' && pgmReenter()) {
            out.put("CARDSID", pad("*", 16));
            out.put("CARDSIDC", DFHRED);
        }
        if (noInfoMessage()) {
            out.put("INFOMSGC", DFHBMDAR);
        } else {
            out.put("INFOMSGC", DFHNEUTR);
        }
    }

    // COBOL: 1400-SEND-SCREEN
    private void p1400SendScreen() {
        ccardNextMapset = pad(LIT_THISMAPSET, 7);
        ccardNextMap = pad(LIT_THISMAP, 7);
        ws.putAlpha(PGM_CONTEXT, 1, "1");
        cics.sendMap(ccardNextMap.trim(), ccardNextMapset.trim(), out, true);
    }

    // COBOL: 2000-PROCESS-INPUTS
    private void p2000ProcessInputs() {
        p2100ReceiveMap();
        p2200EditMapInputs();
        ccardErrorMsg = wsReturnMsg;
        ccardNextProg = pad(LIT_THISPGM, 8);
        ccardNextMapset = pad(LIT_THISMAPSET, 7);
        ccardNextMap = pad(LIT_THISMAP, 7);
    }

    private Map<String, String> received = new LinkedHashMap<>();

    // COBOL: 2100-RECEIVE-MAP
    private void p2100ReceiveMap() {
        Map<String, String> m = cics.receiveMap(LIT_THISMAP, LIT_THISMAPSET);
        received = (m == null) ? new LinkedHashMap<>() : m;
        wsRespCd = 0;
        wsReasCd = 0;
    }

    // COBOL: 2200-EDIT-MAP-INPUTS
    private void p2200EditMapInputs() {
        wsInputFlag = '0';
        wsEditCardFlag = '1';
        wsEditAcctFlag = '1';

        String acctI = pad(nz(received.get("ACCTSID")), 11);
        String cardI = pad(nz(received.get("CARDSID")), 16);

        if (acctI.equals(pad("*", 11)) || allSpaces(acctI)) {
            ccAcctId = lowValues(11);
        } else {
            ccAcctId = acctI;
        }
        if (cardI.equals(pad("*", 16)) || allSpaces(cardI)) {
            ccCardNum = lowValues(16);
        } else {
            ccCardNum = cardI;
        }

        p2210EditAccount();
        p2220EditCard();

        if (wsEditAcctFlag == ' ' && wsEditCardFlag == ' ') {
            wsReturnMsg = pad("No input received", 75);
        }
    }

    // COBOL: 2210-EDIT-ACCOUNT
    private void p2210EditAccount() {
        wsEditAcctFlag = '0';
        if (ccAcctId.equals(lowValues(11)) || allSpaces(ccAcctId) || lowNibblesZero(ccAcctId)) {
            wsInputFlag = '1';
            wsEditAcctFlag = ' ';
            if (returnMsgOff()) {
                wsReturnMsg = pad("Account number not provided", 75);
            }
            ws.putAlpha(ACCT_ID, 11, "00000000000");
            return;
        }
        if (!allDigits(ccAcctId)) {
            wsInputFlag = '1';
            wsEditAcctFlag = '0';
            if (returnMsgOff()) {
                wsReturnMsg = pad("ACCOUNT FILTER,IF SUPPLIED MUST BE A 11 DIGIT NUMBER", 75);
            }
            ws.putAlpha(ACCT_ID, 11, "00000000000");
            return;
        } else {
            ws.putAlpha(ACCT_ID, 11, ccAcctId);
            wsEditAcctFlag = '1';
        }
    }

    // COBOL: 2220-EDIT-CARD
    private void p2220EditCard() {
        wsEditCardFlag = '0';
        if (ccCardNum.equals(lowValues(16)) || allSpaces(ccCardNum) || lowNibblesZero(ccCardNum)) {
            wsInputFlag = '1';
            wsEditCardFlag = ' ';
            if (returnMsgOff()) {
                wsReturnMsg = pad("Card number not provided", 75);
            }
            ws.putAlpha(CARD_NUM, 16, "0000000000000000");
            return;
        }
        if (!allDigits(ccCardNum)) {
            wsInputFlag = '1';
            wsEditCardFlag = '0';
            if (returnMsgOff()) {
                wsReturnMsg = pad("CARD ID FILTER,IF SUPPLIED MUST BE A 16 DIGIT NUMBER", 75);
            }
            ws.putAlpha(CARD_NUM, 16, "0000000000000000");
            return;
        } else {
            ws.putAlpha(CARD_NUM, 16, ccCardNum);
            wsEditCardFlag = '1';
        }
    }

    // COBOL: 9000-READ-DATA
    private void p9000ReadData() {
        p9100GetcardByAcctCard();
    }

    // COBOL: 9100-GETCARD-BYACCTCARD
    private void p9100GetcardByAcctCard() {
        byte[] key = new byte[16];
        Alpha.move(key, 0, 16, ccCardNum);
        byte[] into = new byte[150];
        wsRespCd = cics.read(LIT_CARDFILENAME, key, into, false);
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            cardRecord = into;
            wsInfoMsg = pad(MSG_FOUND, 40);
        } else if (wsRespCd == CicsContext.NOTFND) {
            wsInputFlag = '1';
            wsEditAcctFlag = '0';
            wsEditCardFlag = '0';
            if (returnMsgOff()) {
                wsReturnMsg = pad("Did not find cards for this search condition", 75);
            }
        } else {
            wsInputFlag = '1';
            if (returnMsgOff()) {
                wsEditAcctFlag = '0';
            }
            String msg = "File Error: "
                    + pad("READ", 8)
                    + " on "
                    + pad("CARDDAT", 9)
                    + " returned RESP "
                    + respX10(wsRespCd)
                    + ",RESP2 "
                    + respX10(wsReasCd)
                    + pad("", 5);
            wsReturnMsg = pad(msg, 75);
        }
    }

    // COBOL: 9150-GETCARD-BYACCT (alternate-index path; not performed in mainline)
    @SuppressWarnings("unused")
    private void p9150GetcardByAcct() {
        byte[] key = new byte[11];
        Alpha.move(key, 0, 11, ws.getAlpha(ACCT_ID, 11));
        byte[] into = new byte[150];
        wsRespCd = cics.read("CARDAIX", key, into, false);
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            cardRecord = into;
            wsInfoMsg = pad(MSG_FOUND, 40);
        } else if (wsRespCd == CicsContext.NOTFND) {
            wsInputFlag = '1';
            wsEditAcctFlag = '0';
            wsReturnMsg = pad("Did not find this account in cards database", 75);
        } else {
            wsInputFlag = '1';
            wsEditAcctFlag = '0';
            String msg = "File Error: " + pad("READ", 8) + " on " + pad("CARDAIX", 9)
                    + " returned RESP " + respX10(wsRespCd) + ",RESP2 " + respX10(wsReasCd) + pad("", 5);
            wsReturnMsg = pad(msg, 75);
        }
    }

    // COBOL: SEND-LONG-TEXT
    @SuppressWarnings("unused")
    private void sendLongText() {
        cics.sendText(pad("", 500));
    }

    // COBOL: SEND-PLAIN-TEXT
    private void sendPlainText() {
        cics.sendText(wsReturnMsg);
    }

    // COBOL: YYYY-STORE-PFKEY
    private void yyyyStorePfkey() {
        String aid = cics.eibaid() == null ? "" : cics.eibaid().trim().toUpperCase();
        if (aid.equals("ENTER")) {
            ccardAid = "ENTER";
        } else if (aid.equals("CLEAR")) {
            ccardAid = "CLEAR";
        } else if (aid.equals("PA1")) {
            ccardAid = "PA1  ";
        } else if (aid.equals("PA2")) {
            ccardAid = "PA2  ";
        } else if (aid.startsWith("PF")) {
            try {
                int n = Integer.parseInt(aid.substring(2));
                if (n >= 13 && n <= 24) {
                    n -= 12;
                }
                if (n >= 1 && n <= 12) {
                    ccardAid = String.format("PFK%02d", n);
                }
            } catch (NumberFormatException e) {
                // no mapping: CCARD-AID unchanged
            }
        }
    }

    // COBOL: ABEND-ROUTINE
    private void abendRoutine() {
        if (abendMsg.equals(lowValues(72))) {
            abendMsg = pad("UNEXPECTED ABEND OCCURRED.", 72);
        }
        abendCulprit = pad(LIT_THISPGM, 8);
        cics.sendText(pad(abendCode, 4) + pad(abendCulprit, 8) + pad(abendReason, 50) + pad(abendMsg, 72));
        cics.abend("9999");
    }

    // ---- helpers (88-levels and utilities) ----

    private void initCommarea() {
        ws.fill((byte) ' ');
        ws.putAlpha(PGM_CONTEXT, 1, "0");
        ws.putAlpha(CUST_ID, 9, "000000000");
        ws.putAlpha(ACCT_ID, 11, "00000000000");
        ws.putAlpha(CARD_NUM, 16, "0000000000000000");
    }

    private boolean pgmEnter() {
        return ws.bytes()[PGM_CONTEXT] == (byte) '0';
    }

    private boolean pgmReenter() {
        return ws.bytes()[PGM_CONTEXT] == (byte) '1';
    }

    private boolean inputError() {
        return wsInputFlag == '1';
    }

    private boolean returnMsgOff() {
        return allSpaces(wsReturnMsg);
    }

    private boolean noInfoMessage() {
        return allSpaces(wsInfoMsg) || wsInfoMsg.equals(lowValues(40));
    }

    private boolean isLowOrSpaces(int off, int len) {
        boolean lows = true;
        boolean spaces = true;
        for (int i = 0; i < len; i++) {
            byte b = ws.bytes()[off + i];
            if (b != 0) {
                lows = false;
            }
            if (b != (byte) ' ') {
                spaces = false;
            }
        }
        return lows || spaces;
    }

    private boolean numIsZero(int off, int len) {
        for (int i = 0; i < len; i++) {
            if ((ws.bytes()[off + i] & 0x0F) != 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean allSpaces(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) != ' ') {
                return false;
            }
        }
        return true;
    }

    private static boolean allDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private static boolean lowNibblesZero(String s) {
        for (int i = 0; i < s.length(); i++) {
            if ((s.charAt(i) & 0x0F) != 0) {
                return false;
            }
        }
        return true;
    }

    private static String lowValues(int n) {
        return "\u0000".repeat(n);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String respX10(int v) {
        String d = String.format("%09d", Math.abs((long) v));
        return pad(d, 10);
    }

    private static String pad(String s, int n) {
        if (s.length() >= n) {
            return s.substring(0, n);
        }
        StringBuilder sb = new StringBuilder(s);
        while (sb.length() < n) {
            sb.append(' ');
        }
        return sb.toString();
    }
}
