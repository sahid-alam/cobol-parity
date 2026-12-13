package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Cocrdupc implements CobolProgram {

    // ---- literals ----
    private static final String LIT_THISPGM = "COCRDUPC";
    private static final String LIT_THISTRANID = "CCUP";
    private static final String LIT_THISMAPSET = "COCRDUP";
    private static final String LIT_THISMAP = "CCRDUPA";
    private static final String LIT_CCLISTPGM = "COCRDLIC";
    private static final String LIT_CCLISTMAPSET = "COCRDLI";
    private static final String LIT_MENUPGM = "COMEN01C";
    private static final String LIT_MENUTRANID = "CM00";
    private static final String LIT_CARDFILENAME = "CARDDAT";

    private static final String TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String TITLE02 = "              CardDemo                  ";

    // BMS attribute / colour constants (ASCII renderings)
    private static final String DFHBMFSE = "A";
    private static final String DFHBMPRF = "/";
    private static final String DFHBMDAR = "<";
    private static final String DFHBMBRY = "H";
    private static final String DFHRED = "2";
    private static final String DFHDFCOL = "\0";

    // info messages (88 on WS-INFO-MSG)
    private static final String MSG_FOUND = "Details of selected card shown above";
    private static final String MSG_PROMPT_KEYS = "Please enter Account and Card Number";
    private static final String MSG_PROMPT_CHANGES = "Update card details presented above.";
    private static final String MSG_PROMPT_CONFIRM = "Changes validated.Press F5 to save";
    private static final String MSG_UPDATE_OK = "Changes committed to database";
    private static final String MSG_FAILURE = "Changes unsuccessful. Please try again";

    // return messages (88 on WS-RETURN-MSG)
    private static final String MSG_PROMPT_ACCT = "Account number not provided";
    private static final String MSG_PROMPT_CARD = "Card number not provided";
    private static final String MSG_PROMPT_NAME = "Card name not provided";
    private static final String MSG_NAME_ALPHA = "Card name can only contain alphabets and spaces";
    private static final String MSG_NO_CRITERIA = "No input received";
    private static final String MSG_NO_CHANGES = "No change detected with respect to values fetched.";
    private static final String MSG_STATUS_YN = "Card Active Status must be Y or N";
    private static final String MSG_MONTH = "Card expiry month must be between 1 and 12";
    private static final String MSG_YEAR = "Invalid card expiry year";
    private static final String MSG_NO_COMBO = "Did not find cards for this search condition";
    private static final String MSG_NO_LOCK = "Could not lock record for update";
    private static final String MSG_CHANGED = "Record changed by some one else. Please review";
    private static final String MSG_UPD_FAILED = "Update of record failed";

    // ---- CARDDEMO-COMMAREA offsets (length 160) ----
    private static final int CA_LEN = 160;
    private static final int CA_FROM_TRANID = 0;
    private static final int CA_FROM_PROGRAM = 4;
    private static final int CA_TO_TRANID = 12;
    private static final int CA_TO_PROGRAM = 16;
    private static final int CA_USER_TYPE = 32;
    private static final int CA_PGM_CONTEXT = 33;
    private static final int CA_ACCT_ID = 118;
    private static final int CA_ACCT_STATUS = 129;
    private static final int CA_CARD_NUM = 130;
    private static final int CA_LAST_MAP = 146;
    private static final int CA_LAST_MAPSET = 153;

    // ---- WS-THIS-PROGCOMMAREA offsets (length 329) ----
    private static final int PA_LEN = 329;
    private static final int PA_ACTION = 0;
    private static final int OLD_ACCTID = 1;
    private static final int OLD_CARDID = 12;
    private static final int OLD_CVV = 28;
    private static final int OLD_CARDDATA = 31;
    private static final int OLD_CRDNAME = 31;
    private static final int OLD_EXPYEAR = 81;
    private static final int OLD_EXPMON = 85;
    private static final int OLD_EXPDAY = 87;
    private static final int OLD_CRDSTCD = 89;
    private static final int NEW_BASE = 90;
    private static final int NEW_ACCTID = 90;
    private static final int NEW_CARDID = 101;
    private static final int NEW_CVV = 117;
    private static final int NEW_CARDDATA = 120;
    private static final int NEW_CRDNAME = 120;
    private static final int NEW_EXPYEAR = 170;
    private static final int NEW_EXPMON = 174;
    private static final int NEW_EXPDAY = 176;
    private static final int NEW_CRDSTCD = 178;
    private static final int UPD_BASE = 179;
    private static final int UPD_ACCT_ID = 195;
    private static final int UPD_CVV = 206;

    // ---- state ----
    private CicsContext cics;
    private CobRecord ca = new CobRecord(CA_LEN);
    private CobRecord pa = new CobRecord(PA_LEN);
    private CobRecord cardRec = new CobRecord(150);
    private CobRecord ccAcctId = new CobRecord(11);
    private CobRecord ccCardNum = new CobRecord(16);
    private String ccAid;
    private String ccNextProg;
    private String ccNextMapset;
    private String ccNextMap;
    private String ccErrorMsg;

    private char inputFlag;
    private char acctFlag;
    private char cardFlag;
    private char nameFlag;
    private char statusFlag;
    private char monFlag;
    private char yearFlag;
    private boolean pfkValid;
    private String returnMsg;
    private String infoMsg;
    private String abendCode;
    private String abendCulprit;
    private String abendReason;
    private String abendMsg;
    private boolean ended;
    private final Map<String, String> fields = new LinkedHashMap<>();

    public Cocrdupc() {
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------
    private static String pad(String s, int n) {
        if (s.length() >= n) {
            return s.substring(0, n);
        }
        return s + " ".repeat(n - s.length());
    }

    private static boolean allOf(String s, char c) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) != c) {
                return false;
            }
        }
        return true;
    }

    private static boolean lowOrSpaces(String s) {
        return allOf(s, '\0') || allOf(s, ' ');
    }

    private static boolean allDigits(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return s.length() > 0;
    }

    private static boolean numZero(String s) {
        for (int i = 0; i < s.length(); i++) {
            if ((s.charAt(i) & 0x0F) != 0) {
                return false;
            }
        }
        return true;
    }

    private static String upper(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 'a' && c <= 'z') {
                c = (char) (c - 32);
            }
            sb.append(c);
        }
        return sb.toString();
    }

    private String caGet(int off, int len) {
        return ca.getAlpha(off, len);
    }

    private void caPut(int off, int len, String s) {
        ca.putAlpha(off, len, s);
    }

    private String paGet(int off, int len) {
        return pa.getAlpha(off, len);
    }

    private void paPut(int off, int len, String s) {
        pa.putAlpha(off, len, s);
    }

    private static void fillBytes(CobRecord r, int off, int len, byte b) {
        Arrays.fill(r.bytes(), off, off + len, b);
    }

    private char action() {
        return paGet(PA_ACTION, 1).charAt(0);
    }

    private void setAction(char c) {
        paPut(PA_ACTION, 1, String.valueOf(c));
    }

    private boolean detailsNotFetched() {
        char c = action();
        return c == '\0' || c == ' ';
    }

    private boolean changesOkNotConfirmed() {
        return action() == 'N';
    }

    private boolean changesNotOk() {
        return action() == 'E';
    }

    private boolean showDetails() {
        return action() == 'S';
    }

    private boolean changesDone() {
        return action() == 'C';
    }

    private boolean changesFailed() {
        char c = action();
        return c == 'L' || c == 'F';
    }

    private boolean changesMade() {
        char c = action();
        return c == 'E' || c == 'N' || c == 'C' || c == 'L' || c == 'F';
    }

    private boolean pgmEnter() {
        return caGet(CA_PGM_CONTEXT, 1).charAt(0) == '0';
    }

    private boolean pgmReenter() {
        return caGet(CA_PGM_CONTEXT, 1).charAt(0) == '1';
    }

    private void setPgmEnter() {
        caPut(CA_PGM_CONTEXT, 1, "0");
    }

    private void setPgmReenter() {
        caPut(CA_PGM_CONTEXT, 1, "1");
    }

    private boolean retOff() {
        return allOf(returnMsg, ' ');
    }

    private boolean retIs(String lit) {
        return returnMsg.equals(pad(lit, 75));
    }

    private void setRet(String lit) {
        returnMsg = pad(lit, 75);
    }

    private boolean infoIs(String lit) {
        return infoMsg.equals(pad(lit, 40));
    }

    private void setInfo(String lit) {
        infoMsg = pad(lit, 40);
    }

    private boolean noInfo() {
        return lowOrSpaces(infoMsg);
    }

    private boolean inputError() {
        return inputFlag == '1';
    }

    private void put(String key, String val) {
        fields.put(key, val);
    }

    private void putLow(String key) {
        fields.remove(key);
    }

    private void initCommarea() {
        fillBytes(ca, 0, CA_LEN, (byte) ' ');
        caPut(CA_PGM_CONTEXT, 1, "0");
        caPut(34, 9, "000000000");
        caPut(CA_ACCT_ID, 11, "00000000000");
        caPut(CA_CARD_NUM, 16, "0000000000000000");
    }

    private void initProgCommarea() {
        fillBytes(pa, 0, PA_LEN, (byte) ' ');
        paPut(UPD_ACCT_ID, 11, "00000000000");
        paPut(UPD_CVV, 3, "000");
    }

    private void initMisc() {
        inputFlag = ' ';
        acctFlag = ' ';
        cardFlag = ' ';
        nameFlag = ' ';
        statusFlag = ' ';
        monFlag = ' ';
        yearFlag = ' ';
        pfkValid = false;
        returnMsg = pad("", 75);
        infoMsg = pad("", 40);
    }

    // ------------------------------------------------------------------
    // COBOL: 0000-MAIN
    // ------------------------------------------------------------------
    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        ended = false;
        ccNextProg = "";
        ccNextMapset = "";
        ccNextMap = "";
        ccErrorMsg = "";
        ccAid = "     ";
        ccAcctId.fill((byte) ' ');
        ccCardNum.fill((byte) ' ');
        abendCode = pad("", 4);
        abendCulprit = pad("", 8);
        abendReason = pad("", 50);
        abendMsg = pad("", 72);
        cardRec.fill((byte) ' ');
        initMisc();
        initCommarea();
        initProgCommarea();
        fields.clear();

        setRet("");

        byte[] src = cics.commarea();
        if (src == null) {
            src = new byte[0];
        }
        int calen = cics.eibcalen();
        int avail = Math.min(calen, src.length);

        // reading CDEMO-FROM-PROGRAM from the passed area (only if EIBCALEN > 0)
        boolean fresh = false;
        if (calen == 0) {
            fresh = true;
        } else {
            byte[] tmp = new byte[CA_LEN];
            Arrays.fill(tmp, (byte) ' ');
            System.arraycopy(src, 0, tmp, 0, Math.min(avail, CA_LEN));
            ca.copyFrom(tmp);
            String fromPgm = caGet(CA_FROM_PROGRAM, 8);
            if (fromPgm.equals(LIT_MENUPGM) && !pgmReenter()) {
                fresh = true;
            }
        }
        if (fresh) {
            initCommarea();
            initProgCommarea();
            setPgmEnter();
            setAction('\0');
        } else {
            byte[] tmp2 = new byte[PA_LEN];
            Arrays.fill(tmp2, (byte) ' ');
            if (avail > CA_LEN) {
                System.arraycopy(src, CA_LEN, tmp2, 0, Math.min(avail - CA_LEN, PA_LEN));
            }
            pa.copyFrom(tmp2);
        }

        yyyyStorePfkey();

        pfkValid = false;
        if (ccAid.equals("ENTER")
                || ccAid.equals("PFK03")
                || (ccAid.equals("PFK05") && changesOkNotConfirmed())
                || (ccAid.equals("PFK12") && !detailsNotFetched())) {
            pfkValid = true;
        }
        if (!pfkValid) {
            ccAid = "ENTER";
        }

        String lastMapset = caGet(CA_LAST_MAPSET, 7);
        String fromPgm = caGet(CA_FROM_PROGRAM, 8);

        if (ccAid.equals("PFK03")
                || (changesDone() && lastMapset.equals(LIT_CCLISTMAPSET))
                || (changesFailed() && lastMapset.equals(LIT_CCLISTMAPSET))) {
            ccAid = "PFK03";
            String fromTran = caGet(CA_FROM_TRANID, 4);
            if (lowOrSpaces(fromTran)) {
                caPut(CA_TO_TRANID, 4, LIT_MENUTRANID);
            } else {
                caPut(CA_TO_TRANID, 4, fromTran);
            }
            String fp = caGet(CA_FROM_PROGRAM, 8);
            if (lowOrSpaces(fp)) {
                caPut(CA_TO_PROGRAM, 8, LIT_MENUPGM);
            } else {
                caPut(CA_TO_PROGRAM, 8, fp);
            }
            caPut(CA_FROM_TRANID, 4, LIT_THISTRANID);
            caPut(CA_FROM_PROGRAM, 8, LIT_THISPGM);
            if (caGet(CA_LAST_MAPSET, 7).equals(LIT_CCLISTMAPSET)) {
                caPut(CA_ACCT_ID, 11, "00000000000");
                caPut(CA_CARD_NUM, 16, "0000000000000000");
            }
            caPut(CA_USER_TYPE, 1, "U");
            setPgmEnter();
            caPut(CA_LAST_MAPSET, 7, LIT_THISMAPSET);
            caPut(CA_LAST_MAP, 7, LIT_THISMAP);

            cics.syncpoint(false);
            String toProg = caGet(CA_TO_PROGRAM, 8).stripTrailing();
            cics.xctl(toProg, ca.copyOut());
            return;
        } else if ((pgmEnter() && fromPgm.equals(LIT_CCLISTPGM))
                || (ccAid.equals("PFK12") && fromPgm.equals(LIT_CCLISTPGM))) {
            setPgmReenter();
            inputFlag = '0';
            acctFlag = '1';
            cardFlag = '1';
            ccAcctId.putAlpha(0, 11, caGet(CA_ACCT_ID, 11));
            ccCardNum.putAlpha(0, 16, caGet(CA_CARD_NUM, 16));
            p9000ReadData();
            setAction('S');
            p3000SendMap();
            commonReturn();
            return;
        } else if ((detailsNotFetched() && pgmEnter())
                || (fromPgm.equals(LIT_MENUPGM) && !pgmReenter())) {
            initProgCommarea();
            p3000SendMap();
            setPgmReenter();
            setAction('\0');
            commonReturn();
            return;
        } else if (changesDone() || changesFailed()) {
            initProgCommarea();
            initMisc();
            caPut(CA_ACCT_ID, 11, "00000000000");
            caPut(CA_CARD_NUM, 16, "0000000000000000");
            setPgmEnter();
            p3000SendMap();
            setPgmReenter();
            setAction('\0');
            commonReturn();
            return;
        } else {
            p1000ProcessInputs();
            p2000DecideAction();
            if (ended) {
                return;
            }
            p3000SendMap();
            commonReturn();
            return;
        }
    }

    // COBOL: COMMON-RETURN
    private void commonReturn() {
        ccErrorMsg = returnMsg;
        byte[] wsCommarea = new byte[2000];
        Arrays.fill(wsCommarea, (byte) ' ');
        System.arraycopy(ca.bytes(), 0, wsCommarea, 0, CA_LEN);
        System.arraycopy(pa.bytes(), 0, wsCommarea, CA_LEN, PA_LEN);
        cics.returnTo(LIT_THISTRANID, wsCommarea);
    }

    // COBOL: YYYY-STORE-PFKEY
    private void yyyyStorePfkey() {
        String a = cics.eibaid();
        if (a == null) {
            a = "";
        }
        a = a.trim();
        if (a.equals("ENTER")) {
            ccAid = "ENTER";
        } else if (a.equals("CLEAR")) {
            ccAid = "CLEAR";
        } else if (a.equals("PA1")) {
            ccAid = "PA1  ";
        } else if (a.equals("PA2")) {
            ccAid = "PA2  ";
        } else if (a.startsWith("PF")) {
            try {
                int n = Integer.parseInt(a.substring(2).trim());
                if (n >= 1 && n <= 24) {
                    int k = n > 12 ? n - 12 : n;
                    ccAid = String.format("PFK%02d", k);
                }
            } catch (NumberFormatException e) {
                // leave unchanged
            }
        }
    }

    // COBOL: 1000-PROCESS-INPUTS
    private void p1000ProcessInputs() {
        p1100ReceiveMap();
        p1200EditMapInputs();
        ccErrorMsg = returnMsg;
        ccNextProg = LIT_THISPGM;
        ccNextMapset = LIT_THISMAPSET;
        ccNextMap = LIT_THISMAP;
    }

    private String mapField(Map<String, String> m, String key, int len) {
        String v = m == null ? null : m.get(key);
        if (v == null) {
            v = "";
        }
        return pad(v, len);
    }

    // COBOL: 1100-RECEIVE-MAP
    private void p1100ReceiveMap() {
        Map<String, String> m = cics.receiveMap(LIT_THISMAP, LIT_THISMAPSET);
        fillBytes(pa, NEW_BASE, 89, (byte) ' ');

        String acct = mapField(m, "ACCTSID", 11);
        if (acct.equals(pad("*", 11)) || allOf(acct, ' ')) {
            fillBytes(ccAcctId, 0, 11, (byte) 0);
            fillBytes(pa, NEW_ACCTID, 11, (byte) 0);
        } else {
            ccAcctId.putAlpha(0, 11, acct);
            paPut(NEW_ACCTID, 11, acct);
        }

        String card = mapField(m, "CARDSID", 16);
        if (card.equals(pad("*", 16)) || allOf(card, ' ')) {
            fillBytes(ccCardNum, 0, 16, (byte) 0);
            fillBytes(pa, NEW_CARDID, 16, (byte) 0);
        } else {
            ccCardNum.putAlpha(0, 16, card);
            paPut(NEW_CARDID, 16, card);
        }

        String name = mapField(m, "CRDNAME", 50);
        if (name.equals(pad("*", 50)) || allOf(name, ' ')) {
            fillBytes(pa, NEW_CRDNAME, 50, (byte) 0);
        } else {
            paPut(NEW_CRDNAME, 50, name);
        }

        String st = mapField(m, "CRDSTCD", 1);
        if (st.equals("*") || st.equals(" ")) {
            fillBytes(pa, NEW_CRDSTCD, 1, (byte) 0);
        } else {
            paPut(NEW_CRDSTCD, 1, st);
        }

        paPut(NEW_EXPDAY, 2, mapField(m, "EXPDAY", 2));

        String mon = mapField(m, "EXPMON", 2);
        if (mon.equals(pad("*", 2)) || allOf(mon, ' ')) {
            fillBytes(pa, NEW_EXPMON, 2, (byte) 0);
        } else {
            paPut(NEW_EXPMON, 2, mon);
        }

        String yr = mapField(m, "EXPYEAR", 4);
        if (yr.equals(pad("*", 4)) || allOf(yr, ' ')) {
            fillBytes(pa, NEW_EXPYEAR, 4, (byte) 0);
        } else {
            paPut(NEW_EXPYEAR, 4, yr);
        }
    }

    // COBOL: 1200-EDIT-MAP-INPUTS
    private void p1200EditMapInputs() {
        inputFlag = '0';

        if (detailsNotFetched()) {
            p1210EditAccount();
            p1220EditCard();
            fillBytes(pa, NEW_CARDDATA, 59, (byte) 0);
            if (acctFlag == ' ' && cardFlag == ' ') {
                setRet(MSG_NO_CRITERIA);
            }
            return;
        }

        setInfo(MSG_FOUND);
        acctFlag = '1';
        cardFlag = '1';
        caPut(CA_ACCT_ID, 11, paGet(OLD_ACCTID, 11));
        caPut(CA_CARD_NUM, 16, paGet(OLD_CARDID, 16));
        cardRec.putAlpha(30, 50, paGet(OLD_CRDNAME, 50));
        cardRec.putAlpha(90, 1, paGet(OLD_CRDSTCD, 1));

        if (upper(paGet(NEW_CARDDATA, 59)).equals(upper(paGet(OLD_CARDDATA, 59)))) {
            setRet(MSG_NO_CHANGES);
        }

        if (retIs(MSG_NO_CHANGES) || changesOkNotConfirmed() || changesDone()) {
            nameFlag = '1';
            statusFlag = '1';
            monFlag = '1';
            yearFlag = '1';
            return;
        }

        setAction('E');

        p1230EditName();
        p1240EditCardstatus();
        p1250EditExpiryMon();
        p1260EditExpiryYear();

        if (!inputError()) {
            setAction('N');
        }
    }

    // COBOL: 1210-EDIT-ACCOUNT
    private void p1210EditAccount() {
        acctFlag = '0';
        String acct = ccAcctId.getAlpha(0, 11);
        if (allOf(acct, '\0') || allOf(acct, ' ') || numZero(acct)) {
            inputFlag = '1';
            acctFlag = ' ';
            if (retOff()) {
                setRet(MSG_PROMPT_ACCT);
            }
            caPut(CA_ACCT_ID, 11, "00000000000");
            fillBytes(pa, NEW_ACCTID, 11, (byte) 0);
            return;
        }
        if (!allDigits(acct)) {
            inputFlag = '1';
            acctFlag = '0';
            if (retOff()) {
                setRet("ACCOUNT FILTER,IF SUPPLIED MUST BE A 11 DIGIT NUMBER");
            }
            caPut(CA_ACCT_ID, 11, "00000000000");
            fillBytes(pa, NEW_ACCTID, 11, (byte) 0);
            return;
        }
        caPut(CA_ACCT_ID, 11, acct);
        paPut(NEW_ACCTID, 11, acct);
        acctFlag = '1';
    }

    // COBOL: 1220-EDIT-CARD
    private void p1220EditCard() {
        cardFlag = '0';
        String card = ccCardNum.getAlpha(0, 16);
        if (allOf(card, '\0') || allOf(card, ' ') || numZero(card)) {
            inputFlag = '1';
            cardFlag = ' ';
            if (retOff()) {
                setRet(MSG_PROMPT_CARD);
            }
            caPut(CA_CARD_NUM, 16, "0000000000000000");
            paPut(NEW_CARDID, 16, "0000000000000000");
            return;
        }
        if (!allDigits(card)) {
            inputFlag = '1';
            cardFlag = '0';
            if (retOff()) {
                setRet("CARD ID FILTER,IF SUPPLIED MUST BE A 16 DIGIT NUMBER");
            }
            caPut(CA_CARD_NUM, 16, "0000000000000000");
            fillBytes(pa, NEW_CARDID, 16, (byte) 0);
            return;
        }
        caPut(CA_CARD_NUM, 16, card);
        paPut(NEW_CARDID, 16, card);
        cardFlag = '1';
    }

    // COBOL: 1230-EDIT-NAME
    private void p1230EditName() {
        nameFlag = '0';
        String name = paGet(NEW_CRDNAME, 50);
        if (allOf(name, '\0') || allOf(name, ' ') || allOf(name, '0')) {
            inputFlag = '1';
            nameFlag = ' ';
            if (retOff()) {
                setRet(MSG_PROMPT_NAME);
            }
            return;
        }
        StringBuilder chk = new StringBuilder(name);
        for (int i = 0; i < chk.length(); i++) {
            char ch = chk.charAt(i);
            if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z')) {
                chk.setCharAt(i, ' ');
            }
        }
        if (chk.toString().strip().isEmpty() || allOf(chk.toString(), ' ')) {
            // valid: only alphabets and spaces
        } else {
            inputFlag = '1';
            nameFlag = '0';
            if (retOff()) {
                setRet(MSG_NAME_ALPHA);
            }
            return;
        }
        nameFlag = '1';
    }

    // COBOL: 1240-EDIT-CARDSTATUS
    private void p1240EditCardstatus() {
        statusFlag = '0';
        String st = paGet(NEW_CRDSTCD, 1);
        if (allOf(st, '\0') || allOf(st, ' ') || allOf(st, '0')) {
            inputFlag = '1';
            statusFlag = ' ';
            if (retOff()) {
                setRet(MSG_STATUS_YN);
            }
            return;
        }
        if (st.equals("Y") || st.equals("N")) {
            statusFlag = '1';
        } else {
            inputFlag = '1';
            statusFlag = '0';
            if (retOff()) {
                setRet(MSG_STATUS_YN);
            }
        }
    }

    // COBOL: 1250-EDIT-EXPIRY-MON
    private void p1250EditExpiryMon() {
        monFlag = '0';
        String mon = paGet(NEW_EXPMON, 2);
        if (allOf(mon, '\0') || allOf(mon, ' ') || allOf(mon, '0')) {
            inputFlag = '1';
            monFlag = ' ';
            if (retOff()) {
                setRet(MSG_MONTH);
            }
            return;
        }
        boolean valid = false;
        if (allDigits(mon)) {
            int v = Integer.parseInt(mon);
            valid = v >= 1 && v <= 12;
        }
        if (valid) {
            monFlag = '1';
        } else {
            inputFlag = '1';
            monFlag = '0';
            if (retOff()) {
                setRet(MSG_MONTH);
            }
        }
    }

    // COBOL: 1260-EDIT-EXPIRY-YEAR
    private void p1260EditExpiryYear() {
        String yr = paGet(NEW_EXPYEAR, 4);
        if (allOf(yr, '\0') || allOf(yr, ' ') || allOf(yr, '0')) {
            inputFlag = '1';
            yearFlag = ' ';
            if (retOff()) {
                setRet(MSG_YEAR);
            }
            return;
        }
        yearFlag = '0';
        boolean valid = false;
        if (allDigits(yr)) {
            int v = Integer.parseInt(yr);
            valid = v >= 1950 && v <= 2099;
        }
        if (valid) {
            yearFlag = '1';
        } else {
            inputFlag = '1';
            yearFlag = '0';
            if (retOff()) {
                setRet(MSG_YEAR);
            }
        }
    }

    // COBOL: 2000-DECIDE-ACTION
    private void p2000DecideAction() {
        if (detailsNotFetched() || ccAid.equals("PFK12")) {
            if (acctFlag == '1' && cardFlag == '1') {
                p9000ReadData();
                if (infoIs(MSG_FOUND)) {
                    setAction('S');
                }
            }
        } else if (showDetails()) {
            if (inputError() || retIs(MSG_NO_CHANGES)) {
                // CONTINUE
            } else {
                setAction('N');
            }
        } else if (changesNotOk()) {
            // CONTINUE
        } else if (changesOkNotConfirmed() && ccAid.equals("PFK05")) {
            p9200WriteProcessing();
            if (retIs(MSG_NO_LOCK)) {
                setAction('L');
            } else if (retIs(MSG_UPD_FAILED)) {
                setAction('F');
            } else if (retIs(MSG_CHANGED)) {
                setAction('S');
            } else {
                setAction('C');
            }
        } else if (changesOkNotConfirmed()) {
            // CONTINUE
        } else if (changesDone()) {
            setAction('S');
            String ft = caGet(CA_FROM_TRANID, 4);
            if (lowOrSpaces(ft)) {
                caPut(CA_ACCT_ID, 11, "00000000000");
                caPut(CA_CARD_NUM, 16, "0000000000000000");
                fillBytes(ca, CA_ACCT_STATUS, 1, (byte) 0);
            }
        } else {
            abendCulprit = pad(LIT_THISPGM, 8);
            abendCode = "0001";
            abendReason = pad("", 50);
            abendMsg = pad("UNEXPECTED DATA SCENARIO", 72);
            abendRoutine();
        }
    }

    // COBOL: 3000-SEND-MAP
    private void p3000SendMap() {
        p3100ScreenInit();
        p3200SetupScreenVars();
        p3250SetupInfomsg();
        p3300SetupScreenAttrs();
        p3400SendScreen();
    }

    // COBOL: 3100-SCREEN-INIT
    private void p3100ScreenInit() {
        fields.clear();
        LocalDateTime now = LocalDateTime.now();
        put("TITLE01", TITLE01);
        put("TITLE02", TITLE02);
        put("TRNNAME", pad(LIT_THISTRANID, 4));
        put("PGMNAME", pad(LIT_THISPGM, 8));
        put("CURDATE", String.format("%02d/%02d/%02d", now.getMonthValue(), now.getDayOfMonth(),
                now.getYear() % 100));
        put("CURTIME", String.format("%02d:%02d:%02d", now.getHour(), now.getMinute(), now.getSecond()));
    }

    // COBOL: 3200-SETUP-SCREEN-VARS
    private void p3200SetupScreenVars() {
        if (pgmEnter()) {
            return;
        }
        if (numZero(ccAcctId.getAlpha(0, 11))) {
            putLow("ACCTSID");
        } else {
            put("ACCTSID", ccAcctId.getAlpha(0, 11));
        }
        if (numZero(ccCardNum.getAlpha(0, 16))) {
            putLow("CARDSID");
        } else {
            put("CARDSID", ccCardNum.getAlpha(0, 16));
        }

        if (detailsNotFetched()) {
            putLow("CRDNAME");
            putLow("CRDSTCD");
            putLow("EXPDAY");
            putLow("EXPMON");
            putLow("EXPYEAR");
        } else if (showDetails()) {
            put("CRDNAME", paGet(OLD_CRDNAME, 50));
            put("CRDSTCD", paGet(OLD_CRDSTCD, 1));
            put("EXPDAY", paGet(OLD_EXPDAY, 2));
            put("EXPMON", paGet(OLD_EXPMON, 2));
            put("EXPYEAR", paGet(OLD_EXPYEAR, 4));
        } else if (changesMade()) {
            put("CRDNAME", paGet(NEW_CRDNAME, 50));
            put("CRDSTCD", paGet(NEW_CRDSTCD, 1));
            put("EXPMON", paGet(NEW_EXPMON, 2));
            put("EXPYEAR", paGet(NEW_EXPYEAR, 4));
            put("EXPDAY", paGet(OLD_EXPDAY, 2));
        } else {
            put("CRDNAME", paGet(OLD_CRDNAME, 50));
            put("CRDSTCD", paGet(OLD_CRDSTCD, 1));
            put("EXPDAY", paGet(OLD_EXPDAY, 2));
            put("EXPMON", paGet(OLD_EXPMON, 2));
            put("EXPYEAR", paGet(OLD_EXPYEAR, 4));
        }
    }

    // COBOL: 3250-SETUP-INFOMSG
    private void p3250SetupInfomsg() {
        if (pgmEnter()) {
            setInfo(MSG_PROMPT_KEYS);
        } else if (detailsNotFetched()) {
            setInfo(MSG_PROMPT_KEYS);
        } else if (showDetails()) {
            setInfo(MSG_FOUND);
        } else if (changesNotOk()) {
            setInfo(MSG_PROMPT_CHANGES);
        } else if (changesOkNotConfirmed()) {
            setInfo(MSG_PROMPT_CONFIRM);
        } else if (changesDone()) {
            setInfo(MSG_UPDATE_OK);
        } else if (action() == 'L') {
            setInfo(MSG_FAILURE);
        } else if (action() == 'F') {
            setInfo(MSG_FAILURE);
        } else if (noInfo()) {
            setInfo(MSG_PROMPT_KEYS);
        }
        put("INFOMSG", infoMsg);
        put("ERRMSG", pad(returnMsg, 80));
    }

    // COBOL: 3300-SETUP-SCREEN-ATTRS
    private void p3300SetupScreenAttrs() {
        if (detailsNotFetched()) {
            put("ACCTSIDA", DFHBMFSE);
            put("CARDSIDA", DFHBMFSE);
            put("CRDNAMEA", DFHBMPRF);
            put("CRDSTCDA", DFHBMPRF);
            put("EXPMONA", DFHBMPRF);
            put("EXPYEARA", DFHBMPRF);
        } else if (showDetails() || changesNotOk()) {
            put("ACCTSIDA", DFHBMPRF);
            put("CARDSIDA", DFHBMPRF);
            put("CRDNAMEA", DFHBMFSE);
            put("CRDSTCDA", DFHBMFSE);
            put("EXPMONA", DFHBMFSE);
            put("EXPYEARA", DFHBMFSE);
        } else if (changesOkNotConfirmed() || changesDone()) {
            put("ACCTSIDA", DFHBMPRF);
            put("CARDSIDA", DFHBMPRF);
            put("CRDNAMEA", DFHBMPRF);
            put("CRDSTCDA", DFHBMPRF);
            put("EXPMONA", DFHBMPRF);
            put("EXPYEARA", DFHBMPRF);
        } else {
            put("ACCTSIDA", DFHBMFSE);
            put("CARDSIDA", DFHBMFSE);
            put("CRDNAMEA", DFHBMPRF);
            put("CRDSTCDA", DFHBMPRF);
            put("EXPMONA", DFHBMPRF);
            put("EXPYEARA", DFHBMPRF);
        }

        // cursor
        boolean noChg = retIs(MSG_NO_CHANGES);
        if (infoIs(MSG_FOUND) || noChg) {
            put("CRDNAMEL", "-1");
        } else if (acctFlag == '0' || acctFlag == ' ') {
            put("ACCTSIDL", "-1");
        } else if (cardFlag == '0' || cardFlag == ' ') {
            put("CARDSIDL", "-1");
        } else if (nameFlag == '0' || nameFlag == ' ') {
            put("CRDNAMEL", "-1");
        } else if (statusFlag == '0' || statusFlag == ' ') {
            put("CRDSTCDL", "-1");
        } else if (monFlag == '0' || monFlag == ' ') {
            put("EXPMONL", "-1");
        } else if (yearFlag == '0' || yearFlag == ' ') {
            put("EXPYEARL", "-1");
        } else {
            put("ACCTSIDL", "-1");
        }

        // colour
        if (caGet(CA_LAST_MAPSET, 7).equals(LIT_CCLISTMAPSET)) {
            put("ACCTSIDC", DFHDFCOL);
            put("CARDSIDC", DFHDFCOL);
        }
        if (acctFlag == '0') {
            put("ACCTSIDC", DFHRED);
        }
        if (acctFlag == ' ' && pgmReenter()) {
            put("ACCTSID", pad("*", 11));
            put("ACCTSIDC", DFHRED);
        }
        if (cardFlag == '0') {
            put("CARDSIDC", DFHRED);
        }
        if (cardFlag == ' ' && pgmReenter()) {
            put("CARDSID", pad("*", 16));
            put("CARDSIDC", DFHRED);
        }
        if (nameFlag == '0' && changesNotOk()) {
            put("CRDNAMEC", DFHRED);
        }
        if (nameFlag == ' ' && changesNotOk()) {
            put("CRDNAME", pad("*", 50));
            put("CRDNAMEC", DFHRED);
        }
        if (statusFlag == '0' && changesNotOk()) {
            put("CRDSTCDC", DFHRED);
        }
        if (statusFlag == ' ' && changesNotOk()) {
            put("CRDSTCD", "*");
            put("CRDSTCDC", DFHRED);
        }
        put("EXPDAYC", DFHBMDAR);
        if (monFlag == '0' && changesNotOk()) {
            put("EXPMONC", DFHRED);
        }
        if (monFlag == ' ' && changesNotOk()) {
            put("EXPMON", pad("*", 2));
            put("EXPMONC", DFHRED);
        }
        if (yearFlag == '0' && changesNotOk()) {
            put("EXPYEARC", DFHRED);
        }
        if (yearFlag == ' ' && changesNotOk()) {
            put("EXPYEAR", pad("*", 4));
            put("EXPYEARC", DFHRED);
        }
        if (noInfo()) {
            put("INFOMSGA", DFHBMDAR);
        } else {
            put("INFOMSGA", DFHBMBRY);
        }
        if (infoIs(MSG_PROMPT_CONFIRM)) {
            put("FKEYSCA", DFHBMBRY);
        }
    }

    // COBOL: 3400-SEND-SCREEN
    private void p3400SendScreen() {
        ccNextMapset = LIT_THISMAPSET;
        ccNextMap = LIT_THISMAP;
        cics.sendMap(ccNextMap, ccNextMapset, new LinkedHashMap<>(fields), true);
    }

    // COBOL: 9000-READ-DATA
    private void p9000ReadData() {
        fillBytes(pa, OLD_ACCTID, 89, (byte) ' ');
        paPut(OLD_ACCTID, 11, ccAcctId.getAlpha(0, 11));
        paPut(OLD_CARDID, 16, ccCardNum.getAlpha(0, 16));

        p9100GetcardByAcctCard();

        if (infoIs(MSG_FOUND)) {
            paPut(OLD_CVV, 3, cardRec.getAlpha(27, 3));
            cardRec.putAlpha(30, 50, upper(cardRec.getAlpha(30, 50)));
            paPut(OLD_CRDNAME, 50, cardRec.getAlpha(30, 50));
            String exp = cardRec.getAlpha(80, 10);
            paPut(OLD_EXPYEAR, 4, exp.substring(0, 4));
            paPut(OLD_EXPMON, 2, exp.substring(5, 7));
            paPut(OLD_EXPDAY, 2, exp.substring(8, 10));
            paPut(OLD_CRDSTCD, 1, cardRec.getAlpha(90, 1));
        }
    }

    // COBOL: 9100-GETCARD-BYACCTCARD
    private void p9100GetcardByAcctCard() {
        byte[] key = ccCardNum.copyOut();
        byte[] into = new byte[150];
        int resp = cics.read(LIT_CARDFILENAME, key, into, false);
        int reas = 0;

        if (resp == CicsContext.NORMAL) {
            cardRec.copyFrom(into);
            setInfo(MSG_FOUND);
        } else if (resp == CicsContext.NOTFND) {
            inputFlag = '1';
            acctFlag = '0';
            cardFlag = '0';
            if (retOff()) {
                setRet(MSG_NO_COMBO);
            }
        } else {
            inputFlag = '1';
            if (retOff()) {
                acctFlag = '0';
            }
            String m = "File Error: "
                    + pad("READ", 8)
                    + " on "
                    + pad(LIT_CARDFILENAME, 9)
                    + " returned RESP "
                    + pad(String.format("%09d", Math.abs(resp)), 10)
                    + ",RESP2 "
                    + pad(String.format("%09d", Math.abs(reas)), 10)
                    + "     ";
            returnMsg = pad(m, 75);
        }
    }

    // COBOL: 9200-WRITE-PROCESSING
    private void p9200WriteProcessing() {
        byte[] key = ccCardNum.copyOut();
        byte[] into = new byte[150];
        int resp = cics.read(LIT_CARDFILENAME, key, into, true);

        if (resp == CicsContext.NORMAL) {
            cardRec.copyFrom(into);
        } else {
            inputFlag = '1';
            if (retOff()) {
                setRet(MSG_NO_LOCK);
            }
            return;
        }

        p9300CheckChangeInRec();
        if (retIs(MSG_CHANGED)) {
            return;
        }

        // INITIALIZE CARD-UPDATE-RECORD
        fillBytes(pa, UPD_BASE, 150, (byte) ' ');
        paPut(UPD_ACCT_ID, 11, "00000000000");
        paPut(UPD_CVV, 3, "000");
        paPut(UPD_BASE, 16, paGet(NEW_CARDID, 16));
        paPut(UPD_ACCT_ID, 11, ccAcctId.getAlpha(0, 11));
        // CCUP-NEW-CVV-CD (spaces) -> CARD-CVV-CD-X -> CARD-CVV-CD-N -> CARD-UPDATE-CVV-CD
        paPut(UPD_CVV, 3, paGet(NEW_CVV, 3));
        paPut(UPD_CVV + 3, 50, paGet(NEW_CRDNAME, 50));
        String exp = paGet(NEW_EXPYEAR, 4) + "-" + paGet(NEW_EXPMON, 2) + "-" + paGet(NEW_EXPDAY, 2);
        paPut(UPD_CVV + 53, 10, exp);
        paPut(UPD_CVV + 63, 1, paGet(NEW_CRDSTCD, 1));

        byte[] upd = pa.get(UPD_BASE, 150);
        resp = cics.rewrite(LIT_CARDFILENAME, upd);

        if (resp != CicsContext.NORMAL) {
            setRet(MSG_UPD_FAILED);
        }
    }

    // COBOL: 9300-CHECK-CHANGE-IN-REC
    private void p9300CheckChangeInRec() {
        cardRec.putAlpha(30, 50, upper(cardRec.getAlpha(30, 50)));
        String exp = cardRec.getAlpha(80, 10);
        if (cardRec.getAlpha(27, 3).equals(paGet(OLD_CVV, 3))
                && cardRec.getAlpha(30, 50).equals(paGet(OLD_CRDNAME, 50))
                && exp.substring(0, 4).equals(paGet(OLD_EXPYEAR, 4))
                && exp.substring(5, 7).equals(paGet(OLD_EXPMON, 2))
                && exp.substring(8, 10).equals(paGet(OLD_EXPDAY, 2))
                && cardRec.getAlpha(90, 1).equals(paGet(OLD_CRDSTCD, 1))) {
            // CONTINUE
        } else {
            setRet(MSG_CHANGED);
            paPut(OLD_CVV, 3, cardRec.getAlpha(27, 3));
            paPut(OLD_CRDNAME, 50, cardRec.getAlpha(30, 50));
            paPut(OLD_EXPYEAR, 4, exp.substring(0, 4));
            paPut(OLD_EXPMON, 2, exp.substring(5, 7));
            paPut(OLD_EXPDAY, 2, exp.substring(8, 10));
            paPut(OLD_CRDSTCD, 1, cardRec.getAlpha(90, 1));
        }
    }

    // COBOL: ABEND-ROUTINE
    private void abendRoutine() {
        if (allOf(abendMsg, '\0')) {
            abendMsg = pad("UNEXPECTED ABEND OCCURRED.", 72);
        }
        abendCulprit = pad(LIT_THISPGM, 8);
        String abendData = pad(abendCode, 4) + pad(abendCulprit, 8) + pad(abendReason, 50) + pad(abendMsg, 72);
        cics.sendText(abendData);
        cics.abend("9999");
        ended = true;
    }
}
