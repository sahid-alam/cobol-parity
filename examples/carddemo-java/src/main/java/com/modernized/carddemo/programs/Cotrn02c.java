package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Cotrn02c implements CobolProgram {

    // ---- constants (WORKING-STORAGE VALUE clauses) ----
    private static final String WS_PGMNAME = "COTRN02C";
    private static final String WS_TRANID = "CT02";
    private static final String WS_TRANSACT_FILE = "TRANSACT";
    private static final String WS_CCXREF_FILE = "CCXREF";
    private static final String WS_CXACAIX_FILE = "CXACAIX";
    private static final String WS_DATE_FORMAT = "YYYY-MM-DD";
    private static final String CCDA_TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String CCDA_TITLE02 = "              CardDemo                  ";
    private static final String CCDA_MSG_INVALID_KEY = "Invalid key pressed. Please see below...         ";
    private static final byte DFHGREEN = (byte) 0xF4;

    // ---- CARDDEMO-COMMAREA offsets (218 bytes incl. CDEMO-CT02-INFO) ----
    private static final int COMM_LEN = 218;
    private static final int C_FROM_TRANID = 0;     // X(4)
    private static final int C_FROM_PROGRAM = 4;    // X(8)
    private static final int C_TO_TRANID = 12;      // X(4)
    private static final int C_TO_PROGRAM = 16;     // X(8)
    private static final int C_PGM_CONTEXT = 33;    // 9(1)
    private static final int C_CUST_ID = 34;        // 9(9)
    private static final int C_ACCT_ID = 118;       // 9(11)
    private static final int C_CARD_NUM = 130;      // 9(16)
    private static final int C_CT02_PAGE_NUM = 192; // 9(8)
    private static final int C_CT02_NEXT_PAGE_FLG = 200;
    private static final int C_CT02_TRN_SELECTED = 202; // X(16)

    // ---- TRAN-RECORD offsets (350) ----
    private static final int TRAN_LEN = 350;
    private static final int T_ID = 0;
    private static final int T_TYPE_CD = 16;
    private static final int T_CAT_CD = 18;
    private static final int T_SOURCE = 22;
    private static final int T_DESC = 32;
    private static final int T_AMT = 132;
    private static final int T_MERCHANT_ID = 143;
    private static final int T_MERCHANT_NAME = 152;
    private static final int T_MERCHANT_CITY = 202;
    private static final int T_MERCHANT_ZIP = 252;
    private static final int T_CARD_NUM = 262;
    private static final int T_ORIG_TS = 278;
    private static final int T_PROC_TS = 304;

    // ---- CARD-XREF-RECORD offsets (50) ----
    private static final int XREF_LEN = 50;
    private static final int X_CARD_NUM = 0;
    private static final int X_ACCT_ID = 25;

    // ---- map layout (COTRN2AI / COTRN2AO) ----
    private static final String[] NAMES = {
        "TRNNAME", "TITLE01", "CURDATE", "PGMNAME", "TITLE02", "CURTIME",
        "ACTIDIN", "CARDNIN", "TTYPCD", "TCATCD", "TRNSRC", "TDESC", "TRNAMT",
        "TORIGDT", "TPROCDT", "MID", "MNAME", "MCITY", "MZIP", "CONFIRM", "ERRMSG"};
    private static final int[] LENS = {
        4, 40, 8, 8, 40, 8, 11, 16, 2, 4, 10, 60, 12, 10, 10, 9, 30, 25, 10, 1, 78};
    private static final int[] START = new int[NAMES.length];
    private static final Map<String, Integer> IDX = new LinkedHashMap<>();
    private static final int SCREEN_LEN;

    static {
        int off = 12;
        for (int i = 0; i < NAMES.length; i++) {
            START[i] = off;
            IDX.put(NAMES[i], i);
            off += 7 + LENS[i];
        }
        SCREEN_LEN = off;
    }

    private static final class TaskEnd extends RuntimeException {
        private static final long serialVersionUID = 1L;
        TaskEnd() {
            super(null, null, false, false);
        }
    }

    // ---- working storage ----
    private CicsContext cics;
    private CobRecord comm;
    private CobRecord screen;
    private CobRecord tran;
    private CobRecord xref;
    private String wsMessage;
    private boolean errFlg;

    public Cotrn02c() {
    }

    @Override
    public void handle(CicsContext cics) {
        this.cics = cics;
        initStorage();
        try {
            mainPara();
        } catch (TaskEnd e) {
            // task ended via EXEC CICS RETURN / XCTL
        }
    }

    private void initStorage() {
        comm = new CobRecord(COMM_LEN);
        comm.fill((byte) ' ');
        comm.putAlpha(C_PGM_CONTEXT, 1, "0");
        comm.putAlpha(C_CUST_ID, 9, "000000000");
        comm.putAlpha(C_ACCT_ID, 11, "00000000000");
        comm.putAlpha(C_CARD_NUM, 16, "0000000000000000");
        comm.putAlpha(C_CT02_PAGE_NUM, 8, "00000000");
        comm.putAlpha(C_CT02_NEXT_PAGE_FLG, 1, "N");
        screen = new CobRecord(SCREEN_LEN);
        screen.fill((byte) ' ');
        tran = new CobRecord(TRAN_LEN);
        tran.fill((byte) ' ');
        xref = new CobRecord(XREF_LEN);
        xref.fill((byte) ' ');
        wsMessage = pad("", 80);
        errFlg = false;
    }

    // ---------------------------------------------------------------
    // helpers
    // ---------------------------------------------------------------
    private static String pad(String s, int n) {
        if (s.length() >= n) {
            return s.substring(0, n);
        }
        return s + " ".repeat(n - s.length());
    }

    private static String str(byte[] b) {
        return new String(b, StandardCharsets.ISO_8859_1);
    }

    private static boolean allOf(byte[] b, int v) {
        for (byte x : b) {
            if ((x & 0xFF) != v) {
                return false;
            }
        }
        return true;
    }

    private static boolean isSpOrLv(byte[] b) {
        return allOf(b, ' ') || allOf(b, 0);
    }

    private static boolean isNumeric(String s) {
        if (s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    private static String digits(BigInteger v, int n) {
        String t = v.mod(BigInteger.TEN.pow(n)).toString();
        return "0".repeat(n - t.length()) + t;
    }

    // alphanumeric -> unsigned numeric display value (low nibble of each byte)
    private static BigInteger alphaToInt(String s) {
        BigInteger r = BigInteger.ZERO;
        for (int i = 0; i < s.length(); i++) {
            r = r.multiply(BigInteger.TEN).add(BigInteger.valueOf(s.charAt(i) & 0x0F));
        }
        return r;
    }

    // FUNCTION NUMVAL / NUMVAL-C
    private static BigDecimal numval(String s) {
        String t = s.trim().replace(",", "").replace("$", "");
        boolean neg = false;
        if (t.startsWith("-")) {
            neg = true;
            t = t.substring(1).trim();
        } else if (t.startsWith("+")) {
            t = t.substring(1).trim();
        } else if (t.endsWith("-")) {
            neg = true;
            t = t.substring(0, t.length() - 1).trim();
        } else if (t.endsWith("+")) {
            t = t.substring(0, t.length() - 1).trim();
        }
        try {
            BigDecimal b = new BigDecimal(t);
            return neg ? b.negate() : b;
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    // store into S9(9)V99 with truncation
    private static BigDecimal fitAmt(BigDecimal v) {
        BigInteger u = v.abs().movePointRight(2).toBigInteger().mod(BigInteger.TEN.pow(11));
        BigDecimal r = new BigDecimal(u, 2);
        return v.signum() < 0 ? r.negate() : r;
    }

    // MOVE to PIC +99999999.99
    private static String editAmt(BigDecimal v) {
        BigInteger u = v.abs().movePointRight(2).toBigInteger().mod(BigInteger.TEN.pow(10));
        String d = digits(u, 10);
        return (v.signum() < 0 ? "-" : "+") + d.substring(0, 8) + "." + d.substring(8);
    }

    private byte[] fb(String name) {
        int i = IDX.get(name);
        return screen.get(START[i] + 7, LENS[i]);
    }

    private String fs(String name) {
        return str(fb(name));
    }

    private void setF(String name, String v) {
        int i = IDX.get(name);
        screen.putAlpha(START[i] + 7, LENS[i], pad(v, LENS[i]));
    }

    private void setL(String name, int v) {
        int i = IDX.get(name);
        byte[] b = new byte[] {(byte) ((v >> 8) & 0xFF), (byte) (v & 0xFF)};
        screen.putAlpha(START[i], 2, b);
    }

    private String commGet(int off, int len) {
        return str(comm.get(off, len));
    }

    private void commPut(int off, int len, String v) {
        comm.putAlpha(off, len, pad(v, len));
    }

    private boolean cdemoPgmReenter() {
        return commGet(C_PGM_CONTEXT, 1).equals("1");
    }

    private void fail(String message, String lenField) {
        errFlg = true;
        wsMessage = pad(message, 80);
        setL(lenField, -1);
        sendTrnaddScreen();
    }

    private void displayResp(int resp) {
        Display.line("RESP:", Display.binary(resp, 4, true), "REAS:", Display.binary(0, 4, true));
    }

    // ---------------------------------------------------------------
    // COBOL: MAIN-PARA
    // ---------------------------------------------------------------
    private void mainPara() {
        errFlg = false;
        wsMessage = pad("", 80);
        setF("ERRMSG", "");

        if (cics.eibcalen() == 0) {
            commPut(C_TO_PROGRAM, 8, "COSGN00C");
            returnToPrevScreen();
        } else {
            byte[] ca = cics.commarea();
            int n = Math.min(Math.min(cics.eibcalen(), ca.length), COMM_LEN);
            comm.fill((byte) ' ');
            comm.putAlpha(0, n, Arrays.copyOf(ca, n));
            if (!cdemoPgmReenter()) {
                commPut(C_PGM_CONTEXT, 1, "1");
                screen.fill((byte) 0);
                setL("ACTIDIN", -1);
                byte[] sel = comm.get(C_CT02_TRN_SELECTED, 16);
                if (!allOf(sel, ' ') && !allOf(sel, 0)) {
                    setF("CARDNIN", str(sel));
                    processEnterKey();
                }
                sendTrnaddScreen();
            } else {
                receiveTrnaddScreen();
                String aid = cics.eibaid();
                if (aid == null) {
                    aid = "";
                }
                switch (aid) {
                    case "ENTER":
                        processEnterKey();
                        break;
                    case "PF3": {
                        byte[] from = comm.get(C_FROM_PROGRAM, 8);
                        if (isSpOrLv(from)) {
                            commPut(C_TO_PROGRAM, 8, "COMEN01C");
                        } else {
                            commPut(C_TO_PROGRAM, 8, str(from));
                        }
                        returnToPrevScreen();
                        break;
                    }
                    case "PF4":
                        clearCurrentScreen();
                        break;
                    case "PF5":
                        copyLastTranData();
                        break;
                    default:
                        errFlg = true;
                        wsMessage = pad(CCDA_MSG_INVALID_KEY, 80);
                        sendTrnaddScreen();
                        break;
                }
            }
        }

        cics.returnTo(WS_TRANID, comm.copyOut());
    }

    // ---------------------------------------------------------------
    // COBOL: PROCESS-ENTER-KEY
    // ---------------------------------------------------------------
    private void processEnterKey() {
        validateInputKeyFields();
        validateInputDataFields();

        char c = fs("CONFIRM").charAt(0);
        if (c == 'Y' || c == 'y') {
            addTransaction();
        } else if (c == 'N' || c == 'n' || c == ' ' || c == 0) {
            fail("Confirm to add this transaction...", "CONFIRM");
        } else {
            fail("Invalid value. Valid values are (Y/N)...", "CONFIRM");
        }
    }

    // ---------------------------------------------------------------
    // COBOL: VALIDATE-INPUT-KEY-FIELDS
    // ---------------------------------------------------------------
    private void validateInputKeyFields() {
        byte[] act = fb("ACTIDIN");
        byte[] card = fb("CARDNIN");
        if (!isSpOrLv(act)) {
            if (!isNumeric(str(act))) {
                fail("Account ID must be Numeric...", "ACTIDIN");
            }
            BigInteger v = numval(str(act)).toBigInteger();
            String d = digits(v, 11);
            xref.putAlpha(X_ACCT_ID, 11, d);
            setF("ACTIDIN", d);
            readCxacaixFile();
            setF("CARDNIN", xref.getAlpha(X_CARD_NUM, 16));
        } else if (!isSpOrLv(card)) {
            if (!isNumeric(str(card))) {
                fail("Card Number must be Numeric...", "CARDNIN");
            }
            BigInteger v = numval(str(card)).toBigInteger();
            String d = digits(v, 16);
            xref.putAlpha(X_CARD_NUM, 16, d);
            setF("CARDNIN", d);
            readCcxrefFile();
            setF("ACTIDIN", xref.getAlpha(X_ACCT_ID, 11));
        } else {
            fail("Account or Card Number must be entered...", "ACTIDIN");
        }
    }

    // ---------------------------------------------------------------
    // COBOL: VALIDATE-INPUT-DATA-FIELDS
    // ---------------------------------------------------------------
    private void validateInputDataFields() {
        if (errFlg) {
            for (String n : new String[] {"TTYPCD", "TCATCD", "TRNSRC", "TRNAMT", "TDESC",
                "TORIGDT", "TPROCDT", "MID", "MNAME", "MCITY", "MZIP"}) {
                setF(n, "");
            }
        }

        String[][] empties = {
            {"TTYPCD", "Type CD can NOT be empty..."},
            {"TCATCD", "Category CD can NOT be empty..."},
            {"TRNSRC", "Source can NOT be empty..."},
            {"TDESC", "Description can NOT be empty..."},
            {"TRNAMT", "Amount can NOT be empty..."},
            {"TORIGDT", "Orig Date can NOT be empty..."},
            {"TPROCDT", "Proc Date can NOT be empty..."},
            {"MID", "Merchant ID can NOT be empty..."},
            {"MNAME", "Merchant Name can NOT be empty..."},
            {"MCITY", "Merchant City can NOT be empty..."},
            {"MZIP", "Merchant Zip can NOT be empty..."}};
        for (String[] e : empties) {
            if (isSpOrLv(fb(e[0]))) {
                fail(e[1], e[0]);
            }
        }

        if (!isNumeric(fs("TTYPCD"))) {
            fail("Type CD must be Numeric...", "TTYPCD");
        } else if (!isNumeric(fs("TCATCD"))) {
            fail("Category CD must be Numeric...", "TCATCD");
        }

        String amt = fs("TRNAMT");
        char sign = amt.charAt(0);
        if ((sign != '-' && sign != '+')
                || !isNumeric(amt.substring(1, 9))
                || amt.charAt(9) != '.'
                || !isNumeric(amt.substring(10, 12))) {
            fail("Amount should be in format -99999999.99", "TRNAMT");
        }

        String od = fs("TORIGDT");
        if (!isNumeric(od.substring(0, 4))
                || od.charAt(4) != '-'
                || !isNumeric(od.substring(5, 7))
                || od.charAt(7) != '-'
                || !isNumeric(od.substring(8, 10))) {
            fail("Orig Date should be in format YYYY-MM-DD", "TORIGDT");
        }

        String pd = fs("TPROCDT");
        if (!isNumeric(pd.substring(0, 4))
                || pd.charAt(4) != '-'
                || !isNumeric(pd.substring(5, 7))
                || pd.charAt(7) != '-'
                || !isNumeric(pd.substring(8, 10))) {
            fail("Proc Date should be in format YYYY-MM-DD", "TPROCDT");
        }

        BigDecimal tranAmtN = fitAmt(numval(fs("TRNAMT")));
        setF("TRNAMT", editAmt(tranAmtN));

        checkDate("TORIGDT", "Orig Date - Not a valid date...");
        checkDate("TPROCDT", "Proc Date - Not a valid date...");

        if (!isNumeric(fs("MID"))) {
            fail("Merchant ID must be Numeric...", "MID");
        }
    }

    private void checkDate(String field, String message) {
        CobRecord date = new CobRecord(10);
        CobRecord fmt = new CobRecord(10);
        CobRecord result = new CobRecord(80);
        date.putAlpha(0, 10, fs(field));
        fmt.putAlpha(0, 10, WS_DATE_FORMAT);
        result.fill((byte) ' ');
        Programs.call("CSUTLDTC", date, fmt, result);
        String sev = result.getAlpha(0, 4);
        String msgNum = result.getAlpha(15, 4);
        if (!sev.equals("0000")) {
            if (!msgNum.equals("2513")) {
                fail(message, field);
            }
        }
    }

    // ---------------------------------------------------------------
    // COBOL: ADD-TRANSACTION
    // ---------------------------------------------------------------
    private void addTransaction() {
        setTranIdHighValues();
        startbrTransactFile();
        readprevTransactFile();
        endbrTransactFile();
        BigInteger id = alphaToInt(tran.getAlpha(T_ID, 16));
        id = id.add(BigInteger.ONE);
        id = id.mod(BigInteger.TEN.pow(16));

        // INITIALIZE TRAN-RECORD
        tran.fill((byte) ' ');
        tran.putAlpha(T_CAT_CD, 4, "0000");
        tran.putAlpha(T_AMT, 11, "00000000000");
        tran.putAlpha(T_MERCHANT_ID, 9, "000000000");

        tran.putAlpha(T_ID, 16, digits(id, 16));
        tran.putAlpha(T_TYPE_CD, 2, fs("TTYPCD"));
        tran.putAlpha(T_CAT_CD, 4, fs("TCATCD"));
        tran.putAlpha(T_SOURCE, 10, fs("TRNSRC"));
        tran.putAlpha(T_DESC, 100, pad(fs("TDESC"), 100));
        BigDecimal amt = fitAmt(numval(fs("TRNAMT")));
        tran.putZoned(T_AMT, 11, 2, true, amt);
        tran.putAlpha(T_CARD_NUM, 16, fs("CARDNIN"));
        tran.putAlpha(T_MERCHANT_ID, 9, fs("MID"));
        tran.putAlpha(T_MERCHANT_NAME, 50, pad(fs("MNAME"), 50));
        tran.putAlpha(T_MERCHANT_CITY, 50, pad(fs("MCITY"), 50));
        tran.putAlpha(T_MERCHANT_ZIP, 10, fs("MZIP"));
        tran.putAlpha(T_ORIG_TS, 26, pad(fs("TORIGDT"), 26));
        tran.putAlpha(T_PROC_TS, 26, pad(fs("TPROCDT"), 26));
        writeTransactFile();
    }

    // ---------------------------------------------------------------
    // COBOL: COPY-LAST-TRAN-DATA
    // ---------------------------------------------------------------
    private void copyLastTranData() {
        validateInputKeyFields();

        setTranIdHighValues();
        startbrTransactFile();
        readprevTransactFile();
        endbrTransactFile();

        if (!errFlg) {
            BigDecimal amt = tran.getZoned(T_AMT, 11, 2, true);
            String amtE = editAmt(amt);
            setF("TTYPCD", tran.getAlpha(T_TYPE_CD, 2));
            setF("TCATCD", tran.getAlpha(T_CAT_CD, 4));
            setF("TRNSRC", tran.getAlpha(T_SOURCE, 10));
            setF("TRNAMT", amtE);
            setF("TDESC", tran.getAlpha(T_DESC, 100));
            setF("TORIGDT", tran.getAlpha(T_ORIG_TS, 26));
            setF("TPROCDT", tran.getAlpha(T_PROC_TS, 26));
            setF("MID", tran.getAlpha(T_MERCHANT_ID, 9));
            setF("MNAME", tran.getAlpha(T_MERCHANT_NAME, 50));
            setF("MCITY", tran.getAlpha(T_MERCHANT_CITY, 50));
            setF("MZIP", tran.getAlpha(T_MERCHANT_ZIP, 10));
        }

        processEnterKey();
    }

    // ---------------------------------------------------------------
    // COBOL: RETURN-TO-PREV-SCREEN
    // ---------------------------------------------------------------
    private void returnToPrevScreen() {
        if (isSpOrLv(comm.get(C_TO_PROGRAM, 8))) {
            commPut(C_TO_PROGRAM, 8, "COSGN00C");
        }
        commPut(C_FROM_TRANID, 4, WS_TRANID);
        commPut(C_FROM_PROGRAM, 8, WS_PGMNAME);
        commPut(C_PGM_CONTEXT, 1, "0");
        cics.xctl(commGet(C_TO_PROGRAM, 8).trim(), comm.copyOut());
        throw new TaskEnd();
    }

    // ---------------------------------------------------------------
    // COBOL: SEND-TRNADD-SCREEN
    // ---------------------------------------------------------------
    private void sendTrnaddScreen() {
        populateHeaderInfo();
        setF("ERRMSG", wsMessage);

        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 0; i < NAMES.length; i++) {
            String v = str(screen.get(START[i] + 7, LENS[i])).replace('\0', ' ');
            fields.put(NAMES[i], v);
        }
        int errIdx = IDX.get("ERRMSG");
        byte color = screen.get(START[errIdx] + 3, 1)[0];
        if (color != 0 && color != ' ') {
            fields.put("ERRMSGC", String.valueOf((char) (color & 0xFF)));
        }
        cics.sendMap("COTRN2A", "COTRN02", fields, true);

        cics.returnTo(WS_TRANID, comm.copyOut());
        throw new TaskEnd();
    }

    // ---------------------------------------------------------------
    // COBOL: RECEIVE-TRNADD-SCREEN
    // ---------------------------------------------------------------
    private void receiveTrnaddScreen() {
        Map<String, String> in = cics.receiveMap("COTRN2A", "COTRN02");
        if (in == null) {
            return; // MAPFAIL: RESP is not tested by the program
        }
        for (int i = 0; i < NAMES.length; i++) {
            String v = in.get(NAMES[i]);
            if (v != null) {
                setF(NAMES[i], v);
                setL(NAMES[i], Math.min(v.length(), LENS[i]));
            } else {
                screen.putAlpha(START[i] + 7, LENS[i], new byte[LENS[i]]);
                setL(NAMES[i], 0);
            }
        }
    }

    // ---------------------------------------------------------------
    // COBOL: POPULATE-HEADER-INFO
    // ---------------------------------------------------------------
    private void populateHeaderInfo() {
        LocalDateTime now = LocalDateTime.now();
        setF("TITLE01", CCDA_TITLE01);
        setF("TITLE02", CCDA_TITLE02);
        setF("TRNNAME", WS_TRANID);
        setF("PGMNAME", WS_PGMNAME);
        String date = String.format("%02d/%02d/%02d", now.getMonthValue(), now.getDayOfMonth(),
            now.getYear() % 100);
        setF("CURDATE", date);
        String time = String.format("%02d:%02d:%02d", now.getHour(), now.getMinute(), now.getSecond());
        setF("CURTIME", time);
    }

    // ---------------------------------------------------------------
    // COBOL: READ-CXACAIX-FILE
    // ---------------------------------------------------------------
    private void readCxacaixFile() {
        byte[] key = xref.get(X_ACCT_ID, 11);
        byte[] buf = new byte[XREF_LEN];
        int resp = cics.read(WS_CXACAIX_FILE, key, buf, false);
        if (resp == CicsContext.NORMAL) {
            xref.copyFrom(buf);
        } else if (resp == CicsContext.NOTFND) {
            fail("Account ID NOT found...", "ACTIDIN");
        } else {
            displayResp(resp);
            fail("Unable to lookup Acct in XREF AIX file...", "ACTIDIN");
        }
    }

    // ---------------------------------------------------------------
    // COBOL: READ-CCXREF-FILE
    // ---------------------------------------------------------------
    private void readCcxrefFile() {
        byte[] key = xref.get(X_CARD_NUM, 16);
        byte[] buf = new byte[XREF_LEN];
        int resp = cics.read(WS_CCXREF_FILE, key, buf, false);
        if (resp == CicsContext.NORMAL) {
            xref.copyFrom(buf);
        } else if (resp == CicsContext.NOTFND) {
            fail("Card Number NOT found...", "CARDNIN");
        } else {
            displayResp(resp);
            fail("Unable to lookup Card # in XREF file...", "CARDNIN");
        }
    }

    private void setTranIdHighValues() {
        byte[] ff = new byte[16];
        Arrays.fill(ff, (byte) 0xFF);
        tran.putAlpha(T_ID, 16, ff);
    }

    // ---------------------------------------------------------------
    // COBOL: STARTBR-TRANSACT-FILE
    // ---------------------------------------------------------------
    private void startbrTransactFile() {
        int resp = cics.startBrowse(WS_TRANSACT_FILE, tran.get(T_ID, 16));
        if (resp == CicsContext.NORMAL) {
            return;
        } else if (resp == CicsContext.NOTFND) {
            fail("Transaction ID NOT found...", "ACTIDIN");
        } else {
            displayResp(resp);
            fail("Unable to lookup Transaction...", "ACTIDIN");
        }
    }

    // ---------------------------------------------------------------
    // COBOL: READPREV-TRANSACT-FILE
    // ---------------------------------------------------------------
    private void readprevTransactFile() {
        byte[] key = tran.get(T_ID, 16);
        byte[] buf = new byte[TRAN_LEN];
        int resp = cics.readPrev(WS_TRANSACT_FILE, key, buf);
        if (resp == CicsContext.NORMAL) {
            tran.copyFrom(buf);
        } else if (resp == CicsContext.ENDFILE) {
            tran.putAlpha(T_ID, 16, "0000000000000000");
        } else {
            displayResp(resp);
            fail("Unable to lookup Transaction...", "ACTIDIN");
        }
    }

    // ---------------------------------------------------------------
    // COBOL: ENDBR-TRANSACT-FILE
    // ---------------------------------------------------------------
    private void endbrTransactFile() {
        cics.endBrowse(WS_TRANSACT_FILE);
    }

    // ---------------------------------------------------------------
    // COBOL: WRITE-TRANSACT-FILE
    // ---------------------------------------------------------------
    private void writeTransactFile() {
        int resp = cics.write(WS_TRANSACT_FILE, tran.get(T_ID, 16), tran.copyOut());
        if (resp == CicsContext.NORMAL) {
            initializeAllFields();
            wsMessage = pad("", 80);
            int errIdx = IDX.get("ERRMSG");
            screen.putAlpha(START[errIdx] + 3, 1, new byte[] {DFHGREEN});
            String id = tran.getAlpha(T_ID, 16);
            int sp = id.indexOf(' ');
            if (sp >= 0) {
                id = id.substring(0, sp);
            }
            String msg = "Transaction added successfully. " + " Your Tran ID is " + id + ".";
            wsMessage = pad(msg, 80);
            sendTrnaddScreen();
        } else if (resp == CicsContext.DUPKEY || resp == CicsContext.DUPREC) {
            fail("Tran ID already exist...", "ACTIDIN");
        } else {
            displayResp(resp);
            fail("Unable to Add Transaction...", "ACTIDIN");
        }
    }

    // ---------------------------------------------------------------
    // COBOL: CLEAR-CURRENT-SCREEN
    // ---------------------------------------------------------------
    private void clearCurrentScreen() {
        initializeAllFields();
        sendTrnaddScreen();
    }

    // ---------------------------------------------------------------
    // COBOL: INITIALIZE-ALL-FIELDS
    // ---------------------------------------------------------------
    private void initializeAllFields() {
        setL("ACTIDIN", -1);
        for (String n : new String[] {"ACTIDIN", "CARDNIN", "TTYPCD", "TCATCD", "TRNSRC", "TRNAMT",
            "TDESC", "TORIGDT", "TPROCDT", "MID", "MNAME", "MCITY", "MZIP", "CONFIRM"}) {
            setF(n, "");
        }
        wsMessage = pad("", 80);
    }
}
