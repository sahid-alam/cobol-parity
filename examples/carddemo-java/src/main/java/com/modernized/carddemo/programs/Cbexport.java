package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

public final class Cbexport implements CobolProgram {

    private static final int D = 40; // offset of EXPORT-RECORD-DATA

    private static final class AbendException extends RuntimeException {
        AbendException() { super("CBEXPORT abend"); }
    }

    // Input files
    private IndexedFile custFile, acctFile, xrefFile, tranFile, cardFile;
    private IndexedFile exportFile;
    private final CobRecord custRec = new CobRecord(500);
    private final CobRecord acctRec = new CobRecord(300);
    private final CobRecord xrefRec = new CobRecord(50);
    private final CobRecord tranRec = new CobRecord(350);
    private final CobRecord cardRec = new CobRecord(150);
    private final CobRecord exp = new CobRecord(500);

    // File status
    private String customerStatus = "  ";
    private String accountStatus = "  ";
    private String xrefStatus = "  ";
    private String transactionStatus = "  ";
    private String cardStatus = "  ";
    private String exportStatus = "  ";

    // Export control
    private String exportDate = " ".repeat(10);
    private String exportTime = " ".repeat(8);
    private String formattedTimestamp = " ".repeat(26);
    private long sequenceCounter = 0;

    // Timestamp fields
    private int currYear, currMonth, currDay, currHour, currMinute, currSecond;

    // Statistics
    private long customerRecordsExported = 0;
    private long accountRecordsExported = 0;
    private long xrefRecordsExported = 0;
    private long tranRecordsExported = 0;
    private long cardRecordsExported = 0;
    private long totalRecordsExported = 0;

    public Cbexport() {
    }

    public static void main(String[] a) {
        System.exit(new Cbexport().run(a));
    }

    @Override
    public int run(String[] args) {
        try {
            p0000MainProcessing();
        } catch (AbendException e) {
            return 16;
        }
        return 0;
    }

    private static String n9(long v) {
        return String.format("%09d", v % 1_000_000_000L);
    }

    private boolean customerOk() { return "00".equals(customerStatus); }
    private boolean customerEof() { return "10".equals(customerStatus); }
    private boolean accountOk() { return "00".equals(accountStatus); }
    private boolean accountEof() { return "10".equals(accountStatus); }
    private boolean xrefOk() { return "00".equals(xrefStatus); }
    private boolean xrefEof() { return "10".equals(xrefStatus); }
    private boolean transactionOk() { return "00".equals(transactionStatus); }
    private boolean transactionEof() { return "10".equals(transactionStatus); }
    private boolean cardOk() { return "00".equals(cardStatus); }
    private boolean cardEof() { return "10".equals(cardStatus); }
    private boolean exportOk() { return "00".equals(exportStatus); }

    // COBOL: 0000-MAIN-PROCESSING
    private void p0000MainProcessing() {
        p1000Initialize();
        p2000ExportCustomers();
        p3000ExportAccounts();
        p4000ExportXrefs();
        p5000ExportTransactions();
        p5500ExportCards();
        p6000Finalize();
    }

    // COBOL: 1000-INITIALIZE
    private void p1000Initialize() {
        Display.line("CBEXPORT: Starting Customer Data Export");
        p1050GenerateTimestamp();
        p1100OpenFiles();
        Display.line("CBEXPORT: Export Date: ", exportDate);
        Display.line("CBEXPORT: Export Time: ", exportTime);
    }

    // COBOL: 1050-GENERATE-TIMESTAMP
    private void p1050GenerateTimestamp() {
        LocalDateTime now = LocalDateTime.now();
        currYear = now.getYear();
        currMonth = now.getMonthValue();
        currDay = now.getDayOfMonth();
        currHour = now.getHour();
        currMinute = now.getMinute();
        currSecond = now.getSecond();

        exportDate = String.format("%04d-%02d-%02d", currYear, currMonth, currDay);
        exportTime = String.format("%02d:%02d:%02d", currHour, currMinute, currSecond);
        String ts = exportDate + " " + exportTime + ".00";
        formattedTimestamp = (ts + " ".repeat(26)).substring(0, 26);
    }

