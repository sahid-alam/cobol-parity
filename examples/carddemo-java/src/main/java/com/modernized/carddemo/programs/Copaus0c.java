package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Copaus0c implements CobolProgram {

    // ---- constants (WORKING-STORAGE VALUE clauses) ----
    private static final String WS_PGM_AUTH_SMRY = "COPAUS0C";
    private static final String WS_PGM_AUTH_DTL = "COPAUS1C";
    private static final String WS_PGM_MENU = "COMEN01C";
    private static final String WS_CICS_TRANID = "CPVS";
    private static final String WS_ACCTFILENAME = "ACCTDAT";
    private static final String WS_CUSTFILENAME = "CUSTDAT";
    private static final String WS_CARDXREFNAME_ACCT_PATH = "CXACAIX";
    private static final String CCDA_TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String CCDA_TITLE02 = "              CardDemo                  ";
    private static final String CCDA_MSG_INVALID_KEY = "Invalid key pressed. Please see below...         ";

    private static final char DFHBMPRO = '-';
    private static final char DFHBMUNP = ' ';

    // ---- CARDDEMO-COMMAREA offsets ----
    private static final int CA_LEN = 380;
    private static final int O_FROM_TRANID = 0;
    private static final int O_FROM_PROGRAM = 4;
    private static final int O_TO_TRANID = 12;
    private static final int O_TO_PROGRAM = 16;
    private static final int O_USER_ID = 24;
    private static final int O_USER_TYPE = 32;
    private static final int O_PGM_CONTEXT = 33;
    private static final int O_CUST_ID = 34;
    private static final int O_CUST_FNAME = 43;
    private static final int O_CUST_MNAME = 68;
    private static final int O_CUST_LNAME = 93;
    private static final int O_ACCT_ID = 118;
    private static final int O_ACCT_STATUS = 129;
    private static final int O_CARD_NUM = 130;
    private static final int O_LAST_MAP = 146;
    private static final int O_LAST_MAPSET = 153;
    private static final int O_SEL_FLG = 160;
    private static final int O_SELECTED = 161;
    private static final int O_PREV_PG = 169;
    private static final int O_PAUKEY_LAST = 329;
    private static final int O_PAGE_NUM = 337;
    private static final int O_NEXT_PAGE_FLG = 339;
    private static final int O_AUTH_KEYS = 340;

    // ---- screen field table (name -> length) ----
    private static final String[] SCR_NAMES;
    private static final int[] SCR_LENS;

    static {
        java.util.List<String> n = new java.util.ArrayList<>();
        java.util.List<Integer> l = new java.util.ArrayList<>();
        String[] hn = {"TRNNAME", "TITLE01", "CURDATE", "PGMNAME", "TITLE02", "CURTIME", "ACCTID", "CNAME",
            "CUSTID", "ADDR001", "ACCSTAT", "ADDR002", "PHONE1", "APPRCNT", "DECLCNT", "CREDLIM", "CASHLIM",
            "APPRAMT", "CREDBAL", "CASHBAL", "DECLAMT"};
        int[] hl = {4, 40, 8, 8, 40, 8, 11, 25, 9, 25, 1, 25, 13, 3, 3, 12, 9, 10, 12, 9, 10};
        for (int i = 0; i < hn.length; i++) {
            n.add(hn[i]);
            l.add(hl[i]);
        }
        for (int r = 1; r <= 5; r++) {
            String s = "0" + r;
            n.add("SEL000" + r);
            l.add(1);
            n.add("TRNID" + s);
            l.add(16);
            n.add("PDATE" + s);
            l.add(8);
            n.add("PTIME" + s);
            l.add(8);
            n.add("PTYPE" + s);
            l.add(4);
            n.add("PAPRV" + s);
            l.add(1);
            n.add("PSTAT" + s);
            l.add(1);
            n.add("PAMT00" + r);
            l.add(12);
        }
        n.add("ERRMSG");
        l.add(78);
        SCR_NAMES = n.toArray(new String[0]);
        SCR_LENS = new int[l.size()];
        for (int i = 0; i < SCR_LENS.length; i++) SCR_LENS[i] = l.get(i);
    }

    private static final class EndTask extends RuntimeException {
        private static final long serialVersionUID = 1L;

        EndTask() {
            super(null, null, false, false);
        }
    }

    // ---- state ----
    private CicsContext cics;
    private final Map<String, byte[]> scr = new LinkedHashMap<>();
    private final char[] selAttr = new char[6];

    private byte[] wsMessage;
    private byte[] wsAcctId;
    private byte[] wsAuthKeySave;
    private char wsAuthAprvStat;
    private CobRecord ca;
    private CobRecord rid;
    private CobRecord xref;
    private CobRecord acct;
    private CobRecord cust;
    private CobRecord pas;   // PENDING-AUTH-SUMMARY
    private CobRecord pad;   // PENDING-AUTH-DETAILS
    private boolean errFlag;
    private boolean authsEof;
    private boolean sendErase;
    private char smryFlag;
    private String imsReturnCode;
    private boolean psbSchd;
    private String wsAuthDate;
    private String wsAuthTime;
    private String curMM;
    private String curDD;
    private String curYY;
    private int wsIdx;

    public Copaus0c() {
    }

    private void resetState() {
        scr.clear();
        for (int i = 0; i < SCR_NAMES.length; i++) {
            byte[] b = new byte[SCR_LENS[i]];
            java.util.Arrays.fill(b, (byte) ' ');
            scr.put(SCR_NAMES[i], b);
        }
        java.util.Arrays.fill(selAttr, ' ');
        wsMessage = spaces(80);
        wsAcctId = spaces(11);
        wsAuthKeySave = spaces(8);
        wsAuthAprvStat = ' ';
        ca = new CobRecord(CA_LEN);
        ca.fill((byte) ' ');
        rid = new CobRecord(36);
        rid.fill((byte) ' ');
        xref = new CobRecord(50);
        xref.fill((byte) ' ');
        acct = new CobRecord(300);
        acct.fill((byte) ' ');
        cust = new CobRecord(500);
        cust.fill((byte) ' ');
        pas = new CobRecord(100);
        pas.fill((byte) ' ');
        pad = new CobRecord(200);
        pad.fill((byte) ' ');
        errFlag = false;
        authsEof = false;
        sendErase = true;
        smryFlag = ' ';
        imsReturnCode = "  ";
        psbSchd = false;
        wsAuthDate = "00/00/00";
        wsAuthTime = "00:00:00";
        curMM = "00";
        curDD = "00";
        curYY = "00";
        wsIdx = 0;
    }

    private static byte[] spaces(int n) {
        byte[] b = new byte[n];
        java.util.Arrays.fill(b, (byte) ' ');
        return b;
    }

    // COBOL: MAIN-PARA
    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        resetState();
        try {
            mainPara();
        } catch (EndTask e) {
            // XCTL issued: task ends
        }
    }

    private void mainPara() {
        errFlag = false;                         // SET ERR-FLG-OFF
        authsEof = false;                        // SET AUTHS-NOT-EOF
        setNextPage(false);                      // SET NEXT-PAGE-NO
        sendErase = true;                        // SET SEND-ERASE-YES

        Alpha.move(wsMessage, 0, 80, "");
        setFld("ERRMSG", "");

        int eibcalen = cics.eibcalen();
        if (eibcalen == 0) {
            initializeCommarea();
            ca.putAlpha(O_TO_PROGRAM, 8, WS_PGM_AUTH_SMRY);
            setReenter(true);
            lowValuesScreen();
            sendPaulstScreen();
        } else {
            byte[] in = cics.commarea();
            int n = Math.min(eibcalen, in == null ? 0 : in.length);
            byte[] src = new byte[n];
            if (n > 0) System.arraycopy(in, 0, src, 0, n);
            Alpha.move(ca.bytes(), 0, CA_LEN, src);

            if (!isReenter()) {
                setReenter(true);
                lowValuesScreen();
                if (isNumeric(ca.get(O_ACCT_ID, 11))) {
                    String a = ca.getAlpha(O_ACCT_ID, 11);
                    Alpha.move(wsAcctId, 0, 11, a);
                    setFld("ACCTID", a);
                } else {
                    setFld("ACCTID", " ");
                    java.util.Arrays.fill(wsAcctId, (byte) 0);
                }
                gatherDetails();
                sendErase = true;
                sendPaulstScreen();
            } else {
                receivePaulstScreen();
                String aid = cics.eibaid();
                if (aid == null) aid = "";
                switch (aid) {
                    case "ENTER":
                        processEnterKey();
                        if (allByte(wsAcctId, (byte) 0)) {
                            setFld("ACCTID", " ");
                        } else {
                            setFld("ACCTID", Alpha.get(wsAcctId, 0, 11));
                        }
                        sendPaulstScreen();
                        break;
                    case "PF3":
                        ca.putAlpha(O_TO_PROGRAM, 8, WS_PGM_MENU);
                        returnToPrevScreen();
                        sendPaulstScreen();
                        break;
                    case "PF7":
                        processPf7Key();
                        sendPaulstScreen();
                        break;
                    case "PF8":
                        processPf8Key();
                        sendPaulstScreen();
                        break;
                    default:
                        errFlag = true;
                        Alpha.move(wsMessage, 0, 80, CCDA_MSG_INVALID_KEY);
                        sendPaulstScreen();
                        break;
                }
            }
        }

        cics.returnTo(WS_CICS_TRANID, ca.copyOut());
    }

    // COBOL: PROCESS-ENTER-KEY
    private void processEnterKey() {
        byte[] acctIdI = fld("ACCTID");
        if (allByte(acctIdI, (byte) ' ') || allByte(acctIdI, (byte) 0)) {
            java.util.Arrays.fill(wsAcctId, (byte) 0);
            errFlag = true;
            Alpha.move(wsMessage, 0, 80, "Please enter Acct Id...");
        } else {
            if (!isNumeric(acctIdI)) {
                java.util.Arrays.fill(wsAcctId, (byte) 0);
                errFlag = true;
                Alpha.move(wsMessage, 0, 80, "Acct Id must be Numeric ...");
            } else {
                String a = Alpha.get(acctIdI, 0, 11);
                Alpha.move(wsAcctId, 0, 11, a);
                ca.putAlpha(O_ACCT_ID, 11, a);
                int sel = 0;
                for (int i = 1; i <= 5; i++) {
                    byte s = fld("SEL000" + i)[0];
                    if (s != ' ' && s != 0) {
                        sel = i;
                        break;
                    }
                }
                if (sel > 0) {
                    ca.putAlpha(O_SEL_FLG, 1, Alpha.get(fld("SEL000" + sel), 0, 1));
                    ca.putAlpha(O_SELECTED, 8, ca.getAlpha(O_AUTH_KEYS + (sel - 1) * 8, 8));
                } else {
                    ca.putAlpha(O_SEL_FLG, 1, " ");
                    ca.putAlpha(O_SELECTED, 8, " ");
                }
                byte flg = ca.get(O_SEL_FLG, 1)[0];
                byte[] selected = ca.get(O_SELECTED, 8);
                if ((flg != ' ' && flg != 0)
                        && !(allByte(selected, (byte) ' ') || allByte(selected, (byte) 0))) {
                    if (flg == 'S' || flg == 's') {
                        ca.putAlpha(O_TO_PROGRAM, 8, WS_PGM_AUTH_DTL);
                        ca.putAlpha(O_FROM_TRANID, 4, WS_CICS_TRANID);
                        ca.putAlpha(O_FROM_PROGRAM, 8, WS_PGM_AUTH_SMRY);
                        ca.putAlpha(O_PGM_CONTEXT, 1, "0");
                        setReenter(false);
                        cics.xctl(ca.getAlpha(O_TO_PROGRAM, 8).trim(), ca.copyOut());
                        throw new EndTask();
                    } else {
                        Alpha.move(wsMessage, 0, 80, "Invalid selection. Valid value is S");
                    }
                }
            }
        }
        gatherDetails();
    }

    // COBOL: GATHER-DETAILS
    private void gatherDetails() {
        setPageNum(0);
        if (!allByte(wsAcctId, (byte) 0)) {
            gatherAccountDetails();
            initializeAuthData();
            if (smryFlag == 'Y') {
                processPageForward();
            }
        }
    }

    // COBOL: PROCESS-PF7-KEY
    private void processPf7Key() {
        if (pageNum() > 1) {
            setPageNum(pageNum() - 1);
            byte[] k = prevPg(pageNum());
            System.arraycopy(k, 0, wsAuthKeySave, 0, 8);
            getAuthSummary();
            sendErase = false;
            setNextPage(true);
            initializeAuthData();
            processPageForward();
        } else {
            Alpha.move(wsMessage, 0, 80, "You are already at the top of the page...");
            sendErase = false;
        }
    }

    // COBOL: PROCESS-PF8-KEY
    private void processPf8Key() {
        byte[] last = ca.get(O_PAUKEY_LAST, 8);
        if (allByte(last, (byte) ' ') || allByte(last, (byte) 0)) {
            java.util.Arrays.fill(wsAuthKeySave, (byte) 0);
        } else {
            System.arraycopy(last, 0, wsAuthKeySave, 0, 8);
            getAuthSummary();
            repositionAuthorizations();
        }
        sendErase = false;
        if (isNextPage()) {
            initializeAuthData();
            processPageForward();
        } else {
            Alpha.move(wsMessage, 0, 80, "You are already at the bottom of the page...");
        }
    }

    // COBOL: PROCESS-PAGE-FORWARD
    private void processPageForward() {
        if (!errFlag) {
            wsIdx = 1;
            // MOVE LOW-VALUES TO CDEMO-CPVS-PAUKEY-LAST
            java.util.Arrays.fill(ca.bytes(), O_PAUKEY_LAST, O_PAUKEY_LAST + 8, (byte) 0);

            boolean pf7 = "PF7".equals(cics.eibaid());
            while (!(wsIdx > 5 || authsEof || errFlag)) {
                if (pf7 && wsIdx == 1) {
                    repositionAuthorizations();
                } else {
                    getAuthorizations();
                }
                if (!authsEof && !errFlag) {
                    populateAuthList();
                    wsIdx = wsIdx + 1;
                    byte[] key = pad.get(0, 8);
                    ca.putAlpha(O_PAUKEY_LAST, 8, key);
                    if (wsIdx == 2) {
                        setPageNum(pageNum() + 1);
                        setPrevPg(pageNum(), key);
                    }
                }
            }

            if (!authsEof && !errFlag) {
                getAuthorizations();
                if (!authsEof && !errFlag) {
                    setNextPage(true);
                } else {
                    setNextPage(false);
                }
            }
        }
    }

    // COBOL: GET-AUTHORIZATIONS
    private void getAuthorizations() {
        String dibstat = dli("GNP PAUTDTL1");
        imsReturnCode = fix2(dibstat);
        if (statusOk()) {
            authsEof = false;
        } else if (imsReturnCode.equals("GE") || imsReturnCode.equals("GB")) {
            authsEof = true;
        } else {
            errFlag = true;
            Str.delimitedBySize(wsMessage, 0, 80,
                    " System error while reading AUTH Details: Code:", imsReturnCode);
            sendPaulstScreen();
        }
    }

    // COBOL: REPOSITION-AUTHORIZATIONS
    private void repositionAuthorizations() {
        pad.putAlpha(0, 8, wsAuthKeySave);
        String dibstat = dli("GNP PAUTDTL1 WHERE PAUT9CTS = PA-AUTHORIZATION-KEY");
        imsReturnCode = fix2(dibstat);
        if (statusOk()) {
            authsEof = false;
        } else if (imsReturnCode.equals("GE") || imsReturnCode.equals("GB")) {
            authsEof = true;
        } else {
            errFlag = true;
            Str.delimitedBySize(wsMessage, 0, 80,
                    " System error while repos. AUTH Details: Code:", imsReturnCode);
            sendPaulstScreen();
        }
    }

    // COBOL: POPULATE-AUTH-LIST
    private void populateAuthList() {
        BigDecimal approved = unpack(pad.bytes(), 81, 7, 2);
        String wsAuthAmt = edit(approved, 8);

        String t = pad.getAlpha(14, 6);
        wsAuthTime = t.substring(0, 2) + ":" + t.substring(2, 4) + ":" + t.substring(4, 6);

        String d = pad.getAlpha(8, 6);
        curYY = d.substring(0, 2);
        curMM = d.substring(2, 4);
        curDD = d.substring(4, 6);
        wsAuthDate = curMM + "/" + curDD + "/" + curYY;

        if (pad.getAlpha(62, 2).equals("00")) {
            wsAuthAprvStat = 'A';
        } else {
            wsAuthAprvStat = 'D';
        }

        if (wsIdx >= 1 && wsIdx <= 5) {
            String s = "0" + wsIdx;
            ca.putAlpha(O_AUTH_KEYS + (wsIdx - 1) * 8, 8, pad.get(0, 8));
            setFld("TRNID" + s, pad.getAlpha(158, 15));
            setFld("PDATE" + s, wsAuthDate);
            setFld("PTIME" + s, wsAuthTime);
            setFld("PTYPE" + s, pad.getAlpha(36, 4));
            setFld("PAPRV" + s, String.valueOf(wsAuthAprvStat));
            setFld("PSTAT" + s, pad.getAlpha(173, 1));
            setFld("PAMT00" + wsIdx, wsAuthAmt);
            selAttr[wsIdx] = DFHBMUNP;
        }
    }

    // COBOL: INITIALIZE-AUTH-DATA
    private void initializeAuthData() {
        for (wsIdx = 1; wsIdx <= 5; wsIdx++) {
            String s = "0" + wsIdx;
            selAttr[wsIdx] = DFHBMPRO;
            setFld("TRNID" + s, "");
            setFld("PDATE" + s, "");
            setFld("PTIME" + s, "");
            setFld("PTYPE" + s, "");
            setFld("PAPRV" + s, "");
            setFld("PSTAT" + s, "");
            setFld("PAMT00" + wsIdx, "");
        }
    }

    // COBOL: RETURN-TO-PREV-SCREEN
    private void returnToPrevScreen() {
        byte[] to = ca.get(O_TO_PROGRAM, 8);
        if (allByte(to, (byte) 0) || allByte(to, (byte) ' ')) {
            ca.putAlpha(O_TO_PROGRAM, 8, "COSGN00C");
        }
        ca.putAlpha(O_FROM_TRANID, 4, WS_CICS_TRANID);
        ca.putAlpha(O_FROM_PROGRAM, 8, WS_PGM_AUTH_SMRY);
        ca.putAlpha(O_PGM_CONTEXT, 1, "0");
        cics.xctl(ca.getAlpha(O_TO_PROGRAM, 8).trim(), ca.copyOut());
        throw new EndTask();
    }

    // COBOL: SEND-PAULST-SCREEN
    private void sendPaulstScreen() {
        if (psbSchd) {
            psbSchd = false;
            cics.syncpoint(false);
        }
        populateHeaderInfo();
        setFld("ERRMSG", Alpha.get(wsMessage, 0, 80));
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> e : scr.entrySet()) {
            out.put(e.getKey(), Alpha.get(e.getValue(), 0, e.getValue().length));
        }
        cics.sendMap("COPAU0A", "COPAU00", out, sendErase);
    }

    // COBOL: RECEIVE-PAULST-SCREEN
    private void receivePaulstScreen() {
        Map<String, String> m = cics.receiveMap("COPAU0A", "COPAU00");
        if (m == null) return;
        for (Map.Entry<String, String> e : m.entrySet()) {
            byte[] f = scr.get(e.getKey());
            if (f != null && e.getValue() != null) {
                Alpha.move(f, 0, f.length, e.getValue());
            }
        }
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo() {
        LocalDateTime now = LocalDateTime.now();
        String year = String.format("%04d", now.getYear());
        String month = String.format("%02d", now.getMonthValue());
        String day = String.format("%02d", now.getDayOfMonth());
        String hh = String.format("%02d", now.getHour());
        String mi = String.format("%02d", now.getMinute());
        String ss = String.format("%02d", now.getSecond());

        setFld("TITLE01", CCDA_TITLE01);
        setFld("TITLE02", CCDA_TITLE02);
        setFld("TRNNAME", WS_CICS_TRANID);
        setFld("PGMNAME", WS_PGM_AUTH_SMRY);

        curMM = month;
        curDD = day;
        curYY = year.substring(2, 4);
        setFld("CURDATE", curMM + "/" + curDD + "/" + curYY);
        setFld("CURTIME", hh + ":" + mi + ":" + ss);
    }

    // COBOL: GATHER-ACCOUNT-DETAILS
    private void gatherAccountDetails() {
        getCardXrefByAcct();
        getAcctDataByAcct();
        getCustDataByCust();

        setFld("CUSTID", cust.getAlpha(0, 9));

        String first = upTo(cust.getAlpha(9, 25), " ");
        String mid = cust.getAlpha(34, 1);
        String last = upTo(cust.getAlpha(59, 25), " ");
        Str.delimitedBySize(fld("CNAME"), 0, 25, first, " ", mid, " ", last);

        Str.delimitedBySize(fld("ADDR001"), 0, 25,
                upTo(cust.getAlpha(84, 50), "  "), ",", upTo(cust.getAlpha(134, 50), "  "));
        Str.delimitedBySize(fld("ADDR002"), 0, 25,
                upTo(cust.getAlpha(184, 50), "  "), ",", cust.getAlpha(234, 2), ",",
                cust.getAlpha(239, 10).substring(0, 5));

        setFld("PHONE1", cust.getAlpha(249, 15));
        String amt12 = edit(acct.getZoned(24, 12, 2, true), 8);
        setFld("CREDLIM", amt12);
        String amt9 = edit(acct.getZoned(36, 12, 2, true), 5);
        setFld("CASHLIM", amt9);

        getAuthSummary();

        if (smryFlag == 'Y') {
            setFld("APPRCNT", count3(comp2(pas.bytes(), 50)));
            setFld("DECLCNT", count3(comp2(pas.bytes(), 52)));
            setFld("CREDBAL", edit(unpack(pas.bytes(), 38, 6, 2), 8));
            setFld("CASHBAL", edit(unpack(pas.bytes(), 44, 6, 2), 5));
            setFld("APPRAMT", edit(unpack(pas.bytes(), 54, 6, 2), 5));
            setFld("DECLAMT", edit(unpack(pas.bytes(), 60, 6, 2), 5));
        } else {
            for (String n : new String[]{"APPRCNT", "DECLCNT", "CREDBAL", "CASHBAL", "APPRAMT", "DECLAMT"}) {
                byte[] f = fld(n);
                java.util.Arrays.fill(f, (byte) '0');
            }
        }
    }

    // COBOL: GETCARDXREF-BYACCT
    private void getCardXrefByAcct() {
        rid.putAlpha(25, 11, wsAcctId);
        int resp = cics.read(WS_CARDXREFNAME_ACCT_PATH, rid.get(25, 11), xref.bytes(), false);
        int reas = 0;
        if (resp == CicsContext.NORMAL) {
            ca.putAlpha(O_CUST_ID, 9, xref.get(16, 9));
            ca.putAlpha(O_CARD_NUM, 16, xref.get(0, 16));
        } else if (resp == CicsContext.NOTFND) {
            Str.delimitedBySize(wsMessage, 0, 80,
                    "Account:", Alpha.get(wsAcctId, 0, 11),
                    " not found in XREF file. Resp:", dis9(resp),
                    " Reas:", dis9(reas));
            sendPaulstScreen();
        } else {
            errFlag = true;
            Str.delimitedBySize(wsMessage, 0, 80,
                    "Account:", rid.getAlpha(25, 11),
                    " System error while reading XREF file. Resp:",
                    dis9(resp), " Reas:", dis9(reas));
            sendPaulstScreen();
        }
    }

    // COBOL: GETACCTDATA-BYACCT
    private void getAcctDataByAcct() {
        rid.putAlpha(25, 11, xref.get(25, 11));
        int resp = cics.read(WS_ACCTFILENAME, rid.get(25, 11), acct.bytes(), false);
        int reas = 0;
        if (resp == CicsContext.NORMAL) {
            // CONTINUE
        } else if (resp == CicsContext.NOTFND) {
            Str.delimitedBySize(wsMessage, 0, 80,
                    "Account:", rid.getAlpha(25, 11),
                    " not found in ACCT file. Resp:", dis9(resp),
                    " Reas:", dis9(reas));
            sendPaulstScreen();
        } else {
            errFlag = true;
            Str.delimitedBySize(wsMessage, 0, 80,
                    "Account:", rid.getAlpha(25, 11),
                    " System error while reading ACCT file. Resp:",
                    dis9(resp), " Reas:", dis9(reas));
            sendPaulstScreen();
        }
    }

    // COBOL: GETCUSTDATA-BYCUST
    private void getCustDataByCust() {
        rid.putAlpha(16, 9, xref.get(16, 9));
        int resp = cics.read(WS_CUSTFILENAME, rid.get(16, 9), cust.bytes(), false);
        int reas = 0;
        if (resp == CicsContext.NORMAL) {
            // CONTINUE
        } else if (resp == CicsContext.NOTFND) {
            Str.delimitedBySize(wsMessage, 0, 80,
                    "Customer:", rid.getAlpha(16, 9),
                    " not found in CUST file. Resp:", dis9(resp),
                    " Reas:", dis9(reas));
            sendPaulstScreen();
        } else {
            errFlag = true;
            Str.delimitedBySize(wsMessage, 0, 80,
                    "Customer:", rid.getAlpha(16, 9),
                    " System error while reading CUST file. Resp:",
                    dis9(resp), " Reas:", dis9(reas));
            sendPaulstScreen();
        }
    }

    // COBOL: GET-AUTH-SUMMARY
    private void getAuthSummary() {
        schedulePsb();

        // MOVE CDEMO-ACCT-ID TO PA-ACCT-ID (COMP-3 S9(11))
        long acctId = 0;
        String a = ca.getAlpha(O_ACCT_ID, 11);
        if (isNumeric(a.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1))) {
            acctId = Long.parseLong(a);
        }
        pack(pas.bytes(), 0, 6, acctId);

        String dibstat = dli("GU PAUTSUM0 WHERE ACCNTID = PA-ACCT-ID");
        imsReturnCode = fix2(dibstat);
        if (statusOk()) {
            smryFlag = 'Y';
        } else if (imsReturnCode.equals("GE")) {
            smryFlag = 'N';
        } else {
            errFlag = true;
            Str.delimitedBySize(wsMessage, 0, 80,
                    " System error while reading AUTH Summary: Code:", imsReturnCode);
            sendPaulstScreen();
        }
    }

    // COBOL: SCHEDULE-PSB
    private void schedulePsb() {
        String dibstat = dli("SCHD PSB(PSBPAUTB) NODHABEND");
        imsReturnCode = fix2(dibstat);
        if (imsReturnCode.equals("TC")) {
            dli("TERM");
            dibstat = dli("SCHD PSB(PSBPAUTB) NODHABEND");
            imsReturnCode = fix2(dibstat);
        }
        if (statusOk()) {
            psbSchd = true;
        } else {
            errFlag = true;
            Str.delimitedBySize(wsMessage, 0, 80,
                    " System error while scheduling PSB: Code:", imsReturnCode);
            sendPaulstScreen();
        }
    }

    // ---- IMS middleware (EXEC DLI) is not available in this platform ----
    private static String dli(String call) {
        throw new UnsupportedOperationException("IMS DL/I call not supported: " + call);
    }

    // ---- helpers ----
    private boolean statusOk() {
        return imsReturnCode.equals("  ") || imsReturnCode.equals("FW");
    }

    private static String fix2(String s) {
        if (s == null) s = "";
        if (s.length() >= 2) return s.substring(0, 2);
        return (s + "  ").substring(0, 2);
    }

    private void initializeCommarea() {
        ca.fill((byte) ' ');
        ca.putAlpha(O_PGM_CONTEXT, 1, "0");
        ca.putAlpha(O_CUST_ID, 9, "000000000");
        ca.putAlpha(O_ACCT_ID, 11, "00000000000");
        ca.putAlpha(O_CARD_NUM, 16, "0000000000000000");
        setPageNum(0);
    }

    private boolean isReenter() {
        return ca.bytes()[O_PGM_CONTEXT] == (byte) '1';
    }

    private void setReenter(boolean re) {
        ca.bytes()[O_PGM_CONTEXT] = (byte) (re ? '1' : '0');
    }

    private boolean isNextPage() {
        return ca.bytes()[O_NEXT_PAGE_FLG] == (byte) 'Y';
    }

    private void setNextPage(boolean yes) {
        ca.bytes()[O_NEXT_PAGE_FLG] = (byte) (yes ? 'Y' : 'N');
    }

    private int pageNum() {
        byte[] b = ca.bytes();
        return (short) (((b[O_PAGE_NUM] & 0xFF) << 8) | (b[O_PAGE_NUM + 1] & 0xFF));
    }

    private void setPageNum(int v) {
        byte[] b = ca.bytes();
        b[O_PAGE_NUM] = (byte) (v >> 8);
        b[O_PAGE_NUM + 1] = (byte) v;
    }

    private byte[] prevPg(int n) {
        int off = O_PREV_PG + (n - 1) * 8;
        byte[] r = spaces(8);
        if (off >= 0 && off + 8 <= CA_LEN) {
            System.arraycopy(ca.bytes(), off, r, 0, 8);
        }
        return r;
    }

    private void setPrevPg(int n, byte[] key) {
        int off = O_PREV_PG + (n - 1) * 8;
        if (off >= 0 && off + 8 <= CA_LEN) {
            System.arraycopy(key, 0, ca.bytes(), off, 8);
        }
    }

    private byte[] fld(String name) {
        return scr.get(name);
    }

    private void setFld(String name, String value) {
        byte[] f = scr.get(name);
        Alpha.move(f, 0, f.length, value);
    }

    private void lowValuesScreen() {
        for (byte[] f : scr.values()) {
            java.util.Arrays.fill(f, (byte) 0);
        }
    }

    private static boolean allByte(byte[] b, byte v) {
        for (byte x : b) {
            if (x != v) return false;
        }
        return true;
    }

    private static boolean isNumeric(byte[] b) {
        if (b.length == 0) return false;
        for (byte x : b) {
            if (x < '0' || x > '9') return false;
        }
        return true;
    }

    private static String upTo(String s, String delim) {
        int i = s.indexOf(delim);
        return i < 0 ? s : s.substring(0, i);
    }

    private static String dis9(int v) {
        return String.format("%09d", Math.abs((long) v) % 1000000000L);
    }

    private static String count3(int v) {
        return String.format("%03d", Math.abs(v) % 1000);
    }

    private static int comp2(byte[] b, int off) {
        return (short) (((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF));
    }

    private static BigDecimal unpack(byte[] b, int off, int len, int scale) {
        long acc = 0;
        boolean neg = false;
        for (int i = 0; i < len; i++) {
            int hi = (b[off + i] & 0xF0) >> 4;
            int lo = b[off + i] & 0x0F;
            acc = acc * 10 + hi;
            if (i < len - 1) {
                acc = acc * 10 + lo;
            } else {
                neg = (lo == 0x0D);
            }
        }
        BigDecimal r = BigDecimal.valueOf(acc, scale);
        return neg ? r.negate() : r;
    }

    private static void pack(byte[] dst, int off, int len, long v) {
        boolean neg = v < 0;
        long a = Math.abs(v);
        dst[off + len - 1] = (byte) (((int) (a % 10) << 4) | (neg ? 0x0D : 0x0C));
        a /= 10;
        for (int i = len - 2; i >= 0; i--) {
            int lo = (int) (a % 10);
            a /= 10;
            int hi = (int) (a % 10);
            a /= 10;
            dst[off + i] = (byte) ((hi << 4) | lo);
        }
    }

    // numeric edited: PIC -zzz...9.99 (intDigits integer positions after the sign)
    private static String edit(BigDecimal v, int intDigits) {
        BigDecimal t = v.setScale(2, RoundingMode.DOWN);
        boolean neg = t.signum() < 0;
        String digs = t.abs().movePointRight(2).toBigInteger().toString();
        int total = intDigits + 2;
        if (digs.length() > total) digs = digs.substring(digs.length() - total);
        StringBuilder pad0 = new StringBuilder();
        for (int i = digs.length(); i < total; i++) pad0.append('0');
        digs = pad0 + digs;
        String ip = digs.substring(0, intDigits);
        String fp = digs.substring(intDigits);
        StringBuilder sb = new StringBuilder();
        sb.append(neg ? '-' : ' ');
        boolean sup = true;
        for (int i = 0; i < ip.length(); i++) {
            char c = ip.charAt(i);
            if (sup && c == '0' && i < intDigits - 1) {
                sb.append(' ');
            } else {
                sup = false;
                sb.append(c);
            }
        }
        sb.append('.').append(fp);
        return sb.toString();
    }
}
