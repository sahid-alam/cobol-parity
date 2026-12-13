package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

public final class Cobil00c implements CobolProgram {

    // ---- WORKING-STORAGE (WS-VARIABLES) ----
    private static final String WS_PGMNAME = "COBIL00C";
    private static final String WS_TRANID = "CB00";
    private static final String WS_TRANSACT_FILE = "TRANSACT";
    private static final String WS_ACCTDAT_FILE = "ACCTDAT";
    private static final String WS_CXACAIX_FILE = "CXACAIX";

    private String wsMessage = " ".repeat(80);
    private boolean errFlg = false;
    private boolean confPay = false;
    private int wsRespCd = 0;
    private int wsReasCd = 0;
    private final CobRecord wsTranIdNum = new CobRecord(16);
    private String wsTimestamp = "0000-00-00 00:00:00.000000";
    private boolean done = false;

    // ---- CARDDEMO-COMMAREA + CDEMO-CB00-INFO (218 bytes) ----
    private static final int CA_LEN = 218;
    private static final int CA_FROM_TRANID = 0;
    private static final int CA_FROM_PROGRAM = 4;
    private static final int CA_TO_PROGRAM = 16;
    private static final int CA_PGM_CONTEXT = 33;
    private static final int CA_NEXT_PAGE_FLG = 200;
    private static final int CA_TRN_SELECTED = 202;
    private final CobRecord comm = new CobRecord(CA_LEN);

    // ---- COBIL0AI / COBIL0AO (294 bytes, redefined) ----
    private static final int MAP_LEN = 294;
    private final CobRecord map = new CobRecord(MAP_LEN);
    // data offsets
    private static final int TRNNAME_D = 19, TRNNAME_N = 4;
    private static final int TITLE01_D = 30, TITLE01_N = 40;
    private static final int CURDATE_D = 77, CURDATE_N = 8;
    private static final int PGMNAME_D = 92, PGMNAME_N = 8;
    private static final int TITLE02_D = 107, TITLE02_N = 40;
    private static final int CURTIME_D = 154, CURTIME_N = 8;
    private static final int ACTIDIN_D = 169, ACTIDIN_N = 11;
    private static final int CURBAL_D = 187, CURBAL_N = 14;
    private static final int CONFIRM_D = 208, CONFIRM_N = 1;
    private static final int ERRMSG_D = 216, ERRMSG_N = 78;
    // length-field starts
    private static final int ACTIDINL = 162;
    private static final int CONFIRML = 201;
    // color attribute byte of ERRMSG
    private static final int ERRMSGC = 212;

    // ---- COTTL01Y ----
    private static final String CCDA_TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String CCDA_TITLE02 = "              CardDemo                  ";
    // ---- CSMSG01Y ----
    private static final String CCDA_MSG_INVALID_KEY =
            "Invalid key pressed. Please see below...         ";

    // ---- ACCOUNT-RECORD (300) ----
    private final CobRecord acct = new CobRecord(300);
    // ---- CARD-XREF-RECORD (50) ----
    private final CobRecord xref = new CobRecord(50);
    // ---- TRAN-RECORD (350) ----
    private final CobRecord tran = new CobRecord(350);

    private CicsContext cics;

    public Cobil00c() {
        comm.fill((byte) ' ');
        comm.putAlpha(CA_NEXT_PAGE_FLG, 1, "N");
        initAcct();
        initXref();
        initTran();
    }

    private void initAcct() {
        acct.fill((byte) ' ');
        acct.putZoned(0, 11, 0, false, BigDecimal.ZERO);
        for (int off : new int[] {12, 24, 36, 78, 90}) {
            acct.putZoned(off, 12, 2, true, BigDecimal.ZERO);
        }
    }

    private void initXref() {
        xref.fill((byte) ' ');
        xref.putZoned(16, 9, 0, false, BigDecimal.ZERO);
        xref.putZoned(25, 11, 0, false, BigDecimal.ZERO);
    }

    private void initTran() {
        tran.fill((byte) ' ');
        tran.putZoned(18, 4, 0, false, BigDecimal.ZERO);
        tran.putZoned(132, 11, 2, true, BigDecimal.ZERO);
        tran.putZoned(143, 9, 0, false, BigDecimal.ZERO);
    }