    private IndexedFile openInput(String dd, int recLen, int keyOff, int keyLen, String[] status) {
        try {
            Path p = Dd.path(dd);
            if (p == null || !Files.exists(p)) {
                status[0] = "35";
                return null;
            }
            IndexedFile f = IndexedFile.load(p, recLen, keyOff, keyLen);
            status[0] = "00";
            return f;
        } catch (Exception e) {
            status[0] = "35";
            return null;
        }
    }

    // COBOL: 1100-OPEN-FILES
    private void p1100OpenFiles() {
        String[] st = new String[1];

        custFile = openInput("CUSTFILE", 500, 0, 9, st);
        customerStatus = st[0];
        if (!customerOk()) {
            Display.line("ERROR: Cannot open CUSTOMER-INPUT, Status: ", customerStatus);
            p9999AbendProgram();
        }

        acctFile = openInput("ACCTFILE", 300, 0, 11, st);
        accountStatus = st[0];
        if (!accountOk()) {
            Display.line("ERROR: Cannot open ACCOUNT-INPUT, Status: ", accountStatus);
            p9999AbendProgram();
        }

        xrefFile = openInput("XREFFILE", 50, 0, 16, st);
        xrefStatus = st[0];
        if (!xrefOk()) {
            Display.line("ERROR: Cannot open XREF-INPUT, Status: ", xrefStatus);
            p9999AbendProgram();
        }

        tranFile = openInput("TRANSACT", 350, 0, 16, st);
        transactionStatus = st[0];
        if (!transactionOk()) {
            Display.line("ERROR: Cannot open TRANSACTION-INPUT, Status: ", transactionStatus);
            p9999AbendProgram();
        }

        cardFile = openInput("CARDFILE", 150, 0, 16, st);
        cardStatus = st[0];
        if (!cardOk()) {
            Display.line("ERROR: Cannot open CARD-INPUT, Status: ", cardStatus);
            p9999AbendProgram();
        }

        try {
            exportFile = new IndexedFile(500, 27, 4);
            exportStatus = "00";
        } catch (Exception e) {
            exportStatus = "35";
        }
        if (!exportOk()) {
            Display.line("ERROR: Cannot open EXPORT-OUTPUT, Status: ", exportStatus);
            p9999AbendProgram();
        }
    }

    // COBOL: 2000-EXPORT-CUSTOMERS
    private void p2000ExportCustomers() {
        Display.line("CBEXPORT: Processing customer records");
        p2100ReadCustomerRecord();
        while (!customerEof()) {
            p2200CreateCustomerExpRec();
            p2100ReadCustomerRecord();
        }
        Display.line("CBEXPORT: Customers exported: ", n9(customerRecordsExported));
    }

    // COBOL: 2100-READ-CUSTOMER-RECORD
    private void p2100ReadCustomerRecord() {
        customerStatus = custFile.next(custRec);
        if (!customerOk() && !customerEof()) {
            Display.line("ERROR: Reading CUSTOMER-INPUT, Status: ", customerStatus);
            p9999AbendProgram();
        }
    }

