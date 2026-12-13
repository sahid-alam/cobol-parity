package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Cotrtlic implements CobolProgram {

    // ---- literals ----
    private static final String LIT_THISPGM = "COTRTLIC";
    private static final String LIT_THISTRANID = "CTLI";
    private static final String LIT_THISMAPSET = "COTRTLI";
    private static final String LIT_THISMAP = "CTRTLIA";
    private static final String LIT_ADMINPGM = "COADM01C";
    private static final String LIT_ADMINTRANID = "CA00";
    private static final String LIT_ADDTPGM = "COTRTUPC";
    private static final String LIT_ADDTTRANID = "CTTU";
    private static final String LIT_ADDTMAPSET = "COTRTUP";
    private static final String LIT_ADDTMAP = "CTRTUPA";
    private static final int MAX_LINES = 7;

    private static final String TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String TITLE02 = "              CardDemo                  ";

    private static final String MSG_REC_ACTIONS = "Type U to update, D to delete any record";
    private static final String MSG_DELETE = "Delete HIGHLIGHTED row ? Press F10 to confirm";
    private static final String MSG_UPDATE = "Update HIGHLIGHTED row. Press F10 to save";
    private static final String MSG_DELETE_OK = "HIGHLIGHTED row deleted.Hit Enter to continue";
    private static final String MSG_UPDATE_OK = "HIGHLIGHTED row was updated";
    private static final String MSG_NO_RECORDS = "No records found for this search condition.";
    private static final String MSG_NO_MORE = "No more pages for these search conditions";
    private static final String MSG_MORE_THAN_1 = "Please select only 1 action";
    private static final String MSG_INVALID_ACTION = "Action code selected is invalid";
    private static final String MSG_NO_CHANGES = "No change detected with respect to database values.";
    private static final String MSG_EXIT = "PF03 pressed. Exiting";

    // ---- CARDDEMO-COMMAREA offsets (160 bytes) ----
    private static final int CD_LEN = 160;
    private static final int CD_FROM_TRANID = 0;
    private static final int CD_FROM_PROGRAM = 4;
    private static final int CD_TO_TRANID = 12;
    private static final int CD_TO_PROGRAM = 16;
    private static final int CD_USER_TYPE = 32;
    private static final int CD_PGM_CONTEXT = 33;
    private static final int CD_CUST_ID = 34;
    private static final int CD_ACCT_ID = 118;
    private static final int CD_CARD_NUM = 130;
    private static final int CD_LAST_MAP = 146;
    private static final int CD_LAST_MAPSET = 153;

    // ---- WS-THIS-PROGCOMMAREA offsets (427 bytes) ----
    private static final int TP_LEN = 427;
    private static final int TP_TYPE_CD = 0;
    private static final int TP_TYPE_DESC = 2;
    private static final int TP_ROWS = 52;
    private static final int TP_ROW_SELECTED = 416;
    private static final int TP_LAST_CODE = 418;
    private static final int TP_FIRST_CODE = 420;
    private static final int TP_SCREEN_NUM = 422;
    private static final int TP_LAST_PAGE = 423;
    private static final int TP_NEXT_PAGE = 424;
    private static final int TP_DELETE_FLAG = 425;
    private static final int TP_UPDATE_FLAG = 426;

    private CicsContext cics;
    private int eibcalen;

    private final byte[] cd = new byte[CD_LEN];
    private final byte[] tp = new byte[TP_LEN];
    private final byte[] wsCommarea = new byte[2000];

    // CC-WORK-AREA
    private String ccardAid = "     ";
    private String ccardNextProg = "";
    private String ccardNextMapset = "";
    private String ccardNextMap = "";
    private String ccardErrorMsg = "";

    // WS-MISC-STORAGE
    private String wsTranid;
    private char inputFlag;
    private char editTypeFlag;
    private char editDescFlag;
    private char typeChanged;
    private char descChanged;
    private char deleteStatus;
    private char updateStatus;
    private char rowSelChanged;
    private char badSel;
    private char arrayDescFlg;
    private char dataChanged;
    private String editVarName;
    private String alnumOnly;
    private int alnumLen;
    private char alnumFlag;
    private int recordsCount;
    private byte[] screenIn = new byte[364];
    private byte[] editSelect = new byte[7];
    private byte[] editSelErr = new byte[7];
    private int iSelected;
    private int actionsReq;
    private int deletesReq;
    private int updatesReq;
    private int noActions;
    private int validActions;
    private char flgProtect;
    private String longMsg;
    private String infoMsg;
    private String returnMsg;
    private String stringOut;
    private String startKey;
    private String typeCdFilter;
    private String typeDescFilter;
    private String inTypeCd;
    private String inTypeDesc;
    private int rowNumber;
    private boolean readLoopExit;
    private boolean db2Error;
    private int sqlcode;
    private int dispSqlcode;
    private String db2Action;
    private String dclType;
    private String dclDesc;

    // map output
    private final Map<String, String> out = new LinkedHashMap<>();
    private final Map<String, String> attrs = new HashMap<>();

    // cursors
    private PreparedStatement curPs;
    private ResultSet curRs;

    public Cotrtlic() {
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------
    private static String fix(String s, int n) {
        if (s == null) s = "";
        if (s.length() >= n) return s.substring(0, n);
        StringBuilder sb = new StringBuilder(s);
        while (sb.length() < n) sb.append(' ');
        return sb.toString();
    }

    private static String rtrim(String s) {
        int e = s.length();
        while (e > 0 && s.charAt(e - 1) == ' ') e--;
        return s.substring(0, e);
    }

    private static String trimBoth(String s) {
        int b = 0, e = s.length();
        while (b < e && s.charAt(b) == ' ') b++;
        while (e > b && s.charAt(e - 1) == ' ') e--;
        return s.substring(b, e);
    }

    private static boolean eq(String a, String b) {
        return rtrim(a).equals(rtrim(b));
    }

    private static boolean allSpaces(String s) {
        for (int k = 0; k < s.length(); k++) if (s.charAt(k) != ' ') return false;
        return true;
    }

    private static boolean allLow(String s) {
        for (int k = 0; k < s.length(); k++) if (s.charAt(k) != 0) return false;
        return true;
    }

    private static String get(byte[] b, int off, int len) {
        return new String(b, off, len, StandardCharsets.ISO_8859_1);
    }

    private static void put(byte[] b, int off, int len, String s) {
        byte[] src = fix(s, len).getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(src, 0, b, off, len);
    }

    private static void fillB(byte[] b, int off, int len, int v) {
        for (int k = 0; k < len; k++) b[off + k] = (byte) v;
    }

    private static boolean allEq(byte[] b, int off, int len, int v) {
        for (int k = 0; k < len; k++) if ((b[off + k] & 0xff) != v) return false;
        return true;
    }

    private static char ch(byte[] b, int off) {
        return (char) (b[off] & 0xff);
    }

    private static String overlay(String old, String nw, int len) {
        String o = fix(old, len);
        if (nw.length() >= len) return nw.substring(0, len);
        return nw + o.substring(nw.length());
    }

    private String mv(Map<String, String> m, String key, int len) {
        String v = m == null ? null : m.get(key);
        return fix(v, len);
    }

    private boolean aid(String a) {
        return ccardAid.equals(fix(a, 5));
    }

    private void setRet(String s) {
        returnMsg = fix(s, 75);
    }

    private boolean retOff() {
        return allSpaces(returnMsg);
    }

    private boolean retIs(String lit) {
        return returnMsg.equals(fix(lit, 75));
    }

    private void setInfo(String s) {
        infoMsg = fix(s, 45);
    }

    private boolean noInfo() {
        return allSpaces(infoMsg) || allLow(infoMsg);
    }

    // 88-levels on commarea / flags
    private boolean cdPgmEnter() { return ch(cd, CD_PGM_CONTEXT) == '0'; }
    private boolean cdPgmReenter() { return ch(cd, CD_PGM_CONTEXT) == '1'; }
    private String cdFromProgram() { return get(cd, CD_FROM_PROGRAM, 8); }
    private String cdFromTranid() { return get(cd, CD_FROM_TRANID, 4); }
    private boolean caFirstPage() { return ch(tp, TP_SCREEN_NUM) == '1'; }
    private boolean caLastPageShown() { return ch(tp, TP_LAST_PAGE) == '0'; }
    private boolean caNextPageExists() { return ch(tp, TP_NEXT_PAGE) == 'Y'; }
    private boolean caNextPageNotExists() { return tp[TP_NEXT_PAGE] == 0; }
    private boolean caDeleteRequested() { return ch(tp, TP_DELETE_FLAG) == 'Y'; }
    private boolean caDeleteSucceeded() { return tp[TP_DELETE_FLAG] == 0; }
    private boolean caUpdateRequested() { return ch(tp, TP_UPDATE_FLAG) == 'Y'; }
    private boolean caUpdateSucceeded() { return tp[TP_UPDATE_FLAG] == 0; }

    private boolean inputOk() { return inputFlag == '0' || inputFlag == ' ' || inputFlag == 0; }
    private boolean inputError() { return inputFlag == '1'; }
    private boolean typeNotOk() { return editTypeFlag == '0'; }
    private boolean typeValid() { return editTypeFlag == '1'; }
    private boolean typeBlank() { return editTypeFlag == ' '; }
    private boolean descNotOk() { return editDescFlag == '0'; }
    private boolean descValid() { return editDescFlag == '1'; }
    private boolean descBlank() { return editDescFlag == ' '; }
    private boolean typeChangedNo() { return typeChanged == 0; }
    private boolean descChangedNo() { return descChanged == 0; }
    private boolean rowSelChangedNo() { return rowSelChanged == 0; }
    private boolean badActionsNo() { return badSel == 0; }
    private boolean deletedYes() { return deleteStatus == 'Y'; }
    private boolean updateCompleted() { return updateStatus == 'Y'; }
    private boolean rowDescValid() { return arrayDescFlg == 0 || arrayDescFlg == ' '; }
    private boolean onlyOneValid() { return validActions == 1; }
    private boolean moreThanOneAction() { return actionsReq >= 2 && actionsReq <= 7; }
    private boolean selOk(int r) { char c = (char) (editSelect[r - 1] & 0xff); return c == 'D' || c == 'U'; }
    private boolean delOn(int r) { return editSelect[r - 1] == 'D'; }
    private boolean updOn(int r) { return editSelect[r - 1] == 'U'; }
    private boolean selBlank(int r) { return editSelect[r - 1] == ' ' || editSelect[r - 1] == 0; }
    private boolean rowOutLow(int r) { return allEq(tp, TP_ROWS + (r - 1) * 52, 52, 0); }

    private int rowSelectedCa() {
        return (short) (((tp[TP_ROW_SELECTED] & 0xff) << 8) | (tp[TP_ROW_SELECTED + 1] & 0xff));
    }

    private void setRowSelectedCa(int v) {
        tp[TP_ROW_SELECTED] = (byte) ((v >> 8) & 0xff);
        tp[TP_ROW_SELECTED + 1] = (byte) (v & 0xff);
    }

    // ---- initializations ----
    private void initCcWorkArea() {
        ccardAid = "     ";
        ccardNextProg = fix("", 8);
        ccardNextMapset = fix("", 7);
        ccardNextMap = fix("", 7);
        ccardErrorMsg = fix("", 75);
    }

    private void initCd() {
        Arrays.fill(cd, (byte) ' ');
        cd[CD_PGM_CONTEXT] = '0';
        fillB(cd, CD_CUST_ID, 9, '0');
        fillB(cd, CD_ACCT_ID, 11, '0');
        fillB(cd, CD_CARD_NUM, 16, '0');
    }

    private void initThis() {
        Arrays.fill(tp, (byte) ' ');
        setRowSelectedCa(0);
        tp[TP_SCREEN_NUM] = '0';
        tp[TP_LAST_PAGE] = '0';
    }

    private void initPaging() {
        fillB(tp, TP_LAST_CODE, 7, ' ');
        tp[TP_SCREEN_NUM] = '0';
        tp[TP_LAST_PAGE] = '0';
    }

    private void initMisc() {
        wsTranid = fix("", 4);
        inputFlag = ' ';
        editTypeFlag = ' ';
        editDescFlag = ' ';
        typeChanged = ' ';
        descChanged = ' ';
        deleteStatus = ' ';
        updateStatus = ' ';
        rowSelChanged = ' ';
        badSel = ' ';
        arrayDescFlg = ' ';
        dataChanged = ' ';
        editVarName = fix("", 25);
        alnumOnly = fix("", 256);
        alnumLen = 0;
        alnumFlag = ' ';
        recordsCount = 0;
        Arrays.fill(screenIn, (byte) ' ');
        Arrays.fill(editSelect, (byte) ' ');
        Arrays.fill(editSelErr, (byte) ' ');
        iSelected = 0;
        actionsReq = 0;
        deletesReq = 0;
        updatesReq = 0;
        noActions = 0;
        validActions = 0;
        flgProtect = ' ';
        longMsg = fix("", 800);
        infoMsg = fix("", 45);
        returnMsg = fix("", 75);
        stringOut = fix("", 45);
        startKey = fix("", 2);
        typeCdFilter = fix("", 2);
        typeDescFilter = fix("", 52);
        inTypeCd = fix("", 2);
        inTypeDesc = fix("", 50);
        rowNumber = 0;
        readLoopExit = false;
        db2Error = false;
        sqlcode = 0;
        dispSqlcode = 0;
        db2Action = fix("", 80);
        dclType = fix("", 2);
        dclDesc = fix("", 50);
    }

    // ------------------------------------------------------------------
    // entry
    // ------------------------------------------------------------------
    @Override
    public void handle(CicsContext cicsCtx) {
        this.cics = cicsCtx;
        p0000Main();
    }

    // COBOL: 0000-MAIN
    private void p0000Main() {
        eibcalen = cics.eibcalen();
        byte[] dfh = cics.commarea();
        if (dfh == null) dfh = new byte[0];

        initCcWorkArea();
        initMisc();
        Arrays.fill(wsCommarea, (byte) ' ');
        out.clear();
        attrs.clear();
        curPs = null;
        curRs = null;

        wsTranid = fix(LIT_THISTRANID, 4);
        setRet("");

        if (eibcalen == 0) {
            initCd();
            initThis();
            put(cd, CD_FROM_TRANID, 4, LIT_THISTRANID);
            put(cd, CD_FROM_PROGRAM, 8, LIT_THISPGM);
            cd[CD_USER_TYPE] = 'A';
            cd[CD_PGM_CONTEXT] = '0';
            put(cd, CD_LAST_MAP, 7, LIT_THISMAP);
            put(cd, CD_LAST_MAPSET, 7, LIT_THISMAPSET);
            tp[TP_SCREEN_NUM] = '1';
            tp[TP_LAST_PAGE] = '9';
        } else {
            initCd();
            initThis();
            int n1 = Math.min(CD_LEN, dfh.length);
            System.arraycopy(dfh, 0, cd, 0, n1);
            if (dfh.length > CD_LEN) {
                int n2 = Math.min(TP_LEN, dfh.length - CD_LEN);
                System.arraycopy(dfh, CD_LEN, tp, 0, n2);
            }
        }

        yyyyStorePfkey();

        if ((cdPgmEnter() && !eq(cdFromProgram(), LIT_THISPGM))
                || (aid("PFK03") && eq(cdFromTranid(), LIT_ADDTTRANID))) {
            initThis();
            cd[CD_PGM_CONTEXT] = '0';
            ccardAid = "ENTER";
            put(cd, CD_LAST_MAP, 7, LIT_THISMAP);
            tp[TP_SCREEN_NUM] = '1';
            tp[TP_LAST_PAGE] = '9';
        }

        if (eibcalen > 0 && eq(cdFromProgram(), LIT_THISPGM)) {
            p1000ReceiveMap();
        }

        boolean pfkValid = false;
        if (aid("ENTER") || aid("PFK02") || aid("PFK03") || aid("PFK07") || aid("PFK08")
                || (aid("PFK10") && caDeleteRequested())
                || (aid("PFK10") && caUpdateRequested())) {
            pfkValid = true;
        }
        if (!pfkValid) {
            ccardAid = "ENTER";
        }

        if (aid("PFK03")) {
            String ft = cdFromTranid();
            if (allEq(cd, CD_FROM_TRANID, 4, 0) || allSpaces(ft) || eq(ft, LIT_THISTRANID)) {
                put(cd, CD_TO_TRANID, 4, LIT_ADMINTRANID);
            } else {
                put(cd, CD_TO_TRANID, 4, ft);
            }
            String fp = cdFromProgram();
            if (allEq(cd, CD_FROM_PROGRAM, 8, 0) || allSpaces(fp) || eq(fp, LIT_THISPGM)) {
                put(cd, CD_TO_PROGRAM, 8, LIT_ADMINPGM);
            } else {
                put(cd, CD_TO_PROGRAM, 8, fp);
            }
            put(cd, CD_FROM_TRANID, 4, LIT_THISTRANID);
            put(cd, CD_FROM_PROGRAM, 8, LIT_THISPGM);
            cd[CD_USER_TYPE] = 'A';
            cd[CD_PGM_CONTEXT] = '0';
            put(cd, CD_LAST_MAPSET, 7, LIT_THISMAPSET);
            put(cd, CD_LAST_MAP, 7, LIT_THISMAP);
            cics.syncpoint(false);
            cics.xctl(rtrim(get(cd, CD_TO_PROGRAM, 8)), cd.clone());
            return;
        }

        if (aid("PFK02") && eq(cdFromProgram(), LIT_THISPGM)) {
            put(cd, CD_FROM_TRANID, 4, LIT_THISTRANID);
            put(cd, CD_FROM_PROGRAM, 8, LIT_THISPGM);
            cd[CD_USER_TYPE] = 'U';
            cd[CD_PGM_CONTEXT] = '0';
            put(cd, CD_LAST_MAPSET, 7, LIT_THISMAPSET);
            put(cd, CD_LAST_MAP, 7, LIT_THISMAP);
            put(cd, CD_TO_PROGRAM, 8, LIT_ADDTPGM);
            ccardNextMapset = fix(LIT_ADDTMAPSET, 7);
            ccardNextMap = fix(LIT_ADDTMAP, 7);
            setRet(MSG_EXIT);
            cd[CD_PGM_CONTEXT] = '0';
            cics.xctl(LIT_ADDTPGM, cd.clone());
            return;
        }

        if (!aid("PFK08")) {
            tp[TP_LAST_PAGE] = '9';
        }

        if (aid("PFK10")) {
            if ((caDeleteRequested() || caUpdateRequested())
                    && typeChangedNo() && descChangedNo() && rowSelChangedNo()) {
                // CONTINUE
            } else {
                ccardAid = "ENTER";
            }
        }

        p9998PrimingQuery();
        if (db2Error) {
            sendLongText();
            return;
        }

        if (inputError()) {
            ccardErrorMsg = returnMsg;
            put(cd, CD_FROM_PROGRAM, 8, LIT_THISPGM);
            put(cd, CD_LAST_MAPSET, 7, LIT_THISMAPSET);
            put(cd, CD_LAST_MAP, 7, LIT_THISMAP);
            ccardNextProg = fix(LIT_THISPGM, 8);
            ccardNextMapset = fix(LIT_THISMAPSET, 7);
            ccardNextMap = fix(LIT_THISMAP, 7);
            startKey = get(tp, TP_FIRST_CODE, 2);
            if (!typeNotOk() && !descNotOk()) {
                p8000ReadForward();
            }
            p2000SendMap();
            pCommonReturn();
            return;
        } else if (aid("PFK07") && caFirstPage()) {
            startKey = get(tp, TP_FIRST_CODE, 2);
            p8000ReadForward();
            p2000SendMap();
            pCommonReturn();
            return;
        } else if (aid("PFK03") || (cdPgmReenter() && !eq(cdFromProgram(), LIT_THISPGM))) {
            initCd();
            initThis();
            initMisc();
            put(cd, CD_FROM_TRANID, 4, LIT_THISTRANID);
            put(cd, CD_FROM_PROGRAM, 8, LIT_THISPGM);
            put(cd, CD_LAST_MAP, 7, LIT_THISMAP);
            put(cd, CD_LAST_MAPSET, 7, LIT_THISMAPSET);
            cd[CD_USER_TYPE] = 'A';
            cd[CD_PGM_CONTEXT] = '0';
            tp[TP_SCREEN_NUM] = '1';
            tp[TP_LAST_PAGE] = '9';
            startKey = get(tp, TP_FIRST_CODE, 2);
            p8000ReadForward();
            p2000SendMap();
            pCommonReturn();
            return;
        } else if (aid("PFK08") && caNextPageExists()) {
            startKey = get(tp, TP_LAST_CODE, 2);
            int sn = (tp[TP_SCREEN_NUM] - '0') + 1;
            tp[TP_SCREEN_NUM] = (byte) ('0' + (sn % 10));
            p8000ReadForward();
            Arrays.fill(editSelect, (byte) ' ');
            p2000SendMap();
            pCommonReturn();
            return;
        } else if (aid("PFK07") && !caFirstPage()) {
            startKey = get(tp, TP_FIRST_CODE, 2);
            int sn = Math.abs((tp[TP_SCREEN_NUM] - '0') - 1);
            tp[TP_SCREEN_NUM] = (byte) ('0' + (sn % 10));
            p8100ReadBackwards();
            Arrays.fill(editSelect, (byte) ' ');
            p2000SendMap();
            pCommonReturn();
            return;
        } else if (aid("ENTER") && deletesReq > 0 && eq(cdFromProgram(), LIT_THISPGM)) {
            startKey = get(tp, TP_FIRST_CODE, 2);
            if (!typeNotOk() && !descNotOk()) {
                p8000ReadForward();
            }
            p2000SendMap();
            pCommonReturn();
            return;
        } else if (aid("PFK10") && deletesReq > 0 && eq(cdFromProgram(), LIT_THISPGM)) {
            p9300DeleteRecord();
            if (caDeleteSucceeded()) {
                deleteStatus = 'Y';
            } else {
                deleteStatus = 0;
            }
            p2000SendMap();
            if (deletedYes()) {
                initCd();
                initThis();
                initMisc();
                cd[CD_PGM_CONTEXT] = '0';
                tp[TP_SCREEN_NUM] = '1';
                tp[TP_LAST_PAGE] = '9';
            }
            pCommonReturn();
            return;
        } else if (aid("ENTER") && updatesReq > 0 && eq(cdFromProgram(), LIT_THISPGM)) {
            startKey = get(tp, TP_FIRST_CODE, 2);
            if (!typeNotOk() && !descNotOk()) {
                p8000ReadForward();
            }
            p2000SendMap();
            pCommonReturn();
            return;
        } else if (aid("PFK10") && updatesReq > 0 && eq(cdFromProgram(), LIT_THISPGM)) {
            p9200UpdateRecord();
            if (caUpdateSucceeded()) {
                updateStatus = 'Y';
            }
            startKey = get(tp, TP_FIRST_CODE, 2);
            p8000ReadForward();
            p2000SendMap();
        } else {
            startKey = get(tp, TP_FIRST_CODE, 2);
            p8000ReadForward();
            p2000SendMap();
            pCommonReturn();
            return;
        }

        if (inputError()) {
            ccardErrorMsg = returnMsg;
            put(cd, CD_FROM_PROGRAM, 8, LIT_THISPGM);
            put(cd, CD_LAST_MAPSET, 7, LIT_THISMAPSET);
            put(cd, CD_LAST_MAP, 7, LIT_THISMAP);
            ccardNextProg = fix(LIT_THISPGM, 8);
            ccardNextMapset = fix(LIT_THISMAPSET, 7);
            ccardNextMap = fix(LIT_THISMAP, 7);
            pCommonReturn();
            return;
        }

        ccardNextProg = fix(LIT_THISPGM, 8);
        pCommonReturn();
    }

    // COBOL: COMMON-RETURN
    private void pCommonReturn() {
        put(cd, CD_FROM_TRANID, 4, LIT_THISTRANID);
        put(cd, CD_FROM_PROGRAM, 8, LIT_THISPGM);
        put(cd, CD_LAST_MAPSET, 7, LIT_THISMAPSET);
        put(cd, CD_LAST_MAP, 7, LIT_THISMAP);
        Arrays.fill(wsCommarea, (byte) ' ');
        System.arraycopy(cd, 0, wsCommarea, 0, CD_LEN);
        System.arraycopy(tp, 0, wsCommarea, CD_LEN, TP_LEN);
        cics.returnTo(LIT_THISTRANID, wsCommarea.clone());
    }

    // COBOL: YYYY-STORE-PFKEY
    private void yyyyStorePfkey() {
        String a = cics.eibaid();
        if (a == null) return;
        a = a.trim().toUpperCase();
        if (a.equals("ENTER")) {
            ccardAid = "ENTER";
        } else if (a.equals("CLEAR")) {
            ccardAid = "CLEAR";
        } else if (a.equals("PA1")) {
            ccardAid = "PA1  ";
        } else if (a.equals("PA2")) {
            ccardAid = "PA2  ";
        } else if (a.startsWith("PF")) {
            String d = a.substring(2);
            if (d.startsWith("K")) d = d.substring(1);
            try {
                int n = Integer.parseInt(d);
                if (n >= 1 && n <= 24) {
                    if (n > 12) n -= 12;
                    ccardAid = "PFK" + (n < 10 ? "0" : "") + n;
                }
            } catch (NumberFormatException e) {
                // unchanged
            }
        }
    }

    // COBOL: SEND-LONG-TEXT
    private void sendLongTextImpl() {
        cics.sendText(fix(longMsg, 800));
    }

    // ------------------------------------------------------------------
    // 1000 receive and edit
    // ------------------------------------------------------------------
    // COBOL: 1000-RECEIVE-MAP
    private void p1000ReceiveMap() {
        p1100ReceiveScreen();
        p1200EditInputs();
    }

    // COBOL: 1100-RECEIVE-SCREEN
    private void p1100ReceiveScreen() {
        Map<String, String> m = null;
        try {
            m = cics.receiveMap(LIT_THISMAP, LIT_THISMAPSET);
        } catch (RuntimeException e) {
            m = null;
        }
        inTypeCd = mv(m, "TRTYPE", 2);
        inTypeDesc = mv(m, "TRDESC", 50);
        for (int k = 1; k <= MAX_LINES; k++) {
            int off = (k - 1) * 52;
            editSelect[k - 1] = (byte) mv(m, "TRTSEL" + k, 1).charAt(0);
            put(screenIn, off, 2, mv(m, "TRTTYP" + k, 2));
            fillB(screenIn, off + 2, 50, 0);
            String d = mv(m, "TRTYPD" + k, 50);
            if (rtrim(d).equals("*") || allSpaces(d)) {
                // CONTINUE
            } else {
                put(screenIn, off + 2, 50, trimBoth(d));
            }
        }
    }

    // COBOL: 1200-EDIT-INPUTS
    private void p1200EditInputs() {
        inputFlag = '0';
        flgProtect = '0';
        p1210EditArray();
        p1230EditDesc();
        p1220EditTypecd();
        p1290CrossEdits();
    }

    // COBOL: 1210-EDIT-ARRAY
    private void p1210EditArray() {
        actionsReq = 0;
        noActions = 0;
        deletesReq = 0;
        updatesReq = 0;
        validActions = 0;

        if (typeChanged == 'Y' || descChanged == 'Y') {
            Arrays.fill(editSelect, (byte) ' ');
            return;
        }

        for (int k = 0; k < 7; k++) {
            int c = editSelect[k] & 0xff;
            if (c == ' ' || c == 0) noActions++;
            if (c == 'D') deletesReq++;
            if (c == 'U') updatesReq++;
        }
        actionsReq = MAX_LINES - noActions;
        validActions = deletesReq + updatesReq;

        iSelected = 0;
        badSel = 0;

        for (int k = MAX_LINES; k != 0; k--) {
            if (selOk(k)) {
                iSelected = k;
                if (moreThanOneAction()) {
                    editSelErr[k - 1] = '1';
                    badSel = 'Y';
                }
                if (updOn(k)) {
                    p1211EditArrayDesc(k);
                }
            } else if (selBlank(k)) {
                // CONTINUE
            } else {
                inputFlag = '1';
                editSelErr[k - 1] = '1';
                badSel = 'Y';
                setRet(MSG_INVALID_ACTION);
            }
        }

        if (iSelected == rowSelectedCa()) {
            rowSelChanged = 0;
        } else {
            rowSelChanged = 'Y';
            setRowSelectedCa(iSelected);
        }

        if (moreThanOneAction()) {
            inputFlag = '1';
            setRet(MSG_MORE_THAN_1);
        }
    }

    // COBOL: 1211-EDIT-ARRAY-DESC
    private void p1211EditArrayDesc(int r) {
        dataChanged = '0';
        String in = trimBoth(get(screenIn, (r - 1) * 52 + 2, 50));
        String ca = trimBoth(get(tp, TP_ROWS + (r - 1) * 52 + 2, 50));
        if (in.toUpperCase().equals(ca.toUpperCase()) && in.length() == ca.length()) {
            setRet(MSG_NO_CHANGES);
            return;
        } else {
            dataChanged = '1';
        }

        arrayDescFlg = '0';
        editVarName = fix("Transaction Desc", 25);
        alnumOnly = fix(get(screenIn, (r - 1) * 52 + 2, 50), 256);
        alnumLen = 50;
        p1240EditAlphanumReqd();
        arrayDescFlg = alnumFlag;
    }

    // COBOL: 1220-EDIT-TYPECD
    private void p1220EditTypecd() {
        editTypeFlag = ' ';

        if (allLow(inTypeCd) || allSpaces(inTypeCd) || inTypeCd.equals("00")) {
            editTypeFlag = ' ';
            typeCdFilter = "00";
            p1220Exit();
            return;
        }

        boolean numeric = Character.isDigit(inTypeCd.charAt(0)) && Character.isDigit(inTypeCd.charAt(1))
                && inTypeCd.charAt(0) < 128 && inTypeCd.charAt(1) < 128;
        if (!numeric) {
            inputFlag = '1';
            editTypeFlag = '0';
            flgProtect = '1';
            setRet("TYPE CODE FILTER,IF SUPPLIED MUST BE A 2 DIGIT NUMBER");
            p1220Exit();
            return;
        } else {
            typeCdFilter = inTypeCd;
            editTypeFlag = '1';
        }
        p1220Exit();
    }

    // COBOL: 1220-EDIT-TYPECD-EXIT
    private void p1220Exit() {
        String caCd = get(tp, TP_TYPE_CD, 2);
        if (inTypeCd.equals(caCd)
                || (typeBlank() && (caCd.equals("00") || allLow(caCd) || allSpaces(caCd)))) {
            typeChanged = 0;
        } else {
            initPaging();
            put(tp, TP_TYPE_CD, 2, inTypeCd);
            typeChanged = 'Y';
        }
    }

    // COBOL: 1230-EDIT-DESC
    private void p1230EditDesc() {
        editDescFlag = ' ';
        if (allLow(inTypeDesc) || allSpaces(inTypeDesc)) {
            editDescFlag = ' ';
            p1230Exit();
            return;
        } else {
            editDescFlag = '1';
        }
        if (descValid()) {
            String s = "%" + trimBoth(inTypeDesc) + "%";
            typeDescFilter = overlay(typeDescFilter, s, 52);
        }
        p1230Exit();
    }

    // COBOL: 1230-EDIT-DESC-EXIT
    private void p1230Exit() {
        String caD = get(tp, TP_TYPE_DESC, 50);
        if (inTypeDesc.equals(caD) || (descBlank() && (allLow(caD) || allSpaces(caD)))) {
            descChanged = 0;
        } else {
            initPaging();
            put(tp, TP_TYPE_DESC, 50, inTypeDesc);
            descChanged = 'Y';
        }
    }

    // COBOL: 1240-EDIT-ALPHANUM-REQD
    private void p1240EditAlphanumReqd() {
        alnumFlag = '0';
        String sub = alnumOnly.substring(0, alnumLen);

        if (allLow(sub) || allSpaces(sub) || trimBoth(sub).length() == 0) {
            inputFlag = '1';
            alnumFlag = 'B';
            if (retOff()) {
                setRet(trimBoth(editVarName) + " must be supplied.");
            }
            return;
        }

        StringBuilder conv = new StringBuilder(sub.length());
        for (int k = 0; k < sub.length(); k++) {
            char c = sub.charAt(k);
            boolean alnum = (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9');
            conv.append(alnum ? ' ' : c);
        }
        alnumOnly = overlay(alnumOnly, conv.toString(), 256);

        if (trimBoth(conv.toString()).length() == 0) {
            // CONTINUE
        } else {
            inputFlag = '1';
            alnumFlag = '0';
            if (retOff()) {
                setRet(trimBoth(editVarName) + " can have numbers or alphabets only.");
            }
            return;
        }
        alnumFlag = 0;
    }

    // COBOL: 1290-CROSS-EDITS
    private void p1290CrossEdits() {
        if (typeValid() || descValid()) {
            // CONTINUE
        } else {
            return;
        }
        p9100CheckFilters();
        if (recordsCount == 0) {
            inputFlag = '1';
            if (typeValid()) editTypeFlag = '0';
            if (descValid()) editDescFlag = '0';
            flgProtect = '1';
            setRet("No Records found for these filter conditions");
        }
    }

    // ------------------------------------------------------------------
    // 2000 send map
    // ------------------------------------------------------------------
    // COBOL: 2000-SEND-MAP
    private void p2000SendMap() {
        p2100ScreenInit();
        p2200SetupArrayAttribs();
        p2300ScreenArrayInit();
        p2400SetupScreenAttrs();
        p2500SetupMessage();
        p2600SendScreen();
    }

    // COBOL: 2100-SCREEN-INIT
    private void p2100ScreenInit() {
        out.clear();
        attrs.clear();
        LocalDateTime now = LocalDateTime.now();

        out.put("TITLE01", fix(TITLE01, 40));
        out.put("TITLE02", fix(TITLE02, 40));
        out.put("TRNNAME", fix(LIT_THISTRANID, 4));
        out.put("PGMNAME", fix(LIT_THISPGM, 8));

        String mm = two(now.getMonthValue());
        String dd = two(now.getDayOfMonth());
        String yy = two(now.getYear() % 100);
        out.put("CURDATE", mm + "/" + dd + "/" + yy);
        out.put("CURTIME", two(now.getHour()) + ":" + two(now.getMinute()) + ":" + two(now.getSecond()));

        out.put("PAGENO", fix(String.valueOf(ch(tp, TP_SCREEN_NUM)), 3));

        infoMsg = fix("", 45);
        out.put("INFOMSG", fix(infoMsg, 45));
        attrs.put("INFOMSGC", "DFHBMDAR");
    }

    private static String two(int v) {
        return (v < 10 ? "0" : "") + v;
    }

    // COBOL: 2200-SETUP-ARRAY-ATTRIBS
    private void p2200SetupArrayAttribs() {
        for (int k = MAX_LINES; k != 0; k--) {
            attrs.put("TRTYPD" + k + "A", "DFHBMPRF");
            if (rowOutLow(k) || flgProtect == '1') {
                attrs.put("TRTSEL" + k + "A", "DFHBMPRO");
            } else {
                if (editSelErr[k - 1] == '1') {
                    attrs.put("TRTSEL" + k + "C", "DFHRED");
                    attrs.put("TRTSEL" + k + "L", "-1");
                }
                if (delOn(k) && onlyOneValid() && badActionsNo()) {
                    attrs.put("TRTTYP" + k + "C", "DFHNEUTR");
                    attrs.put("TRTYPD" + k + "C", "DFHNEUTR");
                    attrs.put("TRTSEL" + k + "L", "-1");
                }
                if (updOn(k) && onlyOneValid() && badActionsNo()) {
                    attrs.put("TRTTYP" + k + "C", "DFHNEUTR");
                    if (updateCompleted()) {
                        attrs.put("TRTSEL" + k + "L", "-1");
                        attrs.put("TRTYPD" + k + "C", "DFHNEUTR");
                    } else {
                        attrs.put("TRTYPD" + k + "L", "-1");
                        attrs.put("TRTYPD" + k + "A", "DFHBMFSE");
                        if (!rowDescValid()) {
                            attrs.put("TRTYPD" + k + "C", "DFHRED");
                        }
                    }
                }
                attrs.put("TRTSEL" + k + "A", "DFHBMFSE");
            }
        }
    }

    // COBOL: 2300-SCREEN-ARRAY-INIT
    private void p2300ScreenArrayInit() {
        for (int k = 1; k <= MAX_LINES; k++) {
            if (rowOutLow(k)) {
                continue;
            }
            int caOff = TP_ROWS + (k - 1) * 52;
            if (delOn(k) && onlyOneValid() && badActionsNo()) {
                if (deletedYes()) {
                    editSelect[k - 1] = ' ';
                } else {
                    tp[TP_DELETE_FLAG] = 'Y';
                }
            }

            out.put("TRTTYP" + k, get(tp, caOff, 2));

            if (updOn(k) && onlyOneValid() && badActionsNo()) {
                if (updateCompleted()) {
                    editSelect[k - 1] = ' ';
                } else {
                    tp[TP_UPDATE_FLAG] = 'Y';
                }
                if (dataChanged == '1') {
                    if (arrayDescFlg == 'B') {
                        out.put("TRTYPD" + k, fix("*", 50));
                    } else {
                        out.put("TRTYPD" + k, get(screenIn, (k - 1) * 52 + 2, 50));
                    }
                } else {
                    out.put("TRTYPD" + k, get(tp, caOff + 2, 50));
                }
            } else {
                out.put("TRTYPD" + k, get(tp, caOff + 2, 50));
            }

            out.put("TRTSEL" + k, String.valueOf((char) (editSelect[k - 1] & 0xff)));
        }
    }

    // COBOL: 2400-SETUP-SCREEN-ATTRS
    private void p2400SetupScreenAttrs() {
        if (eibcalen == 0 || (cdPgmEnter() && eq(cdFromProgram(), LIT_ADMINPGM))) {
            // CONTINUE
        } else {
            if (actionsReq > 0) {
                out.put("TRTYPE", fix(inTypeCd, 2));
                attrs.put("TRTYPEA", "DFHBMASF");
                attrs.put("TRTYPEC", "DFHBLUE");
            } else if (typeValid() || typeNotOk()) {
                out.put("TRTYPE", fix(inTypeCd, 2));
                attrs.put("TRTYPEA", "DFHBMFSE");
            } else if (inTypeCd.equals("00")) {
                out.remove("TRTYPE");
            } else {
                out.remove("TRTYPE");
                attrs.put("TRTYPEA", "DFHBMFSE");
            }

            if (actionsReq > 0) {
                out.put("TRDESC", fix(inTypeDesc, 50));
                attrs.put("TRDESCA", "DFHBMASF");
                attrs.put("TRDESCC", "DFHBLUE");
            } else if (descValid() || descNotOk()) {
                out.put("TRDESC", fix(inTypeDesc, 50));
                attrs.put("TRDESCA", "DFHBMFSE");
            } else {
                attrs.put("TRDESCA", "DFHBMFSE");
            }
        }

        if (typeNotOk()) {
            attrs.put("TRTYPEC", "DFHRED");
            attrs.put("TRTYPEL", "-1");
        }
        if (descNotOk()) {
            attrs.put("TRDESCC", "DFHRED");
            attrs.put("TRDESCL", "-1");
        }

        if (inputOk()) {
            if (actionsReq > 0 && !aid("PFK07") && !aid("PFK08")) {
                // CONTINUE
            } else {
                attrs.put("TRTYPEL", "-1");
            }
        }
    }

    // COBOL: 2500-SETUP-MESSAGE
    private void p2500SetupMessage() {
        if (deletedYes()) {
            setInfo(MSG_DELETE_OK);
        } else if (updateCompleted()) {
            setInfo(MSG_UPDATE_OK);
        } else if (typeNotOk() || descNotOk()) {
            // CONTINUE
        } else if (aid("ENTER") && deletesReq > 0 && actionsReq == 1 && validActions == 1) {
            if (noInfo() && typeChangedNo() && descChangedNo()) {
                setInfo(MSG_DELETE);
            }
        } else if (aid("ENTER") && updatesReq > 0 && actionsReq == 1 && validActions == 1) {
            if (noInfo() && typeChangedNo() && descChangedNo()) {
                setInfo(MSG_UPDATE);
            }
        } else if (aid("PFK07") && caFirstPage()) {
            setRet("No previous pages to display");
        } else if (aid("PFK08") && caNextPageNotExists() && caLastPageShown()) {
            setRet("No more pages to display");
        } else if (aid("PFK08") && caNextPageNotExists()) {
            if (noInfo()) {
                setInfo(MSG_REC_ACTIONS);
            }
            if (!caLastPageShown() && caNextPageNotExists()) {
                tp[TP_LAST_PAGE] = '0';
            }
        } else if (noInfo() || caNextPageExists()) {
            setInfo(MSG_REC_ACTIONS);
        } else {
            infoMsg = fix("", 45);
        }

        out.put("ERRMSG", fix(returnMsg, 78));

        int len = trimBoth(infoMsg).length();
        int mid = (45 - len) / 2 + 1;
        if (len > 0) {
            stringOut = overlay(stringOut, "", 45);
            StringBuilder sb = new StringBuilder(fix(stringOut, 45));
            String seg = infoMsg.substring(0, len);
            for (int k = 0; k < len; k++) {
                sb.setCharAt(mid - 1 + k, seg.charAt(k));
            }
            stringOut = sb.toString();
        }

        if (!noInfo() && !retIs(MSG_NO_RECORDS)) {
            out.put("INFOMSG", fix(stringOut, 45));
            attrs.put("INFOMSGC", "DFHNEUTR");
        }
    }

    // COBOL: 2600-SEND-SCREEN
    private void p2600SendScreen() {
        cics.sendMap(LIT_THISMAP, LIT_THISMAPSET, new LinkedHashMap<>(out), true);
    }

    // ------------------------------------------------------------------
    // 8000 cursors
    // ------------------------------------------------------------------
    // COBOL: 8000-READ-FORWARD
    private void p8000ReadForward() {
        fillB(tp, TP_ROWS, 364, 0);

        p9400OpenForwardCursor();
        if (db2Error) {
            return;
        }

        rowNumber = 0;
        tp[TP_NEXT_PAGE] = 'Y';
        readLoopExit = false;

        while (!readLoopExit) {
            dclType = fix("", 2);
            dclDesc = fix("", 50);

            fetchCursor();
            dispSqlcode = sqlcode;

            if (sqlcode == 0) {
                rowNumber++;
                int off = TP_ROWS + (rowNumber - 1) * 52;
                put(tp, off, 2, dclType);
                put(tp, off + 2, 50, dclDesc);
                if (rowNumber == 1) {
                    put(tp, TP_FIRST_CODE, 2, dclType);
                    if (tp[TP_SCREEN_NUM] == '0') {
                        tp[TP_SCREEN_NUM] = (byte) ('0' + ((tp[TP_SCREEN_NUM] - '0' + 1) % 10));
                    }
                }
                if (rowNumber == MAX_LINES) {
                    readLoopExit = true;
                    put(tp, TP_LAST_CODE, 2, dclType);

                    fetchCursor();
                    dispSqlcode = sqlcode;

                    if (sqlcode == 0) {
                        tp[TP_NEXT_PAGE] = 'Y';
                        put(tp, TP_LAST_CODE, 2, dclType);
                    } else if (sqlcode == 100) {
                        tp[TP_NEXT_PAGE] = 0;
                        if (retOff() && aid("PFK08")) {
                            setRet(MSG_NO_MORE);
                        }
                    } else {
                        readLoopExit = true;
                        if (retOff()) {
                            db2Action = fix("C-TR-TYPE-FORWARD fetch", 80);
                            p9999FormatDb2Message();
                        }
                    }
                }
            } else if (sqlcode == 100) {
                readLoopExit = true;
                tp[TP_NEXT_PAGE] = 0;
                put(tp, TP_LAST_CODE, 2, dclType);
                if (retOff() && aid("PFK08")) {
                    setRet(MSG_NO_MORE);
                }
                if (ch(tp, TP_SCREEN_NUM) == '1' && rowNumber == 0) {
                    setRet(MSG_NO_RECORDS);
                }
            } else {
                readLoopExit = true;
                db2Error = true;
                if (retOff()) {
                    db2Action = fix("C-TR-TYPE-FORWARD close", 80);
                    p9999FormatDb2Message();
                }
            }
        }

        p9450CloseForwardCursor();
    }

    // COBOL: 8100-READ-BACKWARDS
    private void p8100ReadBackwards() {
        fillB(tp, TP_ROWS, 364, 0);
        System.arraycopy(tp, TP_FIRST_CODE, tp, TP_LAST_CODE, 2);

        rowNumber = MAX_LINES;
        tp[TP_NEXT_PAGE] = 'Y';
        readLoopExit = false;

        p9500OpenBackwardCursor();

        while (!readLoopExit) {
            dclType = fix("", 2);
            dclDesc = fix("", 50);

            fetchCursor();
            dispSqlcode = sqlcode;

            if (sqlcode == 0) {
                int off = TP_ROWS + (rowNumber - 1) * 52;
                put(tp, off, 2, dclType);
                put(tp, off + 2, 50, dclDesc);
                rowNumber--;
                if (rowNumber == 0) {
                    readLoopExit = true;
                    put(tp, TP_FIRST_CODE, 2, dclType);
                }
            } else {
                readLoopExit = true;
                db2Error = true;
                if (retOff()) {
                    db2Action = fix("Error on fetch Cursor C-TR-TYPE-BACKWARD", 80);
                    p9999FormatDb2Message();
                }
            }
        }

        // COBOL: 8100-READ-BACKWARDS-EXIT
        p9550CloseBackCursor();
    }

    // ------------------------------------------------------------------
    // 9xxx database
    // ------------------------------------------------------------------
    private int sqlcodeOf(SQLException e) {
        String st = e.getSQLState();
        if (st != null && st.equals("23503")) return -532;
        int c = e.getErrorCode();
        if (c == 0) return -1;
        return c > 0 ? -c : c;
    }

    private void appendFilters(StringBuilder sb, List<String> params) {
        if (editTypeFlag == '1') {
            sb.append(" AND TR_TYPE = ?");
            params.add(typeCdFilter);
        }
        if (editDescFlag == '1') {
            sb.append(" AND TR_DESCRIPTION LIKE ?");
            params.add(trimBoth(typeDescFilter));
        }
    }

    private void closeCursorQuiet() {
        try {
            if (curRs != null) curRs.close();
        } catch (SQLException e) {
            // ignore
        }
        try {
            if (curPs != null) curPs.close();
        } catch (SQLException e) {
            // ignore
        }
        curRs = null;
        curPs = null;
    }

    private void openCursor(boolean forward) {
        StringBuilder sb = new StringBuilder("SELECT TR_TYPE, TR_DESCRIPTION FROM CARDDEMO.TRANSACTION_TYPE WHERE TR_TYPE ");
        sb.append(forward ? ">= ?" : "< ?");
        List<String> params = new ArrayList<>();
        params.add(startKey);
        appendFilters(sb, params);
        sb.append(forward ? " ORDER BY TR_TYPE" : " ORDER BY TR_TYPE DESC");
        try {
            Connection c = Db.connection();
            curPs = c.prepareStatement(sb.toString());
            for (int k = 0; k < params.size(); k++) {
                curPs.setString(k + 1, params.get(k));
            }
            curRs = curPs.executeQuery();
            sqlcode = 0;
        } catch (SQLException e) {
            closeCursorQuiet();
            sqlcode = sqlcodeOf(e);
        } catch (RuntimeException e) {
            closeCursorQuiet();
            sqlcode = -1;
        }
    }

    private void fetchCursor() {
        if (curRs == null) {
            sqlcode = -501;
            return;
        }
        try {
            if (curRs.next()) {
                String t = curRs.getString(1);
                String d = curRs.getString(2);
                dclType = fix(t, 2);
                dclDesc = fix(d, 50);
                sqlcode = 0;
            } else {
                sqlcode = 100;
            }
        } catch (SQLException e) {
            sqlcode = sqlcodeOf(e);
        }
    }

    private void closeCursor() {
        if (curRs == null && curPs == null) {
            sqlcode = -501;
            return;
        }
        closeCursorQuiet();
        sqlcode = 0;
    }

    // COBOL: 9100-CHECK-FILTERS
    private void p9100CheckFilters() {
        StringBuilder sb = new StringBuilder("SELECT COUNT(1) FROM CARDDEMO.TRANSACTION_TYPE WHERE 1=1");
        List<String> params = new ArrayList<>();
        appendFilters(sb, params);
        try (PreparedStatement ps = Db.connection().prepareStatement(sb.toString())) {
            for (int k = 0; k < params.size(); k++) {
                ps.setString(k + 1, params.get(k));
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    recordsCount = rs.getInt(1);
                }
            }
            sqlcode = 0;
        } catch (SQLException e) {
            sqlcode = sqlcodeOf(e);
        } catch (RuntimeException e) {
            sqlcode = -1;
        }
        dispSqlcode = sqlcode;

        if (sqlcode == 0) {
            // CONTINUE
        } else {
            inputFlag = '1';
            if (retOff()) {
                db2Action = fix("Error reading TRANSACTION_TYPE table ", 80);
                p9999FormatDb2Message();
            }
        }
    }

    // COBOL: 9200-UPDATE-RECORD
    private void p9200UpdateRecord() {
        int off = (iSelected - 1) * 52;
        dclType = get(screenIn, off, 2);
        dclDesc = fix(trimBoth(get(screenIn, off + 2, 50)), 50);

        try (PreparedStatement ps = Db.connection().prepareStatement(
                "UPDATE CARDDEMO.TRANSACTION_TYPE SET TR_DESCRIPTION = ? WHERE TR_TYPE = ?")) {
            ps.setString(1, dclDesc);
            ps.setString(2, dclType);
            int n = ps.executeUpdate();
            sqlcode = n == 0 ? 100 : 0;
        } catch (SQLException e) {
            sqlcode = sqlcodeOf(e);
        } catch (RuntimeException e) {
            sqlcode = -1;
        }
        dispSqlcode = sqlcode;

        if (sqlcode == 0) {
            cics.syncpoint(false);
            tp[TP_UPDATE_FLAG] = 0;
            if (noInfo()) {
                setInfo(MSG_UPDATE_OK);
            }
        } else if (sqlcode == 100) {
            tp[TP_UPDATE_FLAG] = 'Y';
            if (retOff()) {
                db2Action = fix("Record not found. Deleted by others ? ", 80);
                p9999FormatDb2Message();
            }
        } else if (sqlcode == -911) {
            tp[TP_UPDATE_FLAG] = 'Y';
            inputFlag = '1';
            if (retOff()) {
                db2Action = fix("Deadlock. Someone else updating ?", 80);
                p9999FormatDb2Message();
            }
        } else if (sqlcode < 0) {
            tp[TP_UPDATE_FLAG] = 'Y';
            if (retOff()) {
                db2Action = fix("Update failed with", 80);
                p9999FormatDb2Message();
            }
        }
    }

    // COBOL: 9300-DELETE-RECORD
    private void p9300DeleteRecord() {
        dclType = get(screenIn, (iSelected - 1) * 52, 2);

        try (PreparedStatement ps = Db.connection().prepareStatement(
                "DELETE FROM CARDDEMO.TRANSACTION_TYPE WHERE TR_TYPE = ?")) {
            ps.setString(1, dclType);
            int n = ps.executeUpdate();
            sqlcode = n == 0 ? 100 : 0;
        } catch (SQLException e) {
            sqlcode = sqlcodeOf(e);
        } catch (RuntimeException e) {
            sqlcode = -1;
        }
        dispSqlcode = sqlcode;

        if (sqlcode == 0) {
            cics.syncpoint(false);
            tp[TP_DELETE_FLAG] = 0;
            if (noInfo()) {
                setInfo(MSG_DELETE_OK);
            }
        } else if (sqlcode == -532) {
            tp[TP_DELETE_FLAG] = 'Y';
            if (retOff()) {
                db2Action = fix("Please delete associated child records first:", 80);
                p9999FormatDb2Message();
            }
        } else {
            if (retOff()) {
                db2Action = fix("Delete failed with message:", 80);
                p9999FormatDb2Message();
            }
        }
    }

    // COBOL: 9400-OPEN-FORWARD-CURSOR
    private void p9400OpenForwardCursor() {
        openCursor(true);
        dispSqlcode = sqlcode;
        if (sqlcode == 0) {
            // CONTINUE
        } else {
            db2Error = true;
            if (retOff()) {
                db2Action = fix("C-TR-TYPE-FORWARD Open", 80);
                p9999FormatDb2Message();
            }
        }
    }

    // COBOL: 9450-CLOSE-FORWARD-CURSOR
    private void p9450CloseForwardCursor() {
        closeCursor();
        dispSqlcode = sqlcode;
        if (sqlcode == 0) {
            // CONTINUE
        } else {
            db2Error = true;
            if (retOff()) {
                db2Action = fix("C-TR-TYPE-FORWARD close", 80);
                p9999FormatDb2Message();
            }
        }
    }

    // COBOL: 9500-OPEN-BACKWARD-CURSOR
    private void p9500OpenBackwardCursor() {
        openCursor(false);
        dispSqlcode = sqlcode;
        if (sqlcode == 0) {
            // CONTINUE
        } else {
            db2Error = true;
            if (retOff()) {
                db2Action = fix("C-TR-TYPE-BACKWARD Open", 80);
                p9999FormatDb2Message();
            }
        }
    }

    // COBOL: 9550-CLOSE-BACK-CURSOR
    private void p9550CloseBackCursor() {
        closeCursor();
        dispSqlcode = sqlcode;
        if (sqlcode == 0) {
            // CONTINUE
        } else {
            db2Error = true;
            if (retOff()) {
                db2Action = fix("C-TR-TYPE-BACKWARD close", 80);
                p9999FormatDb2Message();
            }
        }
    }

    // COBOL: 9998-PRIMING-QUERY
    private void p9998PrimingQuery() {
        try (Statement s = Db.connection().createStatement()) {
            s.execute("SELECT 1");
            sqlcode = 0;
        } catch (SQLException e) {
            sqlcode = sqlcodeOf(e);
        } catch (RuntimeException e) {
            sqlcode = -1;
        }
        dispSqlcode = sqlcode;
        if (sqlcode != 0) {
            db2Error = true;
            db2Action = fix("Db2 priming query", 80);
            p9999FormatDb2Message();
        }
    }

    // COBOL: 9999-FORMAT-DB2-MESSAGE
    private void p9999FormatDb2Message() {
        String text = trimBoth(db2Action) + " SQLCODE:" + dispSqlcode;
        setRet(text);
        longMsg = fix("Db2 error. " + text, 800);
    }

    // COBOL: SEND-LONG-TEXT
    private void sendLongText() {
        sendLongTextImpl();
    }
}
