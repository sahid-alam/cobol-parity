package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

public final class Cbstm03a implements CobolProgram {

    private static final class AbendException extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    // ---- file handles (STMT-FILE 80, HTML-FILE 100)
    private FixedWriter stmtFile;
    private FixedWriter htmlFile;

    // ---- COPY COSTM01 : TRNX-RECORD (350)
    private final CobRecord trnx = new CobRecord(350);
    // ---- COPY CVACT03Y : CARD-XREF-RECORD (50)
    private final CobRecord xref = new CobRecord(50);
    // ---- COPY CUSTREC : CUSTOMER-RECORD (500)
    private final CobRecord cust = new CobRecord(500);
    // ---- COPY CVACT01Y : ACCOUNT-RECORD (300)
    private final CobRecord acct = new CobRecord(300);

    // ---- COMP-VARIABLES
    private int crCnt = 0;
    private int trCnt = 0;
    private int crJmp = 0;
    private int trJmp = 0;
    // ---- COMP3-VARIABLES
    private BigDecimal wsTotalAmt = BigDecimal.ZERO.setScale(2);
    // ---- MISC-VARIABLES
    private String wsFlDd = "TRNXFILE";
    private BigDecimal wsTrnAmt = BigDecimal.ZERO.setScale(2);
    private String wsSaveCard = pad("", 16);
    private String endOfFile = "N";

    // ---- WS-M03B-AREA : DD(0,8) OPER(8,1) RC(9,2) KEY(11,25) KEY-LN(36,4) FLDT(40,1000)
    private final CobRecord m03b = new CobRecord(1040);

    // ---- STATEMENT-LINES variable fields
    private String stName = pad("", 75);
    private String stAdd1 = pad("", 50);
    private String stAdd2 = pad("", 50);
    private String stAdd3 = pad("", 80);
    private String stAcctId = pad("", 20);
    private String stCurrBal = editCurrBal(BigDecimal.ZERO);
    private String stFicoScore = pad("", 20);
    private String stTranId = pad("", 16);
    private String stTranDt = pad("", 49);
    private String stTranAmt = editZ(BigDecimal.ZERO);
    private String stTotalTramt = editZ(BigDecimal.ZERO);

    // ---- HTML-LINES
    private String htmlFixedLn = pad("", 100);
    private String l11Acct = pad("", 20);
    private String l23Name = pad("", 50);

    // ---- WS-TRNX-TABLE : 51 * (16 + 10 * 334)
    private static final int TRAN_SZ = 334;
    private static final int CARD_SZ = 16 + 10 * TRAN_SZ;
    private final byte[] tbl = new byte[51 * CARD_SZ];
    // ---- WS-TRN-TBL-CNTR
    private final int[] trct = new int[52];

    public Cbstm03a() {
        Arrays.fill(tbl, (byte) ' ');
        trnx.fill((byte) ' ');
        xref.fill((byte) ' ');
        cust.fill((byte) ' ');
        acct.fill((byte) ' ');
        m03b.fill((byte) ' ');
    }

    public static void main(String[] a) {
        System.exit(new Cbstm03a().run(a));
    }