    // COBOL: 2200-CREATE-CUSTOMER-EXP-REC
    private void p2200CreateCustomerExpRec() {
        initExport('C');

        putBinary(D, 4, custRec.getZoned(0, 9, 0, false).longValue());
        exp.putAlpha(D + 4, 25, custRec.getAlpha(9, 25));
        exp.putAlpha(D + 29, 25, custRec.getAlpha(34, 25));
        exp.putAlpha(D + 54, 25, custRec.getAlpha(59, 25));
        exp.putAlpha(D + 79, 50, custRec.getAlpha(84, 50));
        exp.putAlpha(D + 129, 50, custRec.getAlpha(134, 50));
        exp.putAlpha(D + 179, 50, custRec.getAlpha(184, 50));
        exp.putAlpha(D + 229, 2, custRec.getAlpha(234, 2));
        exp.putAlpha(D + 231, 3, custRec.getAlpha(236, 3));
        exp.putAlpha(D + 234, 10, custRec.getAlpha(239, 10));
        exp.putAlpha(D + 244, 15, custRec.getAlpha(249, 15));
        exp.putAlpha(D + 259, 15, custRec.getAlpha(264, 15));
        exp.putZoned(D + 274, 9, 0, false, custRec.getZoned(279, 9, 0, false));
        exp.putAlpha(D + 283, 20, custRec.getAlpha(288, 20));
        exp.putAlpha(D + 303, 10, custRec.getAlpha(308, 10));
        exp.putAlpha(D + 313, 10, custRec.getAlpha(318, 10));
        exp.putAlpha(D + 323, 1, custRec.getAlpha(328, 1));
        putPacked(D + 324, 2, custRec.getZoned(329, 3, 0, false).longValue(), false);

        writeExport();

        customerRecordsExported++;
        totalRecordsExported++;
    }

    // COBOL: 3000-EXPORT-ACCOUNTS
    private void p3000ExportAccounts() {
        Display.line("CBEXPORT: Processing account records");
        p3100ReadAccountRecord();
        while (!accountEof()) {
            p3200CreateAccountExpRec();
            p3100ReadAccountRecord();
        }
        Display.line("CBEXPORT: Accounts exported: ", n9(accountRecordsExported));
    }

    // COBOL: 3100-READ-ACCOUNT-RECORD
    private void p3100ReadAccountRecord() {
        accountStatus = acctFile.next(acctRec);
        if (!accountOk() && !accountEof()) {
            Display.line("ERROR: Reading ACCOUNT-INPUT, Status: ", accountStatus);
            p9999AbendProgram();
        }
    }

    // COBOL: 3200-CREATE-ACCOUNT-EXP-REC
    private void p3200CreateAccountExpRec() {
        initExport('A');

        exp.putZoned(D, 11, 0, false, acctRec.getZoned(0, 11, 0, false));
        exp.putAlpha(D + 11, 1, acctRec.getAlpha(11, 1));
        putPacked(D + 12, 7, acctRec.getZoned(12, 12, 2, true).movePointRight(2).longValue(), true);
        exp.putZoned(D + 19, 12, 2, true, acctRec.getZoned(24, 12, 2, true));
        putPacked(D + 31, 7, acctRec.getZoned(36, 12, 2, true).movePointRight(2).longValue(), true);
        exp.putAlpha(D + 38, 10, acctRec.getAlpha(48, 10));
        exp.putAlpha(D + 48, 10, acctRec.getAlpha(58, 10));
        exp.putAlpha(D + 58, 10, acctRec.getAlpha(68, 10));
        exp.putZoned(D + 68, 12, 2, true, acctRec.getZoned(78, 12, 2, true));
        putBinary(D + 80, 8, acctRec.getZoned(90, 12, 2, true).movePointRight(2).longValue());
        exp.putAlpha(D + 88, 10, acctRec.getAlpha(102, 10));
        exp.putAlpha(D + 98, 10, acctRec.getAlpha(112, 10));

        writeExport();

        accountRecordsExported++;
        totalRecordsExported++;
    }

    // COBOL: 4000-EXPORT-XREFS
    private void p4000ExportXrefs() {
        Display.line("CBEXPORT: Processing cross-reference records");
        p4100ReadXrefRecord();
        while (!xrefEof()) {
            p4200CreateXrefExportRecord();
            p4100ReadXrefRecord();
        }
        Display.line("CBEXPORT: Cross-references exported: ", n9(xrefRecordsExported));
    }