    private static boolean spacesOrLow(String s) {
        boolean sp = true;
        boolean lo = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != ' ') sp = false;
            if (c != '\0') lo = false;
        }
        return sp || lo;
    }

    private void setL(int start, int v) {
        byte[] b = map.bytes();
        b[start] = (byte) (v >> 8);
        b[start + 1] = (byte) v;
    }

    private String ws(String s, int n) {
        if (s.length() >= n) return s.substring(0, n);
        return s + " ".repeat(n - s.length());
    }

    private String actIdIn() {
        return map.getAlpha(ACTIDIN_D, ACTIDIN_N);
    }

    // COBOL: PROCEDURE DIVISION / MAIN-PARA
    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        errFlg = false;
        wsMessage = " ".repeat(80);
        map.putAlpha(ERRMSG_D, ERRMSG_N, " ".repeat(ERRMSG_N));

        int eibcalen = cics.eibcalen();
        if (eibcalen == 0) {
            comm.putAlpha(CA_TO_PROGRAM, 8, "COSGN00C");
            returnToPrevScreen();
        } else {
            byte[] ca = cics.commarea();
            int n = Math.min(eibcalen, ca == null ? 0 : ca.length);
            byte[] src = ca == null ? new byte[0] : Arrays.copyOfRange(ca, 0, n);
            comm.putAlpha(0, CA_LEN, src);
            boolean reenter = comm.getAlpha(CA_PGM_CONTEXT, 1).equals("1");
            if (!reenter) {
                comm.putAlpha(CA_PGM_CONTEXT, 1, "1");
                map.fill((byte) 0);
                setL(ACTIDINL, -1);
                String sel = comm.getAlpha(CA_TRN_SELECTED, 16);
                if (!spacesOrLow(sel)) {
                    map.putAlpha(ACTIDIN_D, ACTIDIN_N, sel);
                    processEnterKey();
                }
                sendBillpayScreen();
            } else {
                receiveBillpayScreen();
                String aid = cics.eibaid();
                if ("ENTER".equals(aid)) {
                    processEnterKey();
                } else if ("PF3".equals(aid)) {
                    String from = comm.getAlpha(CA_FROM_PROGRAM, 8);
                    if (spacesOrLow(from)) {
                        comm.putAlpha(CA_TO_PROGRAM, 8, "COMEN01C");
                    } else {
                        comm.putAlpha(CA_TO_PROGRAM, 8, from);
                    }
                    returnToPrevScreen();
                } else if ("PF4".equals(aid)) {
                    clearCurrentScreen();
                } else {
                    errFlg = true;
                    wsMessage = ws(CCDA_MSG_INVALID_KEY, 80);
                    sendBillpayScreen();
                }
            }
        }

        if (!done) {
            cics.returnTo(WS_TRANID, comm.copyOut());
        }
    }

    // COBOL: PROCESS-ENTER-KEY
    private void processEnterKey() {
        confPay = false;

        if (spacesOrLow(actIdIn())) {
            errFlg = true;
            wsMessage = ws("Acct ID can NOT be empty...", 80);
            setL(ACTIDINL, -1);
            sendBillpayScreen();
        }

        if (!errFlg) {
            byte[] idBytes = map.get(ACTIDIN_D, ACTIDIN_N);
            acct.moveFromAlpha(0, 11, 0, false, idBytes);
            xref.moveFromAlpha(25, 11, 0, false, idBytes);

            String conf = map.getAlpha(CONFIRM_D, CONFIRM_N);
            char cf = conf.charAt(0);
            if (cf == 'Y' || cf == 'y') {
                confPay = true;
                readAcctdatFile();
            } else if (cf == 'N' || cf == 'n') {
                clearCurrentScreen();
                errFlg = true;
            } else if (cf == ' ' || cf == '\0') {
                readAcctdatFile();
            } else {
                errFlg = true;
                wsMessage = ws("Invalid value. Valid values are (Y/N)...", 80);
                setL(CONFIRML, -1);
                sendBillpayScreen();
            }

            BigDecimal bal = acct.getZoned(12, 12, 2, true);
            String wsCurrBal = editBal(bal);
            map.putAlpha(CURBAL_D, CURBAL_N, wsCurrBal);
        }

        if (!errFlg) {
            BigDecimal bal = acct.getZoned(12, 12, 2, true);
            if (bal.signum() <= 0 && !spacesOrLow(actIdIn())) {
                errFlg = true;
                wsMessage = ws("You have nothing to pay...", 80);
                setL(ACTIDINL, -1);
                sendBillpayScreen();
            }
        }

        if (!errFlg) {
            if (confPay) {
                readCxacaixFile();
                // MOVE HIGH-VALUES TO TRAN-ID
                byte[] high = new byte[16];
                Arrays.fill(high, (byte) 0xFF);
                tran.putAlpha(0, 16, high);
                startbrTransactFile();
                readprevTransactFile();
                endbrTransactFile();
                wsTranIdNum.moveFromAlpha(0, 16, 0, false, tran.get(0, 16));
                BigDecimal num = wsTranIdNum.getZoned(0, 16, 0, false).add(BigDecimal.ONE);
                wsTranIdNum.putZoned(0, 16, 0, false, num);
                // INITIALIZE TRAN-RECORD (FILLER untouched)
                byte[] filler = tran.get(330, 20);
                initTran();
                tran.putAlpha(330, 20, filler);
                tran.putAlpha(0, 16, wsTranIdNum.get(0, 16));
                tran.putAlpha(16, 2, "02");
                tran.putZoned(18, 4, 0, false, BigDecimal.valueOf(2));
                tran.putAlpha(22, 10, "POS TERM");
                tran.putAlpha(32, 100, "BILL PAYMENT - ONLINE");
                tran.putZoned(132, 11, 2, true, acct.getZoned(12, 12, 2, true));
                tran.putAlpha(262, 16, xref.get(0, 16));
                tran.putZoned(143, 9, 0, false, BigDecimal.valueOf(999999999L));
                tran.putAlpha(152, 50, "BILL PAYMENT");
                tran.putAlpha(202, 50, "N/A");
                tran.putAlpha(252, 10, "N/A");
                getCurrentTimestamp();
                tran.putAlpha(278, 26, wsTimestamp);
                tran.putAlpha(304, 26, wsTimestamp);
                writeTransactFile();
                BigDecimal newBal = acct.getZoned(12, 12, 2, true)
                        .subtract(tran.getZoned(132, 11, 2, true));
                acct.putZoned(12, 12, 2, true, newBal);
                updateAcctdatFile();
            } else {
                wsMessage = ws("Confirm to make a bill payment...", 80);
                setL(CONFIRML, -1);
            }

            sendBillpayScreen();
        }
    }

    // PIC +9999999999.99 edited move
    private static String editBal(BigDecimal v) {
        String sign = v.signum() < 0 ? "-" : "+";
        String digits = v.abs().setScale(2, RoundingMode.DOWN).unscaledValue().toString();
        if (digits.length() > 12) digits = digits.substring(digits.length() - 12);
        digits = "0".repeat(12 - digits.length()) + digits;
        return sign + digits.substring(0, 10) + "." + digits.substring(10);
    }

    // COBOL: GET-CURRENT-TIMESTAMP
    private void getCurrentTimestamp() {
        LocalDateTime ldt;
        try {
            ldt = LocalDateTime.parse(cics.now().trim().replace(' ', 'T'));
        } catch (RuntimeException e) {
            ldt = LocalDateTime.now();
        }
        String date = String.format("%04d-%02d-%02d", ldt.getYear(), ldt.getMonthValue(),
                ldt.getDayOfMonth());
        String time = String.format("%02d:%02d:%02d", ldt.getHour(), ldt.getMinute(),
                ldt.getSecond());
        wsTimestamp = date + " " + time + "." + "000000";
    }

    // COBOL: RETURN-TO-PREV-SCREEN
    private void returnToPrevScreen() {
        String to = comm.getAlpha(CA_TO_PROGRAM, 8);
        if (spacesOrLow(to)) {
            comm.putAlpha(CA_TO_PROGRAM, 8, "COSGN00C");
        }
        comm.putAlpha(CA_FROM_TRANID, 4, WS_TRANID);
        comm.putAlpha(CA_FROM_PROGRAM, 8, WS_PGMNAME);
        comm.putAlpha(CA_PGM_CONTEXT, 1, "0");
        String prog = comm.getAlpha(CA_TO_PROGRAM, 8).trim();
        cics.xctl(prog, comm.copyOut());
        done = true;
    }

    // COBOL: SEND-BILLPAY-SCREEN
    private void sendBillpayScreen() {
        populateHeaderInfo();
        map.putAlpha(ERRMSG_D, ERRMSG_N, wsMessage);

        Map<String, String> f = new HashMap<>();
        f.put("TRNNAME", map.getAlpha(TRNNAME_D, TRNNAME_N));
        f.put("TITLE01", map.getAlpha(TITLE01_D, TITLE01_N));
        f.put("CURDATE", map.getAlpha(CURDATE_D, CURDATE_N));
        f.put("PGMNAME", map.getAlpha(PGMNAME_D, PGMNAME_N));
        f.put("TITLE02", map.getAlpha(TITLE02_D, TITLE02_N));
        f.put("CURTIME", map.getAlpha(CURTIME_D, CURTIME_N));
        f.put("ACTIDIN", map.getAlpha(ACTIDIN_D, ACTIDIN_N));
        f.put("CURBAL", map.getAlpha(CURBAL_D, CURBAL_N));
        f.put("CONFIRM", map.getAlpha(CONFIRM_D, CONFIRM_N));
        f.put("ERRMSG", map.getAlpha(ERRMSG_D, ERRMSG_N));
        byte color = map.bytes()[ERRMSGC];
        if (color != 0) {
            f.put("ERRMSGC", String.valueOf((char) (color & 0xFF)));
        }
        cics.sendMap("COBIL0A", "COBIL00", f, true);
    }

    // COBOL: RECEIVE-BILLPAY-SCREEN
    private void receiveBillpayScreen() {
        Map<String, String> m = cics.receiveMap("COBIL0A", "COBIL00");
        wsRespCd = 0;
        wsReasCd = 0;
        if (m == null) {
            wsRespCd = CicsContext.MAPFAIL;
            return;
        }
        String[] names = {"TRNNAME", "TITLE01", "CURDATE", "PGMNAME", "TITLE02",
                "CURTIME", "ACTIDIN", "CURBAL", "CONFIRM", "ERRMSG"};
        int[] offs = {TRNNAME_D, TITLE01_D, CURDATE_D, PGMNAME_D, TITLE02_D,
                CURTIME_D, ACTIDIN_D, CURBAL_D, CONFIRM_D, ERRMSG_D};
        int[] lens = {TRNNAME_N, TITLE01_N, CURDATE_N, PGMNAME_N, TITLE02_N,
                CURTIME_N, ACTIDIN_N, CURBAL_N, CONFIRM_N, ERRMSG_N};
        for (int i = 0; i < names.length; i++) {
            String v = m.get(names[i]);
            if (v != null) {
                map.putAlpha(offs[i], lens[i], v);
            }
        }
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo() {
        LocalDateTime now = LocalDateTime.now();
        map.putAlpha(TITLE01_D, TITLE01_N, CCDA_TITLE01);
        map.putAlpha(TITLE02_D, TITLE02_N, CCDA_TITLE02);
        map.putAlpha(TRNNAME_D, TRNNAME_N, WS_TRANID);
        map.putAlpha(PGMNAME_D, PGMNAME_N, WS_PGMNAME);
        String yy = String.format("%04d", now.getYear()).substring(2, 4);
        String date = String.format("%02d/%02d/%s", now.getMonthValue(), now.getDayOfMonth(), yy);
        map.putAlpha(CURDATE_D, CURDATE_N, date);
        String time = String.format("%02d:%02d:%02d", now.getHour(), now.getMinute(),
                now.getSecond());
        map.putAlpha(CURTIME_D, CURTIME_N, time);
    }

    private void displayResp() {
        Display.line("RESP:", Display.binary(wsRespCd, 4, true),
                "REAS:", Display.binary(wsReasCd, 4, true));
    }

    // COBOL: READ-ACCTDAT-FILE
    private void readAcctdatFile() {
        byte[] key = acct.get(0, 11);
        wsRespCd = cics.read(WS_ACCTDAT_FILE, key, acct.bytes(), true);
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            // CONTINUE
        } else if (wsRespCd == CicsContext.NOTFND) {
            errFlg = true;
            wsMessage = ws("Account ID NOT found...", 80);
            setL(ACTIDINL, -1);
            sendBillpayScreen();
        } else {
            displayResp();
            errFlg = true;
            wsMessage = ws("Unable to lookup Account...", 80);
            setL(ACTIDINL, -1);
            sendBillpayScreen();
        }
    }

    // COBOL: UPDATE-ACCTDAT-FILE
    private void updateAcctdatFile() {
        wsRespCd = cics.rewrite(WS_ACCTDAT_FILE, acct.bytes());
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            // CONTINUE
        } else if (wsRespCd == CicsContext.NOTFND) {
            errFlg = true;
            wsMessage = ws("Account ID NOT found...", 80);
            setL(ACTIDINL, -1);
            sendBillpayScreen();
        } else {
            displayResp();
            errFlg = true;
            wsMessage = ws("Unable to Update Account...", 80);
            setL(ACTIDINL, -1);
            sendBillpayScreen();
        }
    }

    // COBOL: READ-CXACAIX-FILE
    private void readCxacaixFile() {
        byte[] key = xref.get(25, 11);
        wsRespCd = cics.read(WS_CXACAIX_FILE, key, xref.bytes(), false);
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            // CONTINUE
        } else if (wsRespCd == CicsContext.NOTFND) {
            errFlg = true;
            wsMessage = ws("Account ID NOT found...", 80);
            setL(ACTIDINL, -1);
            sendBillpayScreen();
        } else {
            displayResp();
            errFlg = true;
            wsMessage = ws("Unable to lookup XREF AIX file...", 80);
            setL(ACTIDINL, -1);
            sendBillpayScreen();
        }
    }

    // COBOL: STARTBR-TRANSACT-FILE
    private void startbrTransactFile() {
        byte[] key = tran.get(0, 16);
        wsRespCd = cics.startBrowse(WS_TRANSACT_FILE, key);
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            // CONTINUE
        } else if (wsRespCd == CicsContext.NOTFND) {
            errFlg = true;
            wsMessage = ws("Transaction ID NOT found...", 80);
            setL(ACTIDINL, -1);
            sendBillpayScreen();
        } else {
            displayResp();
            errFlg = true;
            wsMessage = ws("Unable to lookup Transaction...", 80);
            setL(ACTIDINL, -1);
            sendBillpayScreen();
        }
    }

    // COBOL: READPREV-TRANSACT-FILE
    private void readprevTransactFile() {
        byte[] key = tran.get(0, 16);
        wsRespCd = cics.readPrev(WS_TRANSACT_FILE, key, tran.bytes());
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            // CONTINUE
        } else if (wsRespCd == CicsContext.ENDFILE) {
            // MOVE ZEROS TO alphanumeric TRAN-ID -> '0' characters
            tran.putAlpha(0, 16, "0".repeat(16));
        } else {
            displayResp();
            errFlg = true;
            wsMessage = ws("Unable to lookup Transaction...", 80);
            setL(ACTIDINL, -1);
            sendBillpayScreen();
        }
    }

    // COBOL: ENDBR-TRANSACT-FILE
    private void endbrTransactFile() {
        cics.endBrowse(WS_TRANSACT_FILE);
    }

    // COBOL: WRITE-TRANSACT-FILE
    private void writeTransactFile() {
        byte[] key = tran.get(0, 16);
        wsRespCd = cics.write(WS_TRANSACT_FILE, key, tran.bytes());
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            initializeAllFields();
            wsMessage = " ".repeat(80);
            map.bytes()[ERRMSGC] = (byte) '4'; // DFHGREEN
            String tid = tran.getAlpha(0, 16);
            int sp = tid.indexOf(' ');
            if (sp >= 0) tid = tid.substring(0, sp);
            String msg = "Payment successful. " + " Your Transaction ID is " + tid + ".";
            wsMessage = ws(msg, 80);
            sendBillpayScreen();
        } else if (wsRespCd == CicsContext.DUPKEY || wsRespCd == CicsContext.DUPREC) {
            errFlg = true;
            wsMessage = ws("Tran ID already exist...", 80);
            setL(ACTIDINL, -1);
            sendBillpayScreen();
        } else {
            displayResp();
            errFlg = true;
            wsMessage = ws("Unable to Add Bill pay Transaction...", 80);
            setL(ACTIDINL, -1);
            sendBillpayScreen();
        }
    }

    // COBOL: CLEAR-CURRENT-SCREEN
    private void clearCurrentScreen() {
        initializeAllFields();
        sendBillpayScreen();
    }

    // COBOL: INITIALIZE-ALL-FIELDS
    private void initializeAllFields() {
        setL(ACTIDINL, -1);
        map.putAlpha(ACTIDIN_D, ACTIDIN_N, " ".repeat(ACTIDIN_N));
        map.putAlpha(CURBAL_D, CURBAL_N, " ".repeat(CURBAL_N));
        map.putAlpha(CONFIRM_D, CONFIRM_N, " ");
        wsMessage = " ".repeat(80);
    }
}
