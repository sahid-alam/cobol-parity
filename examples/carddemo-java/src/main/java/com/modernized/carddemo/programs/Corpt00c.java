package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Corpt00c implements CobolProgram {

    /** Thrown to model the end of the CICS task (RETURN / XCTL never come back). */
    private static final class EndTask extends RuntimeException {
        private static final long serialVersionUID = 1L;
        EndTask() { super(null, null, false, false); }
    }

    // CARDDEMO-COMMAREA offsets
    private static final int CA_LEN = 160;
    private static final int O_FROM_TRANID = 0;
    private static final int O_FROM_PROGRAM = 4;
    private static final int O_TO_PROGRAM = 16;
    private static final int O_PGM_CONTEXT = 33;

    private static final String TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String TITLE02 = "              CardDemo                  ";
    private static final String MSG_INVALID_KEY =
        "Invalid key pressed. Please see below...         ";
    private static final String DFHGREEN = String.valueOf((char) 0xF4);

    private static final String[][] FIELDS = {
        {"MONTHLY", "1"}, {"YEARLY", "1"}, {"CUSTOM", "1"},
        {"SDTMM", "2"}, {"SDTDD", "2"}, {"SDTYYYY", "4"},
        {"EDTMM", "2"}, {"EDTDD", "2"}, {"EDTYYYY", "4"},
        {"CONFIRM", "1"}
    };

    // WORKING-STORAGE
    private static final String WS_PGMNAME = "CORPT00C";
    private static final String WS_TRANID = "CR00";
    private static final String WS_DATE_FORMAT = "YYYY-MM-DD";

    private CicsContext cics;
    private final CobRecord commarea = new CobRecord(CA_LEN);
    private String wsMessage = " ".repeat(80);
    private boolean errFlg;
    private boolean sendErase;
    private boolean endLoop;
    private String wsReportName = " ".repeat(10);
    private String wsStartDate = " ".repeat(10);
    private String wsEndDate = " ".repeat(10);
    private String parmStart1 = " ".repeat(10);
    private String parmStart2 = " ".repeat(10);
    private String parmEnd1 = " ".repeat(10);
    private String parmEnd2 = " ".repeat(10);
    private String errMsgColor = null;
    private int curYear;
    private int curMonth;
    private int curDay;
    private int curHour;
    private int curMinute;
    private int curSecond;

    /** Map fields (I/O share storage); null = LOW-VALUES / not set. */
    private final Map<String, String> screen = new HashMap<>();

    public Corpt00c() {
    }

    // ---------------------------------------------------------------- helpers

    private static String pad(String s, int len) {
        if (s == null) s = "";
        if (s.length() >= len) return s.substring(0, len);
        return s + " ".repeat(len - s.length());
    }

    private static int width(String name) {
        for (String[] f : FIELDS) {
            if (f[0].equals(name)) return Integer.parseInt(f[1]);
        }
        return 0;
    }

    private String in(String name) {
        String v = screen.get(name);
        if (v == null) return " ".repeat(width(name));
        return v;
    }

    private boolean blankOrLow(String name) {
        String v = in(name);
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c != ' ' && c != 0) return false;
        }
        return true;
    }

    private static String upToSpace(String s) {
        int i = s.indexOf(' ');
        return i < 0 ? s : s.substring(0, i);
    }

    private static String stringInto(String old, String text) {
        String base = pad(old, 80);
        if (text.length() >= 80) return text.substring(0, 80);
        return text + base.substring(text.length());
    }

    private static BigDecimal numval(String s) {
        String t = s.replace('\0', ' ').trim().replace(",", "").replace("$", "");
        if (t.isEmpty()) return BigDecimal.ZERO;
        try {
            return new BigDecimal(t);
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private static String digits(BigDecimal v, int n) {
        BigInteger m = v.abs().toBigInteger().mod(BigInteger.TEN.pow(n));
        String t = m.toString();
        return "0".repeat(n - t.length()) + t;
    }

    private static boolean isNumeric(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private String toProgram() {
        return commarea.getAlpha(O_TO_PROGRAM, 8);
    }

    private boolean pgmReenter() {
        return commarea.getAlpha(O_PGM_CONTEXT, 1).equals("1");
    }

    private void loadCurrentDate() {
        LocalDateTime n = LocalDateTime.now();
        curYear = n.getYear();
        curMonth = n.getMonthValue();
        curDay = n.getDayOfMonth();
        curHour = n.getHour();
        curMinute = n.getMinute();
        curSecond = n.getSecond();
    }

    private static String two(int v) {
        return digits(BigDecimal.valueOf(v), 2);
    }

    private static String four(int v) {
        return digits(BigDecimal.valueOf(v), 4);
    }

    // ------------------------------------------------------------------ main

    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        try {
            mainPara();
        } catch (EndTask e) {
            // task ended via RETURN / XCTL
        }
    }

    // COBOL: MAIN-PARA
    private void mainPara() {
        errFlg = false;
        sendErase = true;

        wsMessage = " ".repeat(80);

        commarea.fill((byte) ' ');

        if (cics.eibcalen() == 0) {
            commarea.putAlpha(O_TO_PROGRAM, 8, "COSGN00C");
            returnToPrevScreen();
        } else {
            byte[] ca = cics.commarea();
            int n = Math.min(cics.eibcalen(), ca == null ? 0 : ca.length);
            byte[] tmp = new byte[CA_LEN];
            java.util.Arrays.fill(tmp, (byte) ' ');
            System.arraycopy(ca == null ? new byte[0] : ca, 0, tmp, 0, Math.min(n, CA_LEN));
            commarea.copyFrom(tmp);
            if (!pgmReenter()) {
                commarea.putAlpha(O_PGM_CONTEXT, 1, "1");
                screen.clear();
                sendTrnrptScreen();
            } else {
                receiveTrnrptScreen();
                String aid = cics.eibaid();
                if ("ENTER".equals(aid)) {
                    processEnterKey();
                } else if ("PF3".equals(aid)) {
                    commarea.putAlpha(O_TO_PROGRAM, 8, "COMEN01C");
                    returnToPrevScreen();
                } else {
                    errFlg = true;
                    wsMessage = pad(MSG_INVALID_KEY, 80);
                    sendTrnrptScreen();
                }
            }
        }

        cics.returnTo(WS_TRANID, commarea.copyOut());
        throw new EndTask();
    }

    // COBOL: PROCESS-ENTER-KEY
    private void processEnterKey() {
        Display.line("PROCESS ENTER KEY");

        if (!blankOrLow("MONTHLY")) {
            wsReportName = pad("Monthly", 10);
            loadCurrentDate();

            wsStartDate = four(curYear) + "-" + two(curMonth) + "-" + "01";
            parmStart1 = wsStartDate;
            parmStart2 = wsStartDate;

            int y = curYear;
            int m = curMonth + 1;
            if (m > 12) {
                y = y + 1;
                m = 1;
            }
            LocalDate last = LocalDate.of(y, m, 1).minusDays(1);
            wsEndDate = four(last.getYear()) + "-" + two(last.getMonthValue()) + "-"
                + two(last.getDayOfMonth());
            parmEnd1 = wsEndDate;
            parmEnd2 = wsEndDate;

            submitJobToIntrdr();
        } else if (!blankOrLow("YEARLY")) {
            wsReportName = pad("Yearly", 10);
            loadCurrentDate();

            wsStartDate = four(curYear) + "-01-01";
            parmStart1 = wsStartDate;
            parmStart2 = wsStartDate;

            wsEndDate = four(curYear) + "-12-31";
            parmEnd1 = wsEndDate;
            parmEnd2 = wsEndDate;

            submitJobToIntrdr();
        } else if (!blankOrLow("CUSTOM")) {
            if (blankOrLow("SDTMM")) {
                failWith("Start Date - Month can NOT be empty...");
            } else if (blankOrLow("SDTDD")) {
                failWith("Start Date - Day can NOT be empty...");
            } else if (blankOrLow("SDTYYYY")) {
                failWith("Start Date - Year can NOT be empty...");
            } else if (blankOrLow("EDTMM")) {
                failWith("End Date - Month can NOT be empty...");
            } else if (blankOrLow("EDTDD")) {
                failWith("End Date - Day can NOT be empty...");
            } else if (blankOrLow("EDTYYYY")) {
                failWith("End Date - Year can NOT be empty...");
            }

            screen.put("SDTMM", digits(numval(in("SDTMM")), 2));
            screen.put("SDTDD", digits(numval(in("SDTDD")), 2));
            screen.put("SDTYYYY", digits(numval(in("SDTYYYY")), 4));
            screen.put("EDTMM", digits(numval(in("EDTMM")), 2));
            screen.put("EDTDD", digits(numval(in("EDTDD")), 2));
            screen.put("EDTYYYY", digits(numval(in("EDTYYYY")), 4));

            if (!isNumeric(in("SDTMM")) || in("SDTMM").compareTo("12") > 0) {
                failWith("Start Date - Not a valid Month...");
            }
            if (!isNumeric(in("SDTDD")) || in("SDTDD").compareTo("31") > 0) {
                failWith("Start Date - Not a valid Day...");
            }
            if (!isNumeric(in("SDTYYYY"))) {
                failWith("Start Date - Not a valid Year...");
            }
            if (!isNumeric(in("EDTMM")) || in("EDTMM").compareTo("12") > 0) {
                failWith("End Date - Not a valid Month...");
            }
            if (!isNumeric(in("EDTDD")) || in("EDTDD").compareTo("31") > 0) {
                failWith("End Date - Not a valid Day...");
            }
            if (!isNumeric(in("EDTYYYY"))) {
                failWith("End Date - Not a valid Year...");
            }

            wsStartDate = in("SDTYYYY") + "-" + in("SDTMM") + "-" + in("SDTDD");
            wsEndDate = in("EDTYYYY") + "-" + in("EDTMM") + "-" + in("EDTDD");

            if (!validDate(wsStartDate)) {
                failWith("Start Date - Not a valid date...");
            }
            if (!validDate(wsEndDate)) {
                failWith("End Date - Not a valid date...");
            }

            parmStart1 = wsStartDate;
            parmStart2 = wsStartDate;
            parmEnd1 = wsEndDate;
            parmEnd2 = wsEndDate;
            wsReportName = pad("Custom", 10);
            if (!errFlg) {
                submitJobToIntrdr();
            }
        } else {
            failWith("Select a report type to print report...");
        }

        if (!errFlg) {
            initializeAllFields();
            errMsgColor = DFHGREEN;
            wsMessage = stringInto(wsMessage,
                upToSpace(wsReportName) + " report submitted for printing ...");
            sendTrnrptScreen();
        }
    }

    /** MOVE msg TO WS-MESSAGE, MOVE 'Y' TO WS-ERR-FLG, PERFORM SEND-TRNRPT-SCREEN. */
    private void failWith(String msg) {
        wsMessage = pad(msg, 80);
        errFlg = true;
        sendTrnrptScreen();
    }

    /** CALL 'CSUTLDTC' and interpret the result; true when the date is acceptable. */
    private boolean validDate(String date) {
        CobRecord dt = new CobRecord(10);
        CobRecord fmt = new CobRecord(10);
        CobRecord res = new CobRecord(80);
        dt.fill((byte) ' ');
        fmt.fill((byte) ' ');
        res.fill((byte) ' ');
        dt.putAlpha(0, 10, date);
        fmt.putAlpha(0, 10, WS_DATE_FORMAT);
        Programs.call("CSUTLDTC", dt, fmt, res);
        String sev = res.getAlpha(0, 4);
        String num = res.getAlpha(15, 4);
        if (sev.equals("0000")) {
            return true;
        }
        return num.equals("2513");
    }

    // COBOL: SUBMIT-JOB-TO-INTRDR
    private void submitJobToIntrdr() {
        if (blankOrLow("CONFIRM")) {
            wsMessage = stringInto(wsMessage,
                "Please confirm to print the " + upToSpace(wsReportName) + " report...");
            errFlg = true;
            sendTrnrptScreen();
        }

        if (!errFlg) {
            String cf = in("CONFIRM");
            if (cf.equals("Y") || cf.equals("y")) {
                // CONTINUE
            } else if (cf.equals("N") || cf.equals("n")) {
                initializeAllFields();
                errFlg = true;
                sendTrnrptScreen();
            } else {
                wsMessage = stringInto(wsMessage,
                    "\"" + upToSpace(cf) + "\" is not a valid value to confirm...");
                errFlg = true;
                sendTrnrptScreen();
            }

            endLoop = false;
            String[] jobLines = buildJobLines();

            for (int idx = 1; !(idx > 1000 || endLoop || errFlg); idx++) {
                String jcl = jobLines[idx - 1];
                if (jcl.startsWith("/*EOF") && jcl.substring(5).isBlank()
                    || jcl.isBlank() || jcl.indexOf('\0') == 0 && jcl.replace('\0', ' ').isBlank()) {
                    endLoop = true;
                }
                wirteJobsubTdq(jcl);
            }
        }
    }

    private String[] buildJobLines() {
        String[] l = new String[1000];
        java.util.Arrays.fill(l, " ".repeat(80));
        int i = 0;
        l[i++] = pad("//TRNRPT00 JOB 'TRAN REPORT',CLASS=A,MSGCLASS=0,", 80);
        l[i++] = pad("// NOTIFY=&SYSUID", 80);
        l[i++] = pad("//*", 80);
        l[i++] = pad("//JOBLIB JCLLIB ORDER=('AWS.M2.CARDDEMO.PROC')", 80);
        l[i++] = pad("//*", 80);
        l[i++] = pad("//STEP10 EXEC PROC=TRANREPT", 80);
        l[i++] = pad("//*", 80);
        l[i++] = pad("//STEP05R.SYMNAMES DD *", 80);
        l[i++] = pad("TRAN-CARD-NUM,263,16,ZD", 80);
        l[i++] = pad("TRAN-PROC-DT,305,10,CH", 80);
        l[i++] = pad("PARM-START-DATE,C'" + pad(parmStart1, 10) + "'", 80);
        l[i++] = pad("PARM-END-DATE,C'" + pad(parmEnd1, 10) + "'", 80);
        l[i++] = pad("/*", 80);
        l[i++] = pad("//STEP10R.DATEPARM DD *", 80);
        l[i++] = pad(pad(parmStart2, 10) + " " + pad(parmEnd2, 10), 80);
        l[i++] = pad("/*", 80);
        l[i++] = pad("/*EOF", 80);
        return l;
    }

    // COBOL: WIRTE-JOBSUB-TDQ
    private void wirteJobsubTdq(String jclRecord) {
        int respCd = 0;
        int reasCd = 0;
        try {
            byte[] rec = (pad(jclRecord, 80) + "\n").getBytes(StandardCharsets.ISO_8859_1);
            Files.write(Dd.path("JOBS"), rec,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException e) {
            respCd = 2;
            reasCd = 0;
        }

        if (respCd == CicsContext.NORMAL) {
            // CONTINUE
        } else {
            Display.line("RESP:", Display.binary(respCd, 4, true),
                "REAS:", Display.binary(reasCd, 4, true));
            errFlg = true;
            wsMessage = pad("Unable to Write TDQ (JOBS)...", 80);
            sendTrnrptScreen();
        }
    }

    // COBOL: RETURN-TO-PREV-SCREEN
    private void returnToPrevScreen() {
        String tp = toProgram();
        boolean blank = true;
        for (int i = 0; i < tp.length(); i++) {
            char c = tp.charAt(i);
            if (c != ' ' && c != 0) {
                blank = false;
                break;
            }
        }
        if (blank) {
            commarea.putAlpha(O_TO_PROGRAM, 8, "COSGN00C");
        }
        commarea.putAlpha(O_FROM_TRANID, 4, WS_TRANID);
        commarea.putAlpha(O_FROM_PROGRAM, 8, WS_PGMNAME);
        commarea.putAlpha(O_PGM_CONTEXT, 1, "0");
        cics.xctl(toProgram().trim(), commarea.copyOut());
        throw new EndTask();
    }

    // COBOL: SEND-TRNRPT-SCREEN
    private void sendTrnrptScreen() {
        Map<String, String> out = new LinkedHashMap<>();
        populateHeaderInfo(out);

        for (String[] f : FIELDS) {
            String v = screen.get(f[0]);
            if (v != null) {
                out.put(f[0], v);
            }
        }
        out.put("ERRMSG", pad(wsMessage, 78));
        if (errMsgColor != null) {
            out.put("ERRMSGC", errMsgColor);
        }

        cics.sendMap("CORPT0A", "CORPT00", out, sendErase);

        returnToCics();
    }

    // COBOL: RETURN-TO-CICS
    private void returnToCics() {
        cics.returnTo(WS_TRANID, commarea.copyOut());
        throw new EndTask();
    }

    // COBOL: RECEIVE-TRNRPT-SCREEN
    private void receiveTrnrptScreen() {
        Map<String, String> m = cics.receiveMap("CORPT0A", "CORPT00");
        if (m == null) {
            return;
        }
        for (String[] f : FIELDS) {
            String v = m.get(f[0]);
            if (v != null) {
                screen.put(f[0], pad(v, Integer.parseInt(f[1])));
            }
        }
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo(Map<String, String> out) {
        loadCurrentDate();
        out.put("TITLE01", TITLE01);
        out.put("TITLE02", TITLE02);
        out.put("TRNNAME", WS_TRANID);
        out.put("PGMNAME", WS_PGMNAME);

        String yy = four(curYear).substring(2, 4);
        out.put("CURDATE", two(curMonth) + "/" + two(curDay) + "/" + yy);
        out.put("CURTIME", two(curHour) + ":" + two(curMinute) + ":" + two(curSecond));
    }

    // COBOL: INITIALIZE-ALL-FIELDS
    private void initializeAllFields() {
        for (String[] f : FIELDS) {
            screen.put(f[0], " ".repeat(Integer.parseInt(f[1])));
        }
        wsMessage = " ".repeat(80);
    }
}
