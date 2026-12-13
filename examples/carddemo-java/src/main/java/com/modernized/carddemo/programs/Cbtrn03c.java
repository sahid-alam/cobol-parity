package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public final class Cbtrn03c implements CobolProgram {

    /** Signals the end of the run unit (CEE3ABD / STOP RUN). */
    private static final class ProgramStop extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final int rc;
        ProgramStop(int rc) {
            super(null, null, false, false);
            this.rc = rc;
        }
    }

    // ---- FILE STATUS fields ----
    private String tranfileStatus = "00";
    private String cardxrefStatus = "00";
    private String trantypeStatus = "00";
    private String trancatgStatus = "00";
    private String tranreptStatus = "00";
    private String dateparmStatus = "00";

    // ---- files ----
    private List<byte[]> tranRecords;
    private int tranPos;
    private List<byte[]> dateRecords;
    private int datePos;
    private IndexedFile xrefFile;
    private IndexedFile trantypeFile;
    private IndexedFile trancatgFile;
    private FixedWriter reportWriter;

    // ---- records ----
    private final CobRecord tranRec = new CobRecord(350);       // TRAN-RECORD
    private final CobRecord xrefRec = new CobRecord(50);        // CARD-XREF-RECORD
    private final CobRecord tranTypeRec = new CobRecord(60);    // TRAN-TYPE-RECORD
    private final CobRecord tranCatRec = new CobRecord(60);     // TRAN-CAT-RECORD
    private final CobRecord dateParmRec = new CobRecord(21);    // WS-DATEPARM-RECORD

    private byte[] fdXrefCardNum = new byte[16];
    private byte[] fdTranType = new byte[2];
    private byte[] fdTranCatKey = new byte[6];
    private byte[] fdReptRec = new byte[133];

    // ---- WS-REPORT-VARS ----
    private char wsFirstTime = 'Y';
    private long wsLineCounter = 0;
    private final long wsPageSize = 20;
    private BigDecimal wsPageTotal = BigDecimal.ZERO;
    private BigDecimal wsAccountTotal = BigDecimal.ZERO;
    private BigDecimal wsGrandTotal = BigDecimal.ZERO;
    private String wsCurrCardNum = spaces(16);

    private String ioStatus = "00";
    private int applResult = 0;
    private char endOfFile = 'N';

    public Cbtrn03c() {
        Arrays.fill(tranRec.bytes(), (byte) ' ');
        tranRec.putZoned(18, 4, 0, false, BigDecimal.ZERO);
        tranRec.putZoned(132, 11, 2, true, BigDecimal.ZERO);
        tranRec.putZoned(143, 9, 0, false, BigDecimal.ZERO);
        xrefRec.fill((byte) ' ');
        tranTypeRec.fill((byte) ' ');
        tranCatRec.fill((byte) ' ');
        dateParmRec.fill((byte) ' ');
        Arrays.fill(fdXrefCardNum, (byte) ' ');
        Arrays.fill(fdTranType, (byte) ' ');
        Arrays.fill(fdTranCatKey, (byte) ' ');
        Arrays.fill(fdReptRec, (byte) ' ');
    }

    public static void main(String[] a) {
        System.exit(new Cbtrn03c().run(a));
    }

    @Override
    public int run(String[] args) {
        try {
            return mainLine();
        } catch (ProgramStop s) {
            closeQuietly();
            return s.rc;
        }
    }

    private void closeQuietly() {
        try {
            if (reportWriter != null) {
                reportWriter.close();
            }
        } catch (IOException e) {
            // ignore
        }
        reportWriter = null;
    }

    // COBOL: PROCEDURE DIVISION (main line)
    private int mainLine() {
        Display.line("START OF EXECUTION OF PROGRAM CBTRN03C");
        p0000TranfileOpen();
        p0100ReptfileOpen();
        p0200CardxrefOpen();
        p0300TrantypeOpen();
        p0400TrancatgOpen();
        p0500DateparmOpen();

        p0550DateparmRead();

        while (endOfFile != 'Y') {
            if (endOfFile == 'N') {
                p1000TranfileGetNext();
                String ts = Alpha.get(tranRec.bytes(), 304, 10);
                String start = Alpha.get(dateParmRec.bytes(), 0, 10);
                String end = Alpha.get(dateParmRec.bytes(), 11, 10);
                if (ts.compareTo(start) >= 0 && ts.compareTo(end) <= 0) {
                    // CONTINUE
                } else {
                    // NEXT SENTENCE: leaves the whole PERFORM (sentence ends after END-PERFORM)
                    break;
                }
                if (endOfFile == 'N') {
                    Display.line(Alpha.get(tranRec.bytes(), 0, 350));
                    String cardNum = Alpha.get(tranRec.bytes(), 262, 16);
                    if (!wsCurrCardNum.equals(cardNum)) {
                        if (wsFirstTime == 'N') {
                            p1120WriteAccountTotals();
                        }
                        wsCurrCardNum = cardNum;
                        fdXrefCardNum = tranRec.get(262, 16);
                        p1500ALookupXref();
                    }
                    fdTranType = tranRec.get(16, 2);
                    p1500BLookupTrantype();
                    fdTranCatKey = new byte[6];
                    System.arraycopy(tranRec.bytes(), 16, fdTranCatKey, 0, 2);
                    System.arraycopy(tranRec.bytes(), 18, fdTranCatKey, 2, 4);
                    p1500CLookupTrancatg();
                    p1100WriteTransactionReport();
                } else {
                    BigDecimal amt = tranAmt();
                    Display.line("TRAN-AMT ", Display.zoned(tranRec.bytes(), 132, 11, true));
                    Display.line("WS-PAGE-TOTAL", zonedText(wsPageTotal));
                    wsPageTotal = fit(wsPageTotal.add(amt));
                    wsAccountTotal = fit(wsAccountTotal.add(amt));
                    p1110WritePageTotals();
                    p1110WriteGrandTotals();
                }
            }
        }

        p9000TranfileClose();
        p9100ReptfileClose();
        p9200CardxrefClose();
        p9300TrantypeClose();
        p9400TrancatgClose();
        p9500DateparmClose();

        Display.line("END OF EXECUTION OF PROGRAM CBTRN03C");
        return 0;
    }

    // COBOL: 0550-DATEPARM-READ
    private void p0550DateparmRead() {
        if (dateRecords != null && datePos < dateRecords.size()) {
            byte[] r = dateRecords.get(datePos++);
            System.arraycopy(r, 0, dateParmRec.bytes(), 0, Math.min(21, r.length));
            if (r.length < 21) {
                Arrays.fill(dateParmRec.bytes(), r.length, 21, (byte) ' ');
            }
            dateparmStatus = "00";
        } else {
            dateparmStatus = "10";
        }
        switch (dateparmStatus) {
            case "00" -> applResult = 0;
            case "10" -> applResult = 16;
            default -> applResult = 12;
        }
        if (applResult == 0) {
            Display.line("Reporting from ", Alpha.get(dateParmRec.bytes(), 0, 10),
                    " to ", Alpha.get(dateParmRec.bytes(), 11, 10));
        } else {
            if (applResult == 16) {
                endOfFile = 'Y';
            } else {
                Display.line("ERROR READING DATEPARM FILE");
                ioStatus = dateparmStatus;
                p9910DisplayIoStatus();
                p9999AbendProgram();
            }
        }
    }

    // COBOL: 1000-TRANFILE-GET-NEXT
    private void p1000TranfileGetNext() {
        if (tranRecords != null && tranPos < tranRecords.size()) {
            tranRec.copyFrom(tranRecords.get(tranPos++));
            tranfileStatus = "00";
        } else {
            tranfileStatus = "10";
        }
        switch (tranfileStatus) {
            case "00" -> applResult = 0;
            case "10" -> applResult = 16;
            default -> applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            if (applResult == 16) {
                endOfFile = 'Y';
            } else {
                Display.line("ERROR READING TRANSACTION FILE");
                ioStatus = tranfileStatus;
                p9910DisplayIoStatus();
                p9999AbendProgram();
            }
        }
    }

    // COBOL: 1100-WRITE-TRANSACTION-REPORT
    private void p1100WriteTransactionReport() {
        if (wsFirstTime == 'Y') {
            wsFirstTime = 'N';
            p1120WriteHeaders();
        }
        if (wsLineCounter % wsPageSize == 0) {
            p1110WritePageTotals();
            p1120WriteHeaders();
        }
        BigDecimal amt = tranAmt();
        wsPageTotal = fit(wsPageTotal.add(amt));
        wsAccountTotal = fit(wsAccountTotal.add(amt));
        p1120WriteDetail();
    }

    // COBOL: 1110-WRITE-PAGE-TOTALS
    private void p1110WritePageTotals() {
        String line = pad("Page Total", 11) + ".".repeat(86) + edit(wsPageTotal, '+');
        setRept(line);
        p1111WriteReportRec();
        wsGrandTotal = fit(wsGrandTotal.add(wsPageTotal));
        wsPageTotal = BigDecimal.ZERO;
        addLine();
        setRept("-".repeat(133));
        p1111WriteReportRec();
        addLine();
    }

    // COBOL: 1120-WRITE-ACCOUNT-TOTALS
    private void p1120WriteAccountTotals() {
        String line = pad("Account Total", 13) + ".".repeat(84) + edit(wsAccountTotal, '+');
        setRept(line);
        p1111WriteReportRec();
        wsAccountTotal = BigDecimal.ZERO;
        addLine();
        setRept("-".repeat(133));
        p1111WriteReportRec();
        addLine();
    }

    // COBOL: 1110-WRITE-GRAND-TOTALS
    private void p1110WriteGrandTotals() {
        String line = pad("Grand Total", 11) + ".".repeat(86) + edit(wsGrandTotal, '+');
        setRept(line);
        p1111WriteReportRec();
    }

    // COBOL: 1120-WRITE-HEADERS
    private void p1120WriteHeaders() {
        String start = Alpha.get(dateParmRec.bytes(), 0, 10);
        String end = Alpha.get(dateParmRec.bytes(), 11, 10);
        String nameHeader = pad("DALYREPT", 38) + pad("Daily Transaction Report", 41)
                + "Date Range: " + start + " to " + end;
        setRept(nameHeader);
        p1111WriteReportRec();
        addLine();

        setRept(spaces(133));
        p1111WriteReportRec();
        addLine();

        String header1 = pad("Transaction ID", 17) + pad("Account ID", 12) + pad("Transaction Type", 19)
                + pad("Tran Category", 35) + pad("Tran Source", 14) + " " + pad("        Amount", 16);
        setRept(header1);
        p1111WriteReportRec();
        addLine();

        setRept("-".repeat(133));
        p1111WriteReportRec();
        addLine();
    }

    // COBOL: 1111-WRITE-REPORT-REC
    private void p1111WriteReportRec() {
        try {
            if (reportWriter == null) {
                tranreptStatus = "48";
            } else {
                reportWriter.write(fdReptRec.clone());
                tranreptStatus = "00";
            }
        } catch (IOException e) {
            tranreptStatus = "30";
        }
        if (tranreptStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR WRITING REPTFILE");
            ioStatus = tranreptStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 1120-WRITE-DETAIL
    private void p1120WriteDetail() {
        StringBuilder sb = new StringBuilder();
        sb.append(Alpha.get(tranRec.bytes(), 0, 16));                 // TRAN-REPORT-TRANS-ID
        sb.append(' ');
        sb.append(Alpha.get(xrefRec.bytes(), 25, 11));                // TRAN-REPORT-ACCOUNT-ID
        sb.append(' ');
        sb.append(Alpha.get(tranRec.bytes(), 16, 2));                 // TYPE-CD
        sb.append('-');
        sb.append(Alpha.get(tranTypeRec.bytes(), 2, 15));             // TYPE-DESC (truncated)
        sb.append(' ');
        sb.append(Alpha.get(tranRec.bytes(), 18, 4));                 // CAT-CD
        sb.append('-');
        sb.append(Alpha.get(tranCatRec.bytes(), 6, 29));              // CAT-DESC (truncated)
        sb.append(' ');
        sb.append(Alpha.get(tranRec.bytes(), 22, 10));                // SOURCE
        sb.append(spaces(4));
        sb.append(edit(tranAmt(), ' '));                              // TRAN-REPORT-AMT
        sb.append(spaces(2));
        setRept(sb.toString());
        p1111WriteReportRec();
        addLine();
    }

    // COBOL: 0000-TRANFILE-OPEN
    private void p0000TranfileOpen() {
        applResult = 8;
        Path p = Dd.path("TRANFILE");
        if (!Files.exists(p)) {
            tranfileStatus = "35";
        } else {
            try {
                tranRecords = LineSeq.read(p, 350);
                tranPos = 0;
                tranfileStatus = "00";
            } catch (IOException e) {
                tranfileStatus = "30";
            }
        }
        if (tranfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING TRANFILE");
            ioStatus = tranfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0100-REPTFILE-OPEN
    private void p0100ReptfileOpen() {
        applResult = 8;
        try {
            reportWriter = new FixedWriter(Dd.path("TRANREPT"), 133);
            tranreptStatus = "00";
        } catch (IOException e) {
            tranreptStatus = "37";
        }
        if (tranreptStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING REPTFILE");
            ioStatus = tranreptStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0200-CARDXREF-OPEN
    private void p0200CardxrefOpen() {
        applResult = 8;
        Path p = Dd.path("CARDXREF");
        if (!Files.exists(p)) {
            cardxrefStatus = "35";
        } else {
            try {
                xrefFile = IndexedFile.load(p, 50, 0, 16);
                cardxrefStatus = "00";
            } catch (IOException | RuntimeException e) {
                cardxrefStatus = "30";
            }
        }
        if (cardxrefStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING CROSS REF FILE");
            ioStatus = cardxrefStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0300-TRANTYPE-OPEN
    private void p0300TrantypeOpen() {
        applResult = 8;
        Path p = Dd.path("TRANTYPE");
        if (!Files.exists(p)) {
            trantypeStatus = "35";
        } else {
            try {
                trantypeFile = IndexedFile.load(p, 60, 0, 2);
                trantypeStatus = "00";
            } catch (IOException | RuntimeException e) {
                trantypeStatus = "30";
            }
        }
        if (trantypeStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING TRANSACTION TYPE FILE");
            ioStatus = trantypeStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0400-TRANCATG-OPEN
    private void p0400TrancatgOpen() {
        applResult = 8;
        Path p = Dd.path("TRANCATG");
        if (!Files.exists(p)) {
            trancatgStatus = "35";
        } else {
            try {
                trancatgFile = IndexedFile.load(p, 60, 0, 6);
                trancatgStatus = "00";
            } catch (IOException | RuntimeException e) {
                trancatgStatus = "30";
            }
        }
        if (trancatgStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING TRANSACTION CATG FILE");
            ioStatus = trancatgStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0500-DATEPARM-OPEN
    private void p0500DateparmOpen() {
        applResult = 8;
        Path p = Dd.path("DATEPARM");
        if (!Files.exists(p)) {
            dateparmStatus = "35";
        } else {
            try {
                dateRecords = LineSeq.read(p, 80);
                datePos = 0;
                dateparmStatus = "00";
            } catch (IOException e) {
                dateparmStatus = "30";
            }
        }
        if (dateparmStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING DATE PARM FILE");
            ioStatus = dateparmStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 1500-A-LOOKUP-XREF
    private void p1500ALookupXref() {
        String st = xrefFile.read(fdXrefCardNum, xrefRec);
        cardxrefStatus = st;
        if (st.startsWith("2")) {
            Display.line("INVALID CARD NUMBER : ", new String(fdXrefCardNum, StandardCharsets.ISO_8859_1));
            ioStatus = "23";
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 1500-B-LOOKUP-TRANTYPE
    private void p1500BLookupTrantype() {
        String st = trantypeFile.read(fdTranType, tranTypeRec);
        trantypeStatus = st;
        if (st.startsWith("2")) {
            Display.line("INVALID TRANSACTION TYPE : ", new String(fdTranType, StandardCharsets.ISO_8859_1));
            ioStatus = "23";
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 1500-C-LOOKUP-TRANCATG
    private void p1500CLookupTrancatg() {
        String st = trancatgFile.read(fdTranCatKey, tranCatRec);
        trancatgStatus = st;
        if (st.startsWith("2")) {
            Display.line("INVALID TRAN CATG KEY : ", new String(fdTranCatKey, StandardCharsets.ISO_8859_1));
            ioStatus = "23";
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9000-TRANFILE-CLOSE
    private void p9000TranfileClose() {
        applResult = 8;
        tranRecords = null;
        tranfileStatus = "00";
        if (tranfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING POSTED TRANSACTION FILE");
            ioStatus = tranfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9100-REPTFILE-CLOSE
    private void p9100ReptfileClose() {
        applResult = 8;
        try {
            if (reportWriter != null) {
                reportWriter.close();
            }
            reportWriter = null;
            tranreptStatus = "00";
        } catch (IOException e) {
            tranreptStatus = "30";
        }
        if (tranreptStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING REPORT FILE");
            ioStatus = tranreptStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9200-CARDXREF-CLOSE
    private void p9200CardxrefClose() {
        applResult = 8;
        xrefFile = null;
        cardxrefStatus = "00";
        if (cardxrefStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING CROSS REF FILE");
            ioStatus = cardxrefStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9300-TRANTYPE-CLOSE
    private void p9300TrantypeClose() {
        applResult = 8;
        trantypeFile = null;
        trantypeStatus = "00";
        if (trantypeStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING TRANSACTION TYPE FILE");
            ioStatus = trantypeStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9400-TRANCATG-CLOSE
    private void p9400TrancatgClose() {
        applResult = 8;
        trancatgFile = null;
        trancatgStatus = "00";
        if (trancatgStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING TRANSACTION CATG FILE");
            ioStatus = trancatgStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9500-DATEPARM-CLOSE
    private void p9500DateparmClose() {
        applResult = 8;
        dateRecords = null;
        dateparmStatus = "00";
        if (dateparmStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING DATE PARM FILE");
            ioStatus = dateparmStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9999-ABEND-PROGRAM
    private void p9999AbendProgram() {
        Display.line("ABENDING PROGRAM");
        int timing = 0;
        int abcode = 999;
        closeQuietly();
        Abend.cee3abd(abcode);
        throw new ProgramStop(16);
    }

    // COBOL: 9910-DISPLAY-IO-STATUS
    private void p9910DisplayIoStatus() {
        String s = pad(ioStatus, 2);
        char s1 = s.charAt(0);
        char s2 = s.charAt(1);
        boolean numeric = Character.isDigit(s1) && Character.isDigit(s2);
        String io04;
        if (!numeric || s1 == '9') {
            int v = (s2 & 0xFF) % 1000;
            io04 = s1 + String.format("%03d", v);
            Display.line("FILE STATUS IS: NNNN", io04);
        } else {
            io04 = "00" + s;
            Display.line("FILE STATUS IS: NNNN", io04);
        }
    }

    // ---- helpers ----

    private BigDecimal tranAmt() {
        return tranRec.getZoned(132, 11, 2, true);
    }

    private void addLine() {
        wsLineCounter = (wsLineCounter + 1) % 1_000_000_000L;
    }

    private void setRept(String s) {
        byte[] b = pad(s, 133).getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(b, 0, fdReptRec, 0, 133);
    }

    /** Truncate to PIC S9(09)V99 (high-order truncation, no ROUNDED). */
    private static BigDecimal fit(BigDecimal v) {
        CobRecord r = new CobRecord(11);
        r.putZoned(0, 11, 2, true, v);
        return r.getZoned(0, 11, 2, true);
    }

    private static String zonedText(BigDecimal v) {
        CobRecord r = new CobRecord(11);
        r.putZoned(0, 11, 2, true, v);
        return Display.zoned(r.bytes(), 0, 11, true);
    }

    /** Edited picture [+|-]ZZZ,ZZZ,ZZZ.ZZ (15 characters). */
    private static String edit(BigDecimal v, char positiveSign) {
        BigDecimal t = v.setScale(2, java.math.RoundingMode.DOWN);
        boolean neg = t.signum() < 0;
        String digits = t.abs().movePointRight(2).toBigInteger().toString();
        if (digits.length() > 11) {
            digits = digits.substring(digits.length() - 11);
        }
        digits = "0".repeat(11 - digits.length()) + digits;
        StringBuilder sb = new StringBuilder();
        sb.append(neg ? '-' : positiveSign);
        String pic = "ZZZ,ZZZ,ZZZ.ZZ";
        boolean suppress = true;
        int di = 0;
        for (int i = 0; i < pic.length(); i++) {
            char c = pic.charAt(i);
            if (c == 'Z') {
                char d = digits.charAt(di++);
                if (suppress && d == '0') {
                    sb.append(' ');
                } else {
                    suppress = false;
                    sb.append(d);
                }
            } else if (c == ',') {
                sb.append(suppress ? ' ' : ',');
            } else {
                sb.append('.');
            }
        }
        return sb.toString();
    }

    private static String spaces(int n) {
        return " ".repeat(n);
    }

    private static String pad(String s, int len) {
        if (s.length() >= len) {
            return s.substring(0, len);
        }
        return s + " ".repeat(len - s.length());
    }
}