    // COBOL: 4100-READ-XREF-RECORD
    private void p4100ReadXrefRecord() {
        xrefStatus = xrefFile.next(xrefRec);
        if (!xrefOk() && !xrefEof()) {
            Display.line("ERROR: Reading XREF-INPUT, Status: ", xrefStatus);
            p9999AbendProgram();
        }
    }

    // COBOL: 4200-CREATE-XREF-EXPORT-RECORD
    private void p4200CreateXrefExportRecord() {
        initExport('X');

        exp.putAlpha(D, 16, xrefRec.getAlpha(0, 16));
        exp.putZoned(D + 16, 9, 0, false, xrefRec.getZoned(16, 9, 0, false));
        putBinary(D + 25, 8, xrefRec.getZoned(25, 11, 0, false).longValue());

        writeExport();

        xrefRecordsExported++;
        totalRecordsExported++;
    }

    // COBOL: 5000-EXPORT-TRANSACTIONS
    private void p5000ExportTransactions() {
        Display.line("CBEXPORT: Processing transaction records");
        p5100ReadTransactionRecord();
        while (!transactionEof()) {
            p5200CreateTranExpRec();
            p5100ReadTransactionRecord();
        }
        Display.line("CBEXPORT: Transactions exported: ", n9(tranRecordsExported));
    }

    // COBOL: 5100-READ-TRANSACTION-RECORD
    private void p5100ReadTransactionRecord() {
        transactionStatus = tranFile.next(tranRec);
        if (!transactionOk() && !transactionEof()) {
            Display.line("ERROR: Reading TRANSACTION-INPUT, Status: ", transactionStatus);
            p9999AbendProgram();
        }
    }

    // COBOL: 5200-CREATE-TRAN-EXP-REC
    private void p5200CreateTranExpRec() {
        initExport('T');

        exp.putAlpha(D, 16, tranRec.getAlpha(0, 16));
        exp.putAlpha(D + 16, 2, tranRec.getAlpha(16, 2));
        exp.putZoned(D + 18, 4, 0, false, tranRec.getZoned(18, 4, 0, false));
        exp.putAlpha(D + 22, 10, tranRec.getAlpha(22, 10));
        exp.putAlpha(D + 32, 100, tranRec.getAlpha(32, 100));
        putPacked(D + 132, 6, tranRec.getZoned(132, 11, 2, true).movePointRight(2).longValue(), true);
        putBinary(D + 138, 4, tranRec.getZoned(143, 9, 0, false).longValue());
        exp.putAlpha(D + 142, 50, tranRec.getAlpha(152, 50));
        exp.putAlpha(D + 192, 50, tranRec.getAlpha(202, 50));
        exp.putAlpha(D + 242, 10, tranRec.getAlpha(252, 10));
        exp.putAlpha(D + 252, 16, tranRec.getAlpha(262, 16));
        exp.putAlpha(D + 268, 26, tranRec.getAlpha(278, 26));
        exp.putAlpha(D + 294, 26, tranRec.getAlpha(304, 26));

        writeExport();

        tranRecordsExported++;
        totalRecordsExported++;
    }

    // COBOL: 5500-EXPORT-CARDS
    private void p5500ExportCards() {
        Display.line("CBEXPORT: Processing card records");
        p5600ReadCardRecord();
        while (!cardEof()) {
            p5700CreateCardExportRecord();
            p5600ReadCardRecord();
        }
        Display.line("CBEXPORT: Cards exported: ", n9(cardRecordsExported));
    }

    // COBOL: 5600-READ-CARD-RECORD
    private void p5600ReadCardRecord() {
        cardStatus = cardFile.next(cardRec);
        if (!cardOk() && !cardEof()) {
            Display.line("ERROR: Reading CARD-INPUT, Status: ", cardStatus);
            p9999AbendProgram();
        }
    }