    @Override
    public int run(String[] args) {
        try {
            // Mainframe control block addressing (PSA/TCB/TIOT) has no JVM equivalent;
            // emulated with the DD names this program uses.
            Display.line("Running JCL : ", pad("", 8), " Step ", pad("", 8));
            Display.line("DD Names from TIOT: ");
            String[] dds = {"STMTFILE", "HTMLFILE", "TRNXFILE", "XREFFILE", "CUSTFILE", "ACCTFILE"};
            for (String dd : dds) {
                Display.line(": ", dd, " -- valid UCB");
            }
            Display.line(": ", pad("", 8), " -- null  UCB");

            try {
                stmtFile = new FixedWriter(Dd.path("STMTFILE"), 80);
                htmlFile = new FixedWriter(Dd.path("HTMLFILE"), 100);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            // INITIALIZE WS-TRNX-TABLE WS-TRN-TBL-CNTR
            Arrays.fill(tbl, (byte) ' ');
            Arrays.fill(trct, 0);

            p0000Start();
            return 0;
        } catch (AbendException e) {
            return 16;
        }
    }

    // COBOL: 0000-START
    private void p0000Start() {
        loop:
        while (true) {
            switch (wsFlDd) {
                case "TRNXFILE":
                    p8100TrnxfileOpen();
                    break;
                case "XREFFILE":
                    p8200XreffileOpen();
                    break;
                case "CUSTFILE":
                    p8300CustfileOpen();
                    break;
                case "ACCTFILE":
                    p8400AcctfileOpen();
                    p1000Mainline();
                    break loop;
                case "READTRNX":
                    p8500ReadtrnxRead();
                    break;
                default:
                    break loop; // GO TO 9999-GOBACK
            }
        }
        p9999Goback();
    }

    // COBOL: 1000-MAINLINE
    private void p1000Mainline() {
        while (!endOfFile.equals("Y")) {
            if (endOfFile.equals("N")) {
                p1000XreffileGetNext();
                if (endOfFile.equals("N")) {
                    p2000CustfileGet();
                    p3000AcctfileGet();
                    p5000CreateStatement();
                    crJmp = 1;
                    wsTotalAmt = BigDecimal.ZERO.setScale(2);
                    p4000TrnxfileGet();
                }
            }
        }
        p9100TrnxfileClose();
        p9200XreffileClose();
        p9300CustfileClose();
        p9400AcctfileClose();
        closeFiles();
    }

    // COBOL: 9999-GOBACK
    private void p9999Goback() {
        // GOBACK ends run()
    }

    // COBOL: 1000-XREFFILE-GET-NEXT
    private void p1000XreffileGetNext() {
        m03bDd("XREFFILE");
        m03bOper('R');
        m03bRc("00");
        m03bFldtSpaces();
        callM03b();
        String rc = m03bGetRc();
        switch (rc) {
            case "00":
                break;
            case "10":
                endOfFile = "Y";
                break;
            default:
                Display.line("ERROR READING XREFFILE");
                Display.line("RETURN CODE: ", rc);
                p9999AbendProgram();
        }
        moveFldt(xref);
    }

    // COBOL: 2000-CUSTFILE-GET
    private void p2000CustfileGet() {
        m03bDd("CUSTFILE");
        m03bOper('K');
        m03b.putAlpha(11, 25, pad(xref.getAlpha(16, 9), 25));
        m03b.putZoned(36, 4, 0, true, BigDecimal.ZERO);
        m03b.putZoned(36, 4, 0, true, BigDecimal.valueOf(9));
        m03bRc("00");
        m03bFldtSpaces();
        callM03b();
        String rc = m03bGetRc();
        if (!rc.equals("00")) {
            Display.line("ERROR READING CUSTFILE");
            Display.line("RETURN CODE: ", rc);
            p9999AbendProgram();
        }
        moveFldt(cust);
    }

    // COBOL: 3000-ACCTFILE-GET
    private void p3000AcctfileGet() {
        m03bDd("ACCTFILE");
        m03bOper('K');
        m03b.putAlpha(11, 25, pad(xref.getAlpha(25, 11), 25));
        m03b.putZoned(36, 4, 0, true, BigDecimal.ZERO);
        m03b.putZoned(36, 4, 0, true, BigDecimal.valueOf(11));
        m03bRc("00");
        m03bFldtSpaces();
        callM03b();
        String rc = m03bGetRc();
        if (!rc.equals("00")) {
            Display.line("ERROR READING ACCTFILE");
            Display.line("RETURN CODE: ", rc);
            p9999AbendProgram();
        }
        moveFldt(acct);
    }

    // COBOL: 4000-TRNXFILE-GET
    private void p4000TrnxfileGet() {
        String xrefCard = xref.getAlpha(0, 16);
        crJmp = 1;
        while (!(crJmp > crCnt || cardNum(crJmp).compareTo(xrefCard) > 0)) {
            if (xrefCard.equals(cardNum(crJmp))) {
                trnx.putAlpha(0, 16, cardNum(crJmp));
                trJmp = 1;
                while (!(trJmp > getTrct(crJmp))) {
                    int o = tranOff(crJmp, trJmp);
                    trnx.putAlpha(16, 16, tblGet(o, 16));
                    trnx.putAlpha(32, 318, tblGet(o + 16, 318));
                    p6000WriteTrans();
                    wsTotalAmt = trunc11(wsTotalAmt.add(trnx.getZoned(148, 11, 2, true)));
                    trJmp++;
                }
            }
            crJmp++;
        }
        wsTrnAmt = wsTotalAmt;
        stTotalTramt = editZ(wsTrnAmt);
        writeStmt(line12());
        writeStmt(line14a());
        writeStmt(line15());

        writeHtmlFixed("<tr>");
        writeHtmlFixed(HTML_L10);
        writeHtmlFixed("<h3>End of Statement</h3>");
        writeHtmlFixed("</td>");
        writeHtmlFixed("</tr>");
        writeHtmlFixed("</table>");
        writeHtmlFixed("</body>");
        writeHtmlFixed("</html>");
    }

    // COBOL: 5000-CREATE-STATEMENT
    private void p5000CreateStatement() {
        // INITIALIZE STATEMENT-LINES
        stName = pad("", 75);
        stAdd1 = pad("", 50);
        stAdd2 = pad("", 50);
        stAdd3 = pad("", 80);
        stAcctId = pad("", 20);
        stCurrBal = editCurrBal(BigDecimal.ZERO);
        stFicoScore = pad("", 20);
        stTranId = pad("", 16);
        stTranDt = pad("", 49);
        stTranAmt = editZ(BigDecimal.ZERO);
        stTotalTramt = editZ(BigDecimal.ZERO);

        writeStmt(line0());
        p5100WriteHtmlHeader();
        stName = stringInto(75,
                delim(cust.getAlpha(9, 25), " "), " ",
                delim(cust.getAlpha(34, 25), " "), " ",
                delim(cust.getAlpha(59, 25), " "), " ");
        stAdd1 = pad(cust.getAlpha(84, 50), 50);
        stAdd2 = pad(cust.getAlpha(134, 50), 50);
        stAdd3 = stringInto(80,
                delim(cust.getAlpha(184, 50), " "), " ",
                delim(cust.getAlpha(234, 2), " "), " ",
                delim(cust.getAlpha(236, 3), " "), " ",
                delim(cust.getAlpha(239, 10), " "), " ");

        stAcctId = pad(acct.getAlpha(0, 11), 20);
        stCurrBal = editCurrBal(acct.getZoned(12, 12, 2, true));
        stFicoScore = pad(cust.getAlpha(329, 3), 20);
        p5200WriteHtmlNmadbs();

        writeStmt(line1());
        writeStmt(line2());
        writeStmt(line3());
        writeStmt(line4());
        writeStmt(line5());
        writeStmt(line6());
        writeStmt(line5());
        writeStmt(line7());
        writeStmt(line8());
        writeStmt(line9());
        writeStmt(line10());
        writeStmt(line11());
        writeStmt(line12());
        writeStmt(line13());
        writeStmt(line12());
    }

    // COBOL: 5100-WRITE-HTML-HEADER
    private void p5100WriteHtmlHeader() {
        writeHtmlFixed("<!DOCTYPE html>");
        writeHtmlFixed("<html lang=\"en\">");
        writeHtmlFixed("<head>");
        writeHtmlFixed("<meta charset=\"utf-8\">");
        writeHtmlFixed("<title>HTML Table Layout</title>");
        writeHtmlFixed("</head>");
        writeHtmlFixed("<body style=\"margin:0px;\">");
        writeHtmlFixed("<table  align=\"center\" frame=\"box\" style=\"width:70%; font:12px Segoe UI,sans-serif;\">");
        writeHtmlFixed("<tr>");
        writeHtmlFixed(HTML_L10);

        l11Acct = pad(acct.getAlpha(0, 11), 20);
        writeHtml(pad("<h3>Statement for Account Number: " + l11Acct + "</h3>", 100));
        writeHtmlFixed("</td>");
        writeHtmlFixed("</tr>");
        writeHtmlFixed("<tr>");
        writeHtmlFixed(HTML_L15);
        writeHtmlFixed("<p style=\"font-size:16px\">Bank of XYZ</p>");
        writeHtmlFixed("<p>410 Terry Ave N</p>");
        writeHtmlFixed("<p>Seattle WA 99999</p>");
        writeHtmlFixed("</td>");
        writeHtmlFixed("</tr>");
        writeHtmlFixed("<tr>");
        writeHtmlFixed(HTML_L22_35);
    }

    // COBOL: 5100-EXIT
    private void p5100Exit() {
        // EXIT
    }

    // COBOL: 5200-WRITE-HTML-NMADBS
    private void p5200WriteHtmlNmadbs() {
        l23Name = pad(stName, 50);
        writeHtml(stringInto(100,
                "<p style=\"font-size:16px\">",
                delim(l23Name, "  "), "  ",
                "</p>"));
        writeHtml(stringInto(100, "<p>", delim(stAdd1, "  "), "  ", "</p>"));
        writeHtml(stringInto(100, "<p>", delim(stAdd2, "  "), "  ", "</p>"));
        writeHtml(stringInto(100, "<p>", delim(stAdd3, "  "), "  ", "</p>"));

        writeHtmlFixed("</td>");
        writeHtmlFixed("</tr>");
        writeHtmlFixed("<tr>");
        writeHtmlFixed(HTML_L30_42);
        writeHtmlFixed("<p style=\"font-size:16px\">Basic Details</p>");
        writeHtmlFixed("</td>");
        writeHtmlFixed("</tr>");
        writeHtmlFixed("<tr>");
        writeHtmlFixed(HTML_L22_35);

        writeHtml(stringInto(100, "<p>Account ID         : ", stAcctId, "</p>"));
        writeHtml(stringInto(100, "<p>Current Balance    : ", stCurrBal, "</p>"));
        writeHtml(stringInto(100, "<p>FICO Score         : ", stFicoScore, "</p>"));
        writeHtmlFixed("</td>");
        writeHtmlFixed("</tr>");
        writeHtmlFixed("<tr>");
        writeHtmlFixed(HTML_L30_42);
        writeHtmlFixed("<p style=\"font-size:16px\">Transaction Summary</p>");
        writeHtmlFixed("</td>");
        writeHtmlFixed("</tr>");
        writeHtmlFixed("<tr>");
        writeHtmlFixed("<td style=\"width:25%; padding:0px 5px; background-color:#33FF5E; text-align:left;\">");
        writeHtmlFixed("<p style=\"font-size:16px\">Tran ID</p>");
        writeHtmlFixed("</td>");
        writeHtmlFixed("<td style=\"width:55%; padding:0px 5px; background-color:#33FF5E; text-align:left;\">");
        writeHtmlFixed("<p style=\"font-size:16px\">Tran Details</p>");
        writeHtmlFixed("</td>");
        writeHtmlFixed("<td style=\"width:20%; padding:0px 5px; background-color:#33FF5E; text-align:right;\">");
        writeHtmlFixed("<p style=\"font-size:16px\">Amount</p>");
        writeHtmlFixed("</td>");
        writeHtmlFixed("</tr>");
    }

    // COBOL: 5200-EXIT
    private void p5200Exit() {
        // EXIT
    }

    // COBOL: 6000-WRITE-TRANS
    private void p6000WriteTrans() {
        stTranId = pad(trnx.getAlpha(16, 16), 16);
        stTranDt = pad(trnx.getAlpha(48, 100), 49);
        stTranAmt = editZ(trnx.getZoned(148, 11, 2, true));
        writeStmt(line14());

        writeHtmlFixed("<tr>");

        writeHtmlFixed("<td style=\"width:25%; padding:0px 5px; background-color:#f2f2f2; text-align:left;\">");
        writeHtml(stringInto(100, "<p>", stTranId, "</p>"));
        writeHtmlFixed("</td>");

        writeHtmlFixed("<td style=\"width:55%; padding:0px 5px; background-color:#f2f2f2; text-align:left;\">");
        writeHtml(stringInto(100, "<p>", stTranDt, "</p>"));
        writeHtmlFixed("</td>");

        writeHtmlFixed("<td style=\"width:20%; padding:0px 5px; background-color:#f2f2f2; text-align:right;\">");
        writeHtml(stringInto(100, "<p>", stTranAmt, "</p>"));
        writeHtmlFixed("</td>");

        writeHtmlFixed("</tr>");
    }

    // COBOL: 8100-FILE-OPEN
    private void p8100FileOpen() {
        p8100TrnxfileOpen();
    }

    // COBOL: 8100-TRNXFILE-OPEN
    private void p8100TrnxfileOpen() {
        m03bDd("TRNXFILE");
        m03bOper('O');
        m03bRc("00");
        callM03b();
        String rc = m03bGetRc();
        if (!(rc.equals("00") || rc.equals("04"))) {
            Display.line("ERROR OPENING TRNXFILE");
            Display.line("RETURN CODE: ", rc);
            p9999AbendProgram();
        }

        m03bOper('R');
        m03bFldtSpaces();
        callM03b();
        rc = m03bGetRc();
        if (!(rc.equals("00") || rc.equals("04"))) {
            Display.line("ERROR READING TRNXFILE");
            Display.line("RETURN CODE: ", rc);
            p9999AbendProgram();
        }

        moveFldt(trnx);
        wsSaveCard = pad(trnx.getAlpha(0, 16), 16);
        crCnt = 1;
        trCnt = 0;
        wsFlDd = "READTRNX";
        // GO TO 0000-START
    }

    // COBOL: 8200-XREFFILE-OPEN
    private void p8200XreffileOpen() {
        m03bDd("XREFFILE");
        m03bOper('O');
        m03bRc("00");
        callM03b();
        String rc = m03bGetRc();
        if (!(rc.equals("00") || rc.equals("04"))) {
            Display.line("ERROR OPENING XREFFILE");
            Display.line("RETURN CODE: ", rc);
            p9999AbendProgram();
        }
        wsFlDd = "CUSTFILE";
    }

    // COBOL: 8300-CUSTFILE-OPEN
    private void p8300CustfileOpen() {
        m03bDd("CUSTFILE");
        m03bOper('O');
        m03bRc("00");
        callM03b();
        String rc = m03bGetRc();
        if (!(rc.equals("00") || rc.equals("04"))) {
            Display.line("ERROR OPENING CUSTFILE");
            Display.line("RETURN CODE: ", rc);
            p9999AbendProgram();
        }
        wsFlDd = "ACCTFILE";
    }

    // COBOL: 8400-ACCTFILE-OPEN
    private void p8400AcctfileOpen() {
        m03bDd("ACCTFILE");
        m03bOper('O');
        m03bRc("00");
        callM03b();
        String rc = m03bGetRc();
        if (!(rc.equals("00") || rc.equals("04"))) {
            Display.line("ERROR OPENING ACCTFILE");
            Display.line("RETURN CODE: ", rc);
            p9999AbendProgram();
        }
        // GO TO 1000-MAINLINE
    }

    // COBOL: 8500-READTRNX-READ
    private void p8500ReadtrnxRead() {
        while (true) {
            String card = pad(trnx.getAlpha(0, 16), 16);
            if (wsSaveCard.equals(card)) {
                trCnt = trCnt + 1;
            } else {
                setTrct(crCnt, trCnt);
                crCnt = crCnt + 1;
                trCnt = 1;
            }

            tblPut((crCnt - 1) * CARD_SZ, 16, card);
            int o = tranOff(crCnt, trCnt);
            tblPut(o, 16, trnx.getAlpha(16, 16));
            tblPut(o + 16, 318, trnx.getAlpha(32, 318));
            wsSaveCard = card;

            m03bDd("TRNXFILE");
            m03bOper('R');
            m03bFldtSpaces();
            callM03b();

            String rc = m03bGetRc();
            if (rc.equals("00")) {
                moveFldt(trnx);
                continue; // GO TO 8500-READTRNX-READ
            } else if (rc.equals("10")) {
                break; // GO TO 8599-EXIT
            } else {
                Display.line("ERROR READING TRNXFILE");
                Display.line("RETURN CODE: ", rc);
                p9999AbendProgram();
            }
        }
        p8599Exit();
    }

    // COBOL: 8599-EXIT
    private void p8599Exit() {
        setTrct(crCnt, trCnt);
        wsFlDd = "XREFFILE";
        // GO TO 0000-START
    }

    // COBOL: 9100-TRNXFILE-CLOSE
    private void p9100TrnxfileClose() {
        closeFile("TRNXFILE");
    }

    // COBOL: 9200-XREFFILE-CLOSE
    private void p9200XreffileClose() {
        closeFile("XREFFILE");
    }

    // COBOL: 9300-CUSTFILE-CLOSE
    private void p9300CustfileClose() {
        closeFile("CUSTFILE");
    }

    // COBOL: 9400-ACCTFILE-CLOSE
    private void p9400AcctfileClose() {
        closeFile("ACCTFILE");
    }

    private void closeFile(String dd) {
        m03bDd(dd);
        m03bOper('C');
        m03bRc("00");
        callM03b();
        String rc = m03bGetRc();
        if (!(rc.equals("00") || rc.equals("04"))) {
            Display.line("ERROR CLOSING " + dd);
            Display.line("RETURN CODE: ", rc);
            p9999AbendProgram();
        }
    }

    // COBOL: 9999-ABEND-PROGRAM
    private void p9999AbendProgram() {
        Display.line("ABENDING PROGRAM");
        try {
            closeFiles();
        } catch (RuntimeException e) {
            // ignore close problems while abending
        }
        Abend.cee3abd(999);
        throw new AbendException();
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private void closeFiles() {
        try {
            if (stmtFile != null) {
                stmtFile.close();
                stmtFile = null;
            }
            if (htmlFile != null) {
                htmlFile.close();
                htmlFile = null;
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void callM03b() {
        Programs.call("CBSTM03B", m03b);
    }

    private void m03bDd(String dd) {
        m03b.putAlpha(0, 8, pad(dd, 8));
    }

    private void m03bOper(char c) {
        m03b.putAlpha(8, 1, String.valueOf(c));
    }

    private void m03bRc(String rc) {
        m03b.putAlpha(9, 2, pad(rc, 2));
    }

    private String m03bGetRc() {
        return m03b.getAlpha(9, 2);
    }

    private void m03bFldtSpaces() {
        m03b.putAlpha(40, 1000, pad("", 1000));
    }

    /** MOVE WS-M03B-FLDT TO target (truncating or space padding). */
    private void moveFldt(CobRecord target) {
        int n = target.length();
        String s = m03b.getAlpha(40, 1000);
        target.putAlpha(0, n, pad(s, n));
    }

    private String cardNum(int c) {
        if (c < 1 || c > 51) {
            return pad("", 16);
        }
        return tblGet((c - 1) * CARD_SZ, 16);
    }

    private int tranOff(int c, int t) {
        return (c - 1) * CARD_SZ + 16 + (t - 1) * TRAN_SZ;
    }

    private String tblGet(int off, int len) {
        if (off < 0 || off + len > tbl.length) {
            return pad("", len);
        }
        return new String(tbl, off, len, StandardCharsets.ISO_8859_1);
    }

    private void tblPut(int off, int len, String s) {
        if (off < 0 || off + len > tbl.length) {
            return;
        }
        byte[] b = pad(s, len).getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(b, 0, tbl, off, len);
    }

    private int getTrct(int c) {
        return (c >= 1 && c <= 51) ? trct[c] : 0;
    }

    private void setTrct(int c, int v) {
        if (c >= 1 && c <= 51) {
            trct[c] = v;
        }
    }

    private static String pad(String s, int n) {
        if (s.length() >= n) {
            return s.substring(0, n);
        }
        StringBuilder sb = new StringBuilder(n);
        sb.append(s);
        while (sb.length() < n) {
            sb.append(' ');
        }
        return sb.toString();
    }

    /** Portion of s before the first occurrence of d (whole s if absent). */
    private static String delim(String s, String d) {
        int i = s.indexOf(d);
        return i < 0 ? s : s.substring(0, i);
    }

    /** STRING ... INTO target (target previously spaces), truncated to len. */
    private static String stringInto(int len, String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            sb.append(p);
            if (sb.length() >= len) {
                break;
            }
        }
        return pad(sb.toString(), len);
    }

    /** ADD result truncated to S9(9)V99. */
    private static BigDecimal trunc11(BigDecimal v) {
        BigInteger u = v.setScale(2, RoundingMode.DOWN).unscaledValue();
        boolean neg = u.signum() < 0;
        BigInteger m = u.abs().mod(BigInteger.TEN.pow(11));
        if (neg) {
            m = m.negate();
        }
        return new BigDecimal(m, 2);
    }

    /** PIC 9(9).99- */
    private static String editCurrBal(BigDecimal v) {
        BigInteger u = v.setScale(2, RoundingMode.DOWN).unscaledValue();
        boolean neg = v.signum() < 0;
        String d = u.abs().mod(BigInteger.TEN.pow(11)).toString();
        d = "0".repeat(11 - d.length()) + d;
        return d.substring(0, 9) + "." + d.substring(9) + (neg ? "-" : " ");
    }

    /** PIC Z(9).99- */
    private static String editZ(BigDecimal v) {
        BigInteger u = v.setScale(2, RoundingMode.DOWN).unscaledValue();
        boolean neg = v.signum() < 0;
        String d = u.abs().mod(BigInteger.TEN.pow(11)).toString();
        d = "0".repeat(11 - d.length()) + d;
        char[] ip = d.substring(0, 9).toCharArray();
        for (int i = 0; i < ip.length; i++) {
            if (ip[i] == '0') {
                ip[i] = ' ';
            } else {
                break;
            }
        }
        return new String(ip) + "." + d.substring(9) + (neg ? "-" : " ");
    }

    private void writeStmt(String rec) {
        try {
            stmtFile.write(pad(rec, 80).getBytes(StandardCharsets.ISO_8859_1));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void writeHtml(String rec) {
        try {
            htmlFile.write(pad(rec, 100).getBytes(StandardCharsets.ISO_8859_1));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** SET HTML-Lxx TO TRUE then WRITE FD-HTMLFILE-REC FROM HTML-FIXED-LN. */
    private void writeHtmlFixed(String value) {
        htmlFixedLn = pad(value, 100);
        writeHtml(htmlFixedLn);
    }

    private static final String HTML_L10 =
            "<td colspan=\"3\" style=\"padding:0px 5px;background-color:#1d1d96b3;\">";
    private static final String HTML_L15 =
            "<td colspan=\"3\" style=\"padding:0px 5px;background-color:#FFAF33;\">";
    private static final String HTML_L22_35 =
            "<td colspan=\"3\" style=\"padding:0px 5px;background-color:#f2f2f2;\">";
    private static final String HTML_L30_42 =
            "<td colspan=\"3\" style=\"padding:0px 5px;background-color:#33FFD1; text-align:center;\">";

    // ---- statement line builders (each 80 bytes)
    private static String line0() {
        return "*".repeat(31) + pad("START OF STATEMENT", 18) + "*".repeat(31);
    }

    private String line1() {
        return pad(stName, 75) + pad("", 5);
    }

    private String line2() {
        return pad(stAdd1, 50) + pad("", 30);
    }

    private String line3() {
        return pad(stAdd2, 50) + pad("", 30);
    }

    private String line4() {
        return pad(stAdd3, 80);
    }

    private static String line5() {
        return "-".repeat(80);
    }

    private static String line6() {
        return pad("", 33) + pad("Basic Details", 14) + pad("", 33);
    }

    private String line7() {
        return pad("Account ID         :", 20) + pad(stAcctId, 20) + pad("", 40);
    }

    private String line8() {
        return pad("Current Balance    :", 20) + stCurrBal + pad("", 7) + pad("", 40);
    }

    private String line9() {
        return pad("FICO Score         :", 20) + pad(stFicoScore, 20) + pad("", 40);
    }

    private static String line10() {
        return "-".repeat(80);
    }

    private static String line11() {
        return pad("", 30) + pad("TRANSACTION SUMMARY ", 20) + pad("", 30);
    }

    private static String line12() {
        return "-".repeat(80);
    }

    private static String line13() {
        return pad("Tran ID         ", 16) + pad("Tran Details    ", 51) + pad("  Tran Amount", 13);
    }

    private String line14() {
        return pad(stTranId, 16) + " " + pad(stTranDt, 49) + "$" + stTranAmt;
    }

    private String line14a() {
        return pad("Total EXP:", 10) + pad("", 56) + "$" + stTotalTramt;
    }

    private static String line15() {
        return "*".repeat(32) + pad("END OF STATEMENT", 16) + "*".repeat(32);
    }
}
