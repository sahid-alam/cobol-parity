package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class Cbtrn01c implements CobolProgram {

    private static final class StopRun extends RuntimeException {
        final int rc;
        StopRun(int rc) { super(null, null, false, false); this.rc = rc; }
    }

    // File status codes
    private String dalytranStatus = "  ";
    private String custfileStatus = "  ";
    private String xreffileStatus = "  ";
    private String cardfileStatus = "  ";
    private String acctfileStatus = "  ";
    private String tranfileStatus = "  ";
    private String ioStatus = "  ";

    // Files
    private List<byte[]> dalytranRecs;
    private int dalytranPos = 0;
    private IndexedFile custFile;
    private IndexedFile xrefFile;
    private IndexedFile cardFile;
    private IndexedFile acctFile;
    private IndexedFile tranFile;

    // Records
    private final CobRecord dalytranRecord = new CobRecord(350);
    private final CobRecord cardXrefRecord = new CobRecord(50);
    private final CobRecord accountRecord = new CobRecord(300);

    // Work fields
    private int applResult = 0;
    private String endOfDailyTransFile = "N";
    private int abcode = 0;
    private int timing = 0;
    private int wsXrefReadStatus = 0;
    private int wsAcctReadStatus = 0;
    private String ioStatus04 = "0000";

    public Cbtrn01c() {
        dalytranRecord.fill((byte) ' ');
        cardXrefRecord.fill((byte) ' ');
        accountRecord.fill((byte) ' ');
    }

    public static void main(String[] a) {
        System.exit(new Cbtrn01c().run(a));
    }

    private boolean applAok() { return applResult == 0; }

    private boolean applEof() { return applResult == 16; }

    @Override
    public int run(String[] args) {
        try {
            mainPara();
            return 0;
        } catch (StopRun s) {
            return s.rc;
        }
    }

    // COBOL: MAIN-PARA
    private void mainPara() {
        Display.line("START OF EXECUTION OF PROGRAM CBTRN01C");
        p0000DalytranOpen();
        p0100CustfileOpen();
        p0200XreffileOpen();
        p0300CardfileOpen();
        p0400AcctfileOpen();
        p0500TranfileOpen();

        while (!endOfDailyTransFile.equals("Y")) {
            if (endOfDailyTransFile.equals("N")) {
                p1000DalytranGetNext();
                if (endOfDailyTransFile.equals("N")) {
                    Display.line(dalytranRecord.getAlpha(0, 350));
                }
                wsXrefReadStatus = 0;
                // MOVE DALYTRAN-CARD-NUM TO XREF-CARD-NUM
                cardXrefRecord.putAlpha(0, 16, dalytranRecord.getAlpha(162, 16));
                p2000LookupXref();
                if (wsXrefReadStatus == 0) {
                    wsAcctReadStatus = 0;
                    // MOVE XREF-ACCT-ID TO ACCT-ID
                    accountRecord.putAlpha(0, 11, cardXrefRecord.getAlpha(25, 11));
                    p3000ReadAccount();
                    if (wsAcctReadStatus != 0) {
                        Display.line("ACCOUNT ", accountRecord.getAlpha(0, 11), " NOT FOUND");
                    }
                } else {
                    Display.line("CARD NUMBER ", dalytranRecord.getAlpha(162, 16),
                            " COULD NOT BE VERIFIED. SKIPPING TRANSACTION ID-",
                            dalytranRecord.getAlpha(0, 16));
                }
            }
        }

        p9000DalytranClose();
        p9100CustfileClose();
        p9200XreffileClose();
        p9300CardfileClose();
        p9400AcctfileClose();
        p9500TranfileClose();

        Display.line("END OF EXECUTION OF PROGRAM CBTRN01C");
    }

    // COBOL: 1000-DALYTRAN-GET-NEXT
    private void p1000DalytranGetNext() {
        if (dalytranRecs != null && dalytranPos < dalytranRecs.size()) {
            byte[] r = dalytranRecs.get(dalytranPos++);
            byte[] buf = new byte[350];
            java.util.Arrays.fill(buf, (byte) ' ');
            System.arraycopy(r, 0, buf, 0, Math.min(r.length, 350));
            dalytranRecord.copyFrom(buf);
            dalytranStatus = "00";
        } else {
            dalytranStatus = "10";
        }
        if (dalytranStatus.equals("00")) {
            applResult = 0;
        } else if (dalytranStatus.equals("10")) {
            applResult = 16;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else if (applEof()) {
            endOfDailyTransFile = "Y";
        } else {
            Display.line("ERROR READING DAILY TRANSACTION FILE");
            ioStatus = dalytranStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 2000-LOOKUP-XREF
    private void p2000LookupXref() {
        byte[] key = cardXrefRecord.get(0, 16);
        CobRecord tmp = new CobRecord(50);
        String st = xrefFile.read(key, tmp);
        xreffileStatus = st;
        if (st != null && st.equals("00")) {
            cardXrefRecord.copyFrom(tmp);
            Display.line("SUCCESSFUL READ OF XREF");
            Display.line("CARD NUMBER: ", cardXrefRecord.getAlpha(0, 16));
            Display.line("ACCOUNT ID : ", cardXrefRecord.getAlpha(25, 11));
            Display.line("CUSTOMER ID: ", cardXrefRecord.getAlpha(16, 9));
        } else {
            Display.line("INVALID CARD NUMBER FOR XREF");
            wsXrefReadStatus = 4;
        }
    }

    // COBOL: 3000-READ-ACCOUNT
    private void p3000ReadAccount() {
        byte[] key = accountRecord.get(0, 11);
        CobRecord tmp = new CobRecord(300);
        String st = acctFile.read(key, tmp);
        acctfileStatus = st;
        if (st != null && st.equals("00")) {
            accountRecord.copyFrom(tmp);
            Display.line("SUCCESSFUL READ OF ACCOUNT FILE");
        } else {
            Display.line("INVALID ACCOUNT NUMBER FOUND");
            wsAcctReadStatus = 4;
        }
    }

    private IndexedFile openIndexed(String dd, int recLen, int keyLen, boolean[] ok) {
        Path p;
        try {
            p = Dd.path(dd);
        } catch (RuntimeException e) {
            ok[0] = false;
            return null;
        }
        if (p == null || !Files.exists(p)) {
            ok[0] = false;
            return null;
        }
        try {
            IndexedFile f = IndexedFile.load(p, recLen, 0, keyLen);
            ok[0] = true;
            return f;
        } catch (Exception e) {
            ok[0] = false;
            return null;
        }
    }

    // COBOL: 0000-DALYTRAN-OPEN
    private void p0000DalytranOpen() {
        applResult = 8;
        dalytranRecs = null;
        dalytranPos = 0;
        Path p = null;
        try {
            p = Dd.path("DALYTRAN");
        } catch (RuntimeException e) {
            p = null;
        }
        if (p == null || !Files.exists(p)) {
            dalytranStatus = "35";
        } else {
            try {
                dalytranRecs = LineSeq.read(p, 350);
                dalytranStatus = "00";
            } catch (Exception e) {
                dalytranStatus = "30";
            }
        }
        if (dalytranStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING DAILY TRANSACTION FILE");
            ioStatus = dalytranStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 0100-CUSTFILE-OPEN
    private void p0100CustfileOpen() {
        applResult = 8;
        boolean[] ok = new boolean[1];
        custFile = openIndexed("CUSTFILE", 500, 9, ok);
        custfileStatus = ok[0] ? "00" : "35";
        if (custfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING CUSTOMER FILE");
            ioStatus = custfileStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 0200-XREFFILE-OPEN
    private void p0200XreffileOpen() {
        applResult = 8;
        boolean[] ok = new boolean[1];
        xrefFile = openIndexed("XREFFILE", 50, 16, ok);
        xreffileStatus = ok[0] ? "00" : "35";
        if (xreffileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING CROSS REF FILE");
            ioStatus = xreffileStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 0300-CARDFILE-OPEN
    private void p0300CardfileOpen() {
        applResult = 8;
        boolean[] ok = new boolean[1];
        cardFile = openIndexed("CARDFILE", 150, 16, ok);
        cardfileStatus = ok[0] ? "00" : "35";
        if (cardfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING CARD FILE");
            ioStatus = cardfileStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 0400-ACCTFILE-OPEN
    private void p0400AcctfileOpen() {
        applResult = 8;
        boolean[] ok = new boolean[1];
        acctFile = openIndexed("ACCTFILE", 300, 11, ok);
        acctfileStatus = ok[0] ? "00" : "35";
        if (acctfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING ACCOUNT FILE");
            ioStatus = acctfileStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 0500-TRANFILE-OPEN
    private void p0500TranfileOpen() {
        applResult = 8;
        boolean[] ok = new boolean[1];
        tranFile = openIndexed("TRANFILE", 350, 16, ok);
        tranfileStatus = ok[0] ? "00" : "35";
        if (tranfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING TRANSACTION FILE");
            ioStatus = tranfileStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 9000-DALYTRAN-CLOSE
    private void p9000DalytranClose() {
        applResult = 8;
        dalytranRecs = null;
        dalytranStatus = "00";
        if (dalytranStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING CUSTOMER FILE");
            ioStatus = custfileStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 9100-CUSTFILE-CLOSE
    private void p9100CustfileClose() {
        applResult = 8;
        custFile = null;
        custfileStatus = "00";
        if (custfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING CUSTOMER FILE");
            ioStatus = custfileStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 9200-XREFFILE-CLOSE
    private void p9200XreffileClose() {
        applResult = 8;
        xrefFile = null;
        xreffileStatus = "00";
        if (xreffileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING CROSS REF FILE");
            ioStatus = xreffileStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 9300-CARDFILE-CLOSE
    private void p9300CardfileClose() {
        applResult = 8;
        cardFile = null;
        cardfileStatus = "00";
        if (cardfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING CARD FILE");
            ioStatus = cardfileStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 9400-ACCTFILE-CLOSE
    private void p9400AcctfileClose() {
        applResult = 8;
        acctFile = null;
        acctfileStatus = "00";
        if (acctfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING ACCOUNT FILE");
            ioStatus = acctfileStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 9500-TRANFILE-CLOSE
    private void p9500TranfileClose() {
        applResult = 8;
        tranFile = null;
        tranfileStatus = "00";
        if (tranfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING TRANSACTION FILE");
            ioStatus = tranfileStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: Z-ABEND-PROGRAM
    private void zAbendProgram() {
        Display.line("ABENDING PROGRAM");
        timing = 0;
        abcode = 999;
        Abend.cee3abd(abcode);
        throw new StopRun(16);
    }

    // COBOL: Z-DISPLAY-IO-STATUS
    private void zDisplayIoStatus() {
        char s1 = ioStatus.charAt(0);
        char s2 = ioStatus.charAt(1);
        boolean numeric = Character.isDigit(s1) && s1 < 128 && Character.isDigit(s2) && s2 < 128;
        if (!numeric || s1 == '9') {
            int right = s2 & 0xFF;
            int v = right % 1000;
            ioStatus04 = String.valueOf(s1) + String.format("%03d", v);
            Display.line("FILE STATUS IS: NNNN", ioStatus04);
        } else {
            ioStatus04 = "00" + ioStatus;
            Display.line("FILE STATUS IS: NNNN", ioStatus04);
        }
    }
}
