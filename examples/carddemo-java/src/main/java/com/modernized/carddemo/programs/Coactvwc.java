package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Coactvwc implements CobolProgram {

    // ---- literals ----
    private static final String LIT_THISPGM = "COACTVWC";
    private static final String LIT_THISTRANID = "CAVW";
    private static final String LIT_THISMAPSET = "COACTVW";   // X(8) 'COACTVW ' ; moved to X(7) fields
    private static final String LIT_THISMAP = "CACTVWA";
    private static final String LIT_MENUPGM = "COMEN01C";
    private static final String LIT_MENUTRANID = "CM00";
    private static final String LIT_ACCTFILENAME = "ACCTDAT";
    private static final String LIT_CUSTFILENAME = "CUSTDAT";
    private static final String LIT_CARDXREFNAME_ACCT_PATH = "CXACAIX";
    private static final String TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String TITLE02 = "              CardDemo                  ";

    private static final String MSG_PROMPT_FOR_INPUT = "Enter or update id of account to display";
    private static final String MSG_PROMPT_FOR_ACCT = "Account number not provided";
    private static final String MSG_NO_SEARCH = "No input received";
    private static final String MSG_DID_NOT_FIND_ACCT_IN_ACCTDAT = "Did not find this account in account master file";
    private static final String MSG_DID_NOT_FIND_CUST_IN_CUSTDAT = "Did not find associated customer in master file";

    // commarea offsets (CARDDEMO-COMMAREA, 160 bytes) + WS-THIS-PROGCOMMAREA (12 bytes)
    private static final int CA_LEN = 160;
    private static final int PCA_LEN = 12;
    private static final int O_FROM_TRANID = 0, O_FROM_PROGRAM = 4, O_TO_TRANID = 12, O_TO_PROGRAM = 16,
            O_USER_TYPE = 32, O_PGM_CONTEXT = 33, O_CUST_ID = 34, O_ACCT_ID = 118, O_CARD_NUM = 130,
            O_LAST_MAP = 146, O_LAST_MAPSET = 153;

    // output map fields (name, width)
    private static final String[] MAP_NAMES = {
        "TRNNAME", "TITLE01", "CURDATE", "PGMNAME", "TITLE02", "CURTIME", "ACCTSID", "ACSTTUS", "ADTOPEN",
        "ACRDLIM", "AEXPDT", "ACSHLIM", "AREISDT", "ACURBAL", "ACRCYCR", "AADDGRP", "ACRCYDB", "ACSTNUM",
        "ACSTSSN", "ACSTDOB", "ACSTFCO", "ACSFNAM", "ACSMNAM", "ACSLNAM", "ACSADL1", "ACSSTTE", "ACSADL2",
        "ACSZIPC", "ACSCITY", "ACSCTRY", "ACSPHN1", "ACSGOVT", "ACSPHN2", "ACSEFTC", "ACSPFLG", "INFOMSG", "ERRMSG"};
    private static final int[] MAP_WIDTHS = {
        4, 40, 8, 8, 40, 8, 11, 1, 10,
        15, 10, 15, 10, 15, 15, 10, 15, 9,
        12, 10, 3, 25, 25, 25, 50, 2, 50,
        5, 50, 3, 13, 20, 13, 10, 1, 45, 78};

    private CicsContext cics;

    // working storage
    private CobRecord ca;        // CARDDEMO-COMMAREA
    private CobRecord pca;       // WS-THIS-PROGCOMMAREA
    private String ccardAid;     // CCARD-AID X(5)
    private String ccardNextProg;
    private String ccardNextMapset;
    private String ccardNextMap;
    private String ccardErrorMsg;
    private String ccAcctId;     // CC-ACCT-ID X(11)
    private char inputFlag;
    private char editAcctFlag;
    private char editCustFlag;
    private char acctReadFlag;
    private char custReadFlag;
    private String retMsg;       // WS-RETURN-MSG X(75)
    private String infoMsg;      // WS-INFO-MSG X(40)
    private int respCd;
    private int reasCd;
    private String errorResp;
    private String errorResp2;
    private String acctsidI;     // ACCTSIDI X(11) (numeric display)
    private CobRecord xref;
    private CobRecord acct;
    private CobRecord cust;
    private Map<String, String> out;

    public Coactvwc() {
    }

    // ---------- helpers ----------
    private static String pad(String s, int n) {
        if (s.length() >= n) return s.substring(0, n);
        return s + " ".repeat(n - s.length());
    }

    private static String lows(int n) {
        return "\0".repeat(n);
    }

    private static boolean allChar(String s, char c) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) != c) return false;
        return true;
    }

    private static String respX(int v) {
        // MOVE S9(9) COMP to X(10): 9 digit display, left justified
        return pad(String.format("%09d", Math.abs((long) v)), 10);
    }

    private void setRet(String s) {
        retMsg = pad(s, 75);
    }

    private boolean returnMsgOff() {
        return allChar(retMsg, ' ');
    }

    private boolean noInfoMessage() {
        return allChar(infoMsg, ' ') || allChar(infoMsg, '\0');
    }

    private boolean pgmReenter() {
        return ca.bytes()[O_PGM_CONTEXT] == '1';
    }

    private boolean pgmEnter() {
        return ca.bytes()[O_PGM_CONTEXT] == '0';
    }

    private void setO(String name, String v) {
        for (int i = 0; i < MAP_NAMES.length; i++) {
            if (MAP_NAMES[i].equals(name)) {
                out.put(name, pad(v, MAP_WIDTHS[i]));
                return;
            }
        }
        throw new IllegalArgumentException(name);
    }

    private static String editMoney(BigDecimal v) {
        // PIC +ZZZ,ZZZ,ZZZ.99
        boolean neg = v.signum() < 0;
        BigInteger cents = v.abs().movePointRight(2).toBigInteger().mod(BigInteger.TEN.pow(11));
        String digits = String.format("%011d", cents);
        StringBuilder sb = new StringBuilder();
        sb.append(neg ? '-' : '+');
        boolean started = false;
        for (int i = 0; i < 9; i++) {
            char c = digits.charAt(i);
            if (!started && c == '0') {
                sb.append(' ');
            } else {
                started = true;
                sb.append(c);
            }
            if (i == 2 || i == 5) sb.append(started ? ',' : ' ');
        }
        sb.append('.').append(digits, 9, 11);
        return sb.toString();
    }

    private void initRecords() {
        xref = new CobRecord(50);
        xref.fill((byte) ' ');
        xref.putUnsigned(16, 9, 0);
        xref.putUnsigned(25, 11, 0);
        acct = new CobRecord(300);
        acct.fill((byte) ' ');
        acct.putUnsigned(0, 11, 0);
        for (int off : new int[] {12, 24, 36, 78, 90}) {
            acct.putZoned(off, 12, 2, true, BigDecimal.ZERO);
        }
        cust = new CobRecord(500);
        cust.fill((byte) ' ');
        cust.putUnsigned(0, 9, 0);
        cust.putUnsigned(279, 9, 0);
        cust.putUnsigned(329, 3, 0);
    }

    // COBOL: 0000-MAIN
    @Override
    public void handle(CicsContext c) {
        this.cics = c;

        // INITIALIZE CC-WORK-AREA WS-MISC-STORAGE WS-COMMAREA
        ccardAid = "     ";
        ccardNextProg = pad("", 8);
        ccardNextMapset = pad("", 7);
        ccardNextMap = pad("", 7);
        ccardErrorMsg = pad("", 75);
        ccAcctId = pad("", 11);
        inputFlag = ' ';
        editAcctFlag = ' ';
        editCustFlag = ' ';
        acctReadFlag = ' ';
        custReadFlag = ' ';
        retMsg = pad("", 75);
        infoMsg = pad("", 40);
        respCd = 0;
        reasCd = 0;
        errorResp = pad("", 10);
        errorResp2 = pad("", 10);
        acctsidI = pad("", 11);
        initRecords();

        ca = new CobRecord(CA_LEN);
        initCommarea(ca);
        pca = new CobRecord(PCA_LEN);
        pca.fill((byte) ' ');

        // MOVE LIT-THISTRANID TO WS-TRANID (unused otherwise)
        // SET WS-RETURN-MSG-OFF TO TRUE
        setRet("");

        if (cics.eibcalen() == 0
                || (ca.getAlpha(O_FROM_PROGRAM, 8).equals(LIT_MENUPGM) && !pgmReenter())) {
            initCommarea(ca);
            pca.fill((byte) ' ');
        } else {
            byte[] dfh = cics.commarea();
            if (dfh == null) dfh = new byte[0];
            int n1 = Math.min(CA_LEN, dfh.length);
            System.arraycopy(dfh, 0, ca.bytes(), 0, n1);
            if (dfh.length > CA_LEN) {
                int n2 = Math.min(PCA_LEN, dfh.length - CA_LEN);
                System.arraycopy(dfh, CA_LEN, pca.bytes(), 0, n2);
            }
        }

        yyyyStorePfkey();

        boolean pfkValid = false;
        if (ccardAid.equals("ENTER") || ccardAid.equals("PFK03")) {
            pfkValid = true;
        }
        if (!pfkValid) {
            ccardAid = "ENTER";
        }

        if (ccardAid.equals("PFK03")) {
            String fromTran = ca.getAlpha(O_FROM_TRANID, 4);
            if (allChar(fromTran, '\0') || allChar(fromTran, ' ')) {
                ca.putAlpha(O_TO_TRANID, 4, LIT_MENUTRANID);
            } else {
                ca.putAlpha(O_TO_TRANID, 4, fromTran);
            }
            String fromPgm = ca.getAlpha(O_FROM_PROGRAM, 8);
            if (allChar(fromPgm, '\0') || allChar(fromPgm, ' ')) {
                ca.putAlpha(O_TO_PROGRAM, 8, LIT_MENUPGM);
            } else {
                ca.putAlpha(O_TO_PROGRAM, 8, fromPgm);
            }
            ca.putAlpha(O_FROM_TRANID, 4, LIT_THISTRANID);
            ca.putAlpha(O_FROM_PROGRAM, 8, LIT_THISPGM);
            ca.putAlpha(O_USER_TYPE, 1, "U");
            ca.putUnsigned(O_PGM_CONTEXT, 1, 0);
            ca.putAlpha(O_LAST_MAPSET, 7, LIT_THISMAPSET);
            ca.putAlpha(O_LAST_MAP, 7, LIT_THISMAP);
            cics.xctl(ca.getAlpha(O_TO_PROGRAM, 8).trim(), ca.copyOut());
            return;
        } else if (pgmEnter()) {
            p1000SendMap();
            commonReturn();
            return;
        } else if (pgmReenter()) {
            p2000ProcessInputs();
            if (inputFlag == '1') {
                p1000SendMap();
                commonReturn();
                return;
            } else {
                p9000ReadAcct();
                p1000SendMap();
                commonReturn();
                return;
            }
        } else {
            // ABEND-CULPRIT / ABEND-CODE '0001' set, then SEND-PLAIN-TEXT (which ends with RETURN)
            setRet("UNEXPECTED DATA SCENARIO");
            sendPlainText();
            return;
        }
        // (trailing "IF INPUT-ERROR" block of the COBOL is unreachable: every branch above returns)
    }

    private void initCommarea(CobRecord r) {
        r.fill((byte) ' ');
        r.putUnsigned(O_PGM_CONTEXT, 1, 0);
        r.putUnsigned(O_CUST_ID, 9, 0);
        r.putUnsigned(O_ACCT_ID, 11, 0);
        r.putUnsigned(O_CARD_NUM, 16, 0);
    }

    // COBOL: COMMON-RETURN
    private void commonReturn() {
        ccardErrorMsg = retMsg;
        byte[] wsCommarea = new byte[2000];
        java.util.Arrays.fill(wsCommarea, (byte) ' ');
        System.arraycopy(ca.bytes(), 0, wsCommarea, 0, CA_LEN);
        System.arraycopy(pca.bytes(), 0, wsCommarea, CA_LEN, PCA_LEN);
        cics.returnTo(LIT_THISTRANID, wsCommarea);
    }

    // COBOL: YYYY-STORE-PFKEY
    private void yyyyStorePfkey() {
        String a = cics.eibaid() == null ? "" : cics.eibaid().trim().toUpperCase();
        if (a.equals("ENTER")) {
            ccardAid = "ENTER";
        } else if (a.equals("CLEAR")) {
            ccardAid = "CLEAR";
        } else if (a.equals("PA1")) {
            ccardAid = "PA1  ";
        } else if (a.equals("PA2")) {
            ccardAid = "PA2  ";
        } else if (a.matches("PFK?\\d+")) {
            int n = Integer.parseInt(a.replaceAll("\\D", ""));
            if (n >= 13 && n <= 24) n -= 12;
            if (n >= 1 && n <= 12) {
                ccardAid = String.format("PFK%02d", n);
            }
        }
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
        for (int i = 0; i < MAP_NAMES.length; i++) {
            out.put(MAP_NAMES[i], lows(MAP_WIDTHS[i]));
        }
        LocalDateTime now = LocalDateTime.now();
        setO("TITLE01", TITLE01);
        setO("TITLE02", TITLE02);
        setO("TRNNAME", LIT_THISTRANID);
        setO("PGMNAME", LIT_THISPGM);
        setO("CURDATE", String.format("%02d/%02d/%02d", now.getMonthValue(), now.getDayOfMonth(),
                now.getYear() % 100));
        setO("CURTIME", String.format("%02d:%02d:%02d", now.getHour(), now.getMinute(), now.getSecond()));
    }

    // COBOL: 1200-SETUP-SCREEN-VARS
    private void p1200SetupScreenVars() {
        if (cics.eibcalen() == 0) {
            infoMsg = pad(MSG_PROMPT_FOR_INPUT, 40);
        } else {
            if (editAcctFlag == ' ') {
                setO("ACCTSID", lows(11));
            } else {
                setO("ACCTSID", ccAcctId);
            }

            if (acctReadFlag == '1' || custReadFlag == '1') {
                setO("ACSTTUS", acct.getAlpha(11, 1));
                setO("ACURBAL", editMoney(acct.getZoned(12, 12, 2, true)));
                setO("ACRDLIM", editMoney(acct.getZoned(24, 12, 2, true)));
                setO("ACSHLIM", editMoney(acct.getZoned(36, 12, 2, true)));
                setO("ACRCYCR", editMoney(acct.getZoned(78, 12, 2, true)));
                setO("ACRCYDB", editMoney(acct.getZoned(90, 12, 2, true)));
                setO("ADTOPEN", acct.getAlpha(48, 10));
                setO("AEXPDT", acct.getAlpha(58, 10));
                setO("AREISDT", acct.getAlpha(68, 10));
                setO("AADDGRP", acct.getAlpha(112, 10));
            }

            if (custReadFlag == '1') {
                setO("ACSTNUM", cust.getAlpha(0, 9));
                String ssn = cust.getAlpha(279, 9);
                // STRING ... DELIMITED BY SIZE INTO ACSTSSNO (rest of field keeps LOW-VALUES)
                String cur = out.get("ACSTSSN");
                String s = ssn.substring(0, 3) + "-" + ssn.substring(3, 5) + "-" + ssn.substring(5, 9);
                out.put("ACSTSSN", s + cur.substring(s.length()));
                setO("ACSTFCO", cust.getAlpha(329, 3));
                setO("ACSTDOB", cust.getAlpha(308, 10));
                setO("ACSFNAM", cust.getAlpha(9, 25));
                setO("ACSMNAM", cust.getAlpha(34, 25));
                setO("ACSLNAM", cust.getAlpha(59, 25));
                setO("ACSADL1", cust.getAlpha(84, 50));
                setO("ACSADL2", cust.getAlpha(134, 50));
                setO("ACSCITY", cust.getAlpha(184, 50));
                setO("ACSSTTE", cust.getAlpha(234, 2));
                setO("ACSZIPC", cust.getAlpha(239, 10));
                setO("ACSCTRY", cust.getAlpha(236, 3));
                setO("ACSPHN1", cust.getAlpha(249, 15));
                setO("ACSPHN2", cust.getAlpha(264, 15));
                setO("ACSGOVT", cust.getAlpha(288, 20));
                setO("ACSEFTC", cust.getAlpha(318, 10));
                setO("ACSPFLG", cust.getAlpha(328, 1));
            }
        }

        if (noInfoMessage()) {
            infoMsg = pad(MSG_PROMPT_FOR_INPUT, 40);
        }

        setO("ERRMSG", retMsg);
        setO("INFOMSG", infoMsg);
    }

    // COBOL: 1300-SETUP-SCREEN-ATTRS
    private void p1300SetupScreenAttrs() {
        // Attribute/color/cursor bytes (DFHBMFSE, -1 length, DFHRED, DFHBMDAR, DFHNEUTR) are
        // presentation-only and are not part of the field-name map; only data side effects kept.
        if (editAcctFlag == ' ' && pgmReenter()) {
            setO("ACCTSID", "*");
        }
    }

    // COBOL: 1400-SEND-SCREEN
    private void p1400SendScreen() {
        ccardNextMapset = pad(LIT_THISMAPSET, 7);
        ccardNextMap = pad(LIT_THISMAP, 7);
        ca.putUnsigned(O_PGM_CONTEXT, 1, 1);
        cics.sendMap(ccardNextMap.trim(), ccardNextMapset.trim(), out, true);
        respCd = CicsContext.NORMAL;
    }

    // COBOL: 2000-PROCESS-INPUTS
    private void p2000ProcessInputs() {
        p2100ReceiveMap();
        p2200EditMapInputs();
        ccardErrorMsg = retMsg;
        ccardNextProg = pad(LIT_THISPGM, 8);
        ccardNextMapset = pad(LIT_THISMAPSET, 7);
        ccardNextMap = pad(LIT_THISMAP, 7);
    }

    // COBOL: 2100-RECEIVE-MAP
    private void p2100ReceiveMap() {
        Map<String, String> in = null;
        try {
            in = cics.receiveMap(LIT_THISMAP, LIT_THISMAPSET);
        } catch (RuntimeException e) {
            in = null;
        }
        if (in != null && in.get("ACCTSID") != null) {
            acctsidI = pad(in.get("ACCTSID"), 11);
        }
    }

    // COBOL: 2200-EDIT-MAP-INPUTS
    private void p2200EditMapInputs() {
        inputFlag = '0';
        editAcctFlag = '1';

        if (acctsidI.equals(pad("*", 11)) || allChar(acctsidI, ' ')) {
            ccAcctId = lows(11);
        } else {
            ccAcctId = acctsidI;
        }

        p2210EditAccount();

        if (editAcctFlag == ' ') {
            setRet(MSG_NO_SEARCH);
        }
    }

    // COBOL: 2210-EDIT-ACCOUNT
    private void p2210EditAccount() {
        editAcctFlag = '0';

        if (allChar(ccAcctId, '\0') || allChar(ccAcctId, ' ')) {
            inputFlag = '1';
            editAcctFlag = ' ';
            if (returnMsgOff()) {
                setRet(MSG_PROMPT_FOR_ACCT);
            }
            ca.putUnsigned(O_ACCT_ID, 11, 0);
            return;
        }

        boolean numeric = true;
        for (int i = 0; i < ccAcctId.length(); i++) {
            char ch = ccAcctId.charAt(i);
            if (ch < '0' || ch > '9') {
                numeric = false;
                break;
            }
        }
        if (!numeric || allChar(ccAcctId, '0')) {
            inputFlag = '1';
            editAcctFlag = '0';
            if (returnMsgOff()) {
                setRet("Account Filter must  be a non-zero 11 digit number");
            }
            ca.putUnsigned(O_ACCT_ID, 11, 0);
            return;
        } else {
            ca.moveFromAlpha(O_ACCT_ID, 11, 0, false, ccAcctId.getBytes(StandardCharsets.ISO_8859_1));
            editAcctFlag = '1';
        }
    }

    // COBOL: 9000-READ-ACCT
    private void p9000ReadAcct() {
        infoMsg = pad("", 40);

        p9200GetCardXrefByAcct();

        if (editAcctFlag == '0') {
            return;
        }

        p9300GetAcctDataByAcct();

        if (retMsg.equals(pad(MSG_DID_NOT_FIND_ACCT_IN_ACCTDAT, 75))) {
            return;
        }

        p9400GetCustDataByCust();

        if (retMsg.equals(pad(MSG_DID_NOT_FIND_CUST_IN_CUSTDAT, 75))) {
            return;
        }
    }

    private String fileErrorMessage(String file9) {
        String s = "File Error: " + pad("READ", 8) + " on " + pad(file9, 9) + " returned RESP "
                + errorResp + ",RESP2 " + errorResp2 + "     ";
        return s;
    }

    // COBOL: 9200-GETCARDXREF-BYACCT
    private void p9200GetCardXrefByAcct() {
        byte[] key = ca.get(O_ACCT_ID, 11);
        String acctIdX = new String(key, StandardCharsets.ISO_8859_1);
        respCd = cics.read(LIT_CARDXREFNAME_ACCT_PATH, key, xref.bytes(), false);
        reasCd = 0;

        if (respCd == CicsContext.NORMAL) {
            ca.putZoned(O_CUST_ID, 9, 0, false, xref.getZoned(16, 9, 0, false));
            ca.moveFromAlpha(O_CARD_NUM, 16, 0, false, xref.get(0, 16));
        } else if (respCd == CicsContext.NOTFND) {
            inputFlag = '1';
            editAcctFlag = '0';
            if (returnMsgOff()) {
                errorResp = respX(respCd);
                errorResp2 = respX(reasCd);
                setRet("Account:" + acctIdX + " not found in" + " Cross ref file.  Resp:"
                        + errorResp + " Reas:" + errorResp2);
            }
        } else {
            inputFlag = '1';
            editAcctFlag = '0';
            errorResp = respX(respCd);
            errorResp2 = respX(reasCd);
            setRet(fileErrorMessage(LIT_CARDXREFNAME_ACCT_PATH));
        }
    }

    // COBOL: 9300-GETACCTDATA-BYACCT
    private void p9300GetAcctDataByAcct() {
        byte[] key = ca.get(O_ACCT_ID, 11);
        String acctIdX = new String(key, StandardCharsets.ISO_8859_1);
        respCd = cics.read(LIT_ACCTFILENAME, key, acct.bytes(), false);
        reasCd = 0;

        if (respCd == CicsContext.NORMAL) {
            acctReadFlag = '1';
        } else if (respCd == CicsContext.NOTFND) {
            inputFlag = '1';
            editAcctFlag = '0';
            if (returnMsgOff()) {
                errorResp = respX(respCd);
                errorResp2 = respX(reasCd);
                setRet("Account:" + acctIdX + " not found in" + " Acct Master file.Resp:"
                        + errorResp + " Reas:" + errorResp2);
            }
        } else {
            inputFlag = '1';
            editAcctFlag = '0';
            errorResp = respX(respCd);
            errorResp2 = respX(reasCd);
            setRet(fileErrorMessage(LIT_ACCTFILENAME));
        }
    }

    // COBOL: 9400-GETCUSTDATA-BYCUST
    private void p9400GetCustDataByCust() {
        byte[] key = ca.get(O_CUST_ID, 9);
        String custIdX = new String(key, StandardCharsets.ISO_8859_1);
        respCd = cics.read(LIT_CUSTFILENAME, key, cust.bytes(), false);
        reasCd = 0;

        if (respCd == CicsContext.NORMAL) {
            custReadFlag = '1';
        } else if (respCd == CicsContext.NOTFND) {
            inputFlag = '1';
            editCustFlag = '0';
            errorResp = respX(respCd);
            errorResp2 = respX(reasCd);
            if (returnMsgOff()) {
                setRet("CustId:" + custIdX + " not found" + " in customer master.Resp: "
                        + errorResp + " REAS:" + errorResp2);
            }
        } else {
            inputFlag = '1';
            editCustFlag = '0';
            errorResp = respX(respCd);
            errorResp2 = respX(reasCd);
            setRet(fileErrorMessage(LIT_CUSTFILENAME));
        }
    }

    // COBOL: SEND-PLAIN-TEXT
    private void sendPlainText() {
        cics.sendText(retMsg);
        // EXEC CICS RETURN: task ends
    }

    // COBOL: ABEND-ROUTINE
    @SuppressWarnings("unused")
    private void abendRoutine() {
        String abendMsg = pad("", 72);
        String abendData = pad("", 4) + pad(LIT_THISPGM, 8) + pad("", 50) + abendMsg;
        try {
            cics.sendText(abendData);
        } catch (RuntimeException e) {
            // NOHANDLE
        }
        cics.abend("9999");
    }
}