    // COBOL: 5700-CREATE-CARD-EXPORT-RECORD
    private void p5700CreateCardExportRecord() {
        initExport('D');

        exp.putAlpha(D, 16, cardRec.getAlpha(0, 16));
        putBinary(D + 16, 8, cardRec.getZoned(16, 11, 0, false).longValue());
        putBinary(D + 24, 2, cardRec.getZoned(27, 3, 0, false).longValue());
        exp.putAlpha(D + 26, 50, cardRec.getAlpha(30, 50));
        exp.putAlpha(D + 76, 10, cardRec.getAlpha(80, 10));
        exp.putAlpha(D + 86, 1, cardRec.getAlpha(90, 1));

        writeExport();

        cardRecordsExported++;
        totalRecordsExported++;
    }

    // COBOL: 6000-FINALIZE
    private void p6000Finalize() {
        try {
            exportFile.writeFixed(Dd.path("EXPFILE"));
        } catch (Exception e) {
            // CLOSE has no status check in the original
        }

        Display.line("CBEXPORT: Export completed");
        Display.line("CBEXPORT: Customers Exported: ", n9(customerRecordsExported));
        Display.line("CBEXPORT: Accounts Exported: ", n9(accountRecordsExported));
        Display.line("CBEXPORT: XRefs Exported: ", n9(xrefRecordsExported));
        Display.line("CBEXPORT: Transactions Exported: ", n9(tranRecordsExported));
        Display.line("CBEXPORT: Cards Exported: ", n9(cardRecordsExported));
        Display.line("CBEXPORT: Total Records Exported: ", n9(totalRecordsExported));
    }

    // COBOL: 9999-ABEND-PROGRAM
    private void p9999AbendProgram() {
        Display.line("CBEXPORT: ABENDING PROGRAM");
        Abend.cee3abd(999);
        throw new AbendException();
    }

    // ---- helpers ----

    // INITIALIZE EXPORT-RECORD + common header fields
    private void initExport(char type) {
        exp.fill((byte) ' ');
        putBinary(27, 4, 0);
        exp.putAlpha(0, 1, String.valueOf(type));
        exp.putAlpha(1, 26, formattedTimestamp);
        sequenceCounter = (sequenceCounter + 1) % 1_000_000_000L;
        putBinary(27, 4, sequenceCounter);
        exp.putAlpha(31, 4, "0001");
        exp.putAlpha(35, 5, "NORTH");
    }

    // WRITE EXPORT-OUTPUT-RECORD FROM EXPORT-RECORD, then status check
    private void writeExport() {
        try {
            exportStatus = exportFile.write(exp.copyOut());
        } catch (Exception e) {
            exportStatus = "30";
        }
        if (!exportOk()) {
            Display.line("ERROR: Writing export record, Status: ", exportStatus);
            p9999AbendProgram();
        }
    }

    // big-endian two's complement binary (COMP)
    private void putBinary(int off, int len, long v) {
        byte[] b = exp.bytes();
        for (int i = len - 1; i >= 0; i--) {
            b[off + i] = (byte) (v & 0xFF);
            v >>= 8;
        }
    }

    // packed decimal (COMP-3)
    private void putPacked(int off, int len, long unscaled, boolean signed) {
        byte[] b = exp.bytes();
        int digits = len * 2 - 1;
        long abs = Math.abs(unscaled);
        String s = Long.toString(abs);
        if (s.length() > digits) {
            s = s.substring(s.length() - digits);
        } else {
            s = "0".repeat(digits - s.length()) + s;
        }
        int sign = signed ? (unscaled < 0 ? 0x0D : 0x0C) : 0x0F;
        String all = s;
        for (int i = 0; i < len; i++) {
            int hi = all.charAt(i * 2) - '0';
            int lo = (i * 2 + 1 < digits) ? all.charAt(i * 2 + 1) - '0' : sign;
            b[off + i] = (byte) ((hi << 4) | lo);
        }
    }
}
