package com.modernized.carddemo.programs;

import com.cobolparity.platform.CobolProgram;
import com.cobolparity.platform.Dd;
import com.cobolparity.runtime.Abend;
import com.cobolparity.runtime.CobRecord;
import com.cobolparity.runtime.Display;
import com.cobolparity.runtime.FixedWriter;
import com.cobolparity.runtime.IndexedFile;
import com.cobolparity.runtime.LineSeq;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

public final class Cbtrn02c implements CobolProgram {

    private static final class AbendException extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    // File status fields
    private String dalytranStatus = "  ";
    private String tranfileStatus = "  ";
    private String xreffileStatus = "  ";
    private String dalyrejsStatus = "  ";
    private String acctfileStatus = "  ";
    private String tcatbalfStatus = "  ";
    private String ioStatus = "  ";

    // Files
    private List<byte[]> dalytranRecs;
    private int dalytranPos = 0;
    private IndexedFile tranFile;
    private IndexedFile xrefFile;
    private FixedWriter rejsWriter;
    private IndexedFile acctFile;
    private IndexedFile tcatFile;

    // Records
    private final CobRecord dalyRec = new CobRecord(350);
    private final CobRecord tranRec = new CobRecord(350);
    private final CobRecord xrefRec = new CobRecord(50);
    private final CobRecord acctRec = new CobRecord(300);
    private final CobRecord tcatRec = new CobRecord(50);
    private final CobRecord rejectRec = new CobRecord(430);

    private int applResult = 0;
    private char endOfFile = 'N';
    private String db2FormatTs = " ".repeat(26);

    private int validationFailReason = 0;
    private String validationFailReasonDesc = " ".repeat(76);

    private long transactionCount = 0;
    private long rejectCount = 0;
    private char createTrancatRec = 'N';

    private int returnCode = 0;

    public Cbtrn02c() {
        dalyRec.fill((byte) ' ');
        tranRec.fill((byte) ' ');
        xrefRec.fill((byte) ' ');
        acctRec.fill((byte) ' ');
        tcatRec.fill((byte) ' ');
        rejectRec.fill((byte) ' ');
    }

    public static void main(String[] a) {
        System.exit(new Cbtrn02c().run(a));
    }

    @Override
    public int run(String[] args) {
        try {
            mainLine();
        } catch (AbendException e) {
            return 16;
        }
        return returnCode;
    }

    // COBOL: PROCEDURE DIVISION (main line)
    private void mainLine() {
        Display.line("START OF EXECUTION OF PROGRAM CBTRN02C");
        p0000DalytranOpen();
        p0100TranfileOpen();
        p0200XreffileOpen();
        p0300DalyrejsOpen();
        p0400AcctfileOpen();
        p0500TcatbalfOpen();

        while (endOfFile != 'Y') {
            if (endOfFile == 'N') {
                p1000DalytranGetNext();
                if (endOfFile == 'N') {
                    transactionCount++;
                    validationFailReason = 0;
                    validationFailReasonDesc = " ".repeat(76);
                    p1500ValidateTran();
                    if (validationFailReason == 0) {
                        p2000PostTransaction();
                    } else {
                        rejectCount++;
                        p2500WriteRejectRec();
                    }
                }
            }
        }

        p9000DalytranClose();
        p9100TranfileClose();
        p9200XreffileClose();
        p9300DalyrejsClose();
        p9400AcctfileClose();
        p9500TcatbalfClose();
        Display.line("TRANSACTIONS PROCESSED :", String.format("%09d", transactionCount));
        Display.line("TRANSACTIONS REJECTED  :", String.format("%09d", rejectCount));
        if (rejectCount > 0) {
            returnCode = 4;
        }
        Display.line("END OF EXECUTION OF PROGRAM CBTRN02C");
    }

    private boolean applAok() {
        return applResult == 0;
    }

    private boolean applEof() {
        return applResult == 16;
    }

    // COBOL: 0000-DALYTRAN-OPEN
    private void p0000DalytranOpen() {
        applResult = 8;
        Path p = Dd.path("DALYTRAN");
        if (!Files.exists(p)) {
            dalytranStatus = "35";
        } else {
            try {
                dalytranRecs = LineSeq.read(p, 350);
                dalytranPos = 0;
                dalytranStatus = "00";
            } catch (IOException e) {
                dalytranStatus = "37";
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
            Display.line("ERROR OPENING DALYTRAN");
            ioStatus = dalytranStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0100-TRANFILE-OPEN
    private void p0100TranfileOpen() {
        applResult = 8;
        tranFile = new IndexedFile(350, 0, 16);
        tranfileStatus = "00";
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
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0200-XREFFILE-OPEN
    private void p0200XreffileOpen() {
        applResult = 8;
        Path p = Dd.path("XREFFILE");
        if (!Files.exists(p)) {
            xreffileStatus = "35";
        } else {
            try {
                xrefFile = IndexedFile.load(p, 50, 0, 16);
                xreffileStatus = "00";
            } catch (IOException e) {
                xreffileStatus = "37";
            }
        }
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
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0300-DALYREJS-OPEN
    private void p0300DalyrejsOpen() {
        applResult = 8;
        try {
            rejsWriter = new FixedWriter(Dd.path("DALYREJS"), 430);
            dalyrejsStatus = "00";
        } catch (IOException e) {
            dalyrejsStatus = "37";
        }
        if (dalyrejsStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING DALY REJECTS FILE");
            ioStatus = dalyrejsStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0400-ACCTFILE-OPEN
    private void p0400AcctfileOpen() {
        applResult = 8;
        Path p = Dd.path("ACCTFILE");
        if (!Files.exists(p)) {
            acctfileStatus = "35";
        } else {
            try {
                acctFile = IndexedFile.load(p, 300, 0, 11);
                acctfileStatus = "00";
            } catch (IOException e) {
                acctfileStatus = "37";
            }
        }
        if (acctfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING ACCOUNT MASTER FILE");
            ioStatus = acctfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0500-TCATBALF-OPEN
    private void p0500TcatbalfOpen() {
        applResult = 8;
        Path p = Dd.path("TCATBALF");
        if (!Files.exists(p)) {
            tcatbalfStatus = "35";
        } else {
            try {
                tcatFile = IndexedFile.load(p, 50, 0, 17);
                tcatbalfStatus = "00";
            } catch (IOException e) {
                tcatbalfStatus = "37";
            }
        }
        if (tcatbalfStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING TRANSACTION BALANCE FILE");
            ioStatus = tcatbalfStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 1000-DALYTRAN-GET-NEXT
    private void p1000DalytranGetNext() {
        if (dalytranPos < dalytranRecs.size()) {
            dalyRec.copyFrom(dalytranRecs.get(dalytranPos++));
            dalytranStatus = "00";
        } else {
            dalytranStatus = "10";
        }
        if (dalytranStatus.equals("00")) {
            applResult = 0;
        } else {
            if (dalytranStatus.equals("10")) {
                applResult = 16;
            } else {
                applResult = 12;
            }
        }
        if (applAok()) {
            // CONTINUE
        } else {
            if (applEof()) {
                endOfFile = 'Y';
            } else {
                Display.line("ERROR READING DALYTRAN FILE");
                ioStatus = dalytranStatus;
                p9910DisplayIoStatus();
                p9999AbendProgram();
            }
        }
    }

    // COBOL: 1500-VALIDATE-TRAN
    private void p1500ValidateTran() {
        p1500ALookupXref();
        if (validationFailReason == 0) {
            p1500BLookupAcct();
        }
    }

    // COBOL: 1500-A-LOOKUP-XREF
    private void p1500ALookupXref() {
        byte[] key = dalyRec.get(262, 16);
        xreffileStatus = xrefFile.read(key, xrefRec);
        if (xreffileStatus.equals("23")) {
            validationFailReason = 100;
            validationFailReasonDesc = pad("INVALID CARD NUMBER FOUND", 76);
        }
    }

    // COBOL: 1500-B-LOOKUP-ACCT
    private void p1500BLookupAcct() {
        byte[] key = xrefRec.get(25, 11);
        acctfileStatus = acctFile.read(key, acctRec);
        if (acctfileStatus.equals("23")) {
            validationFailReason = 101;
            validationFailReasonDesc = pad("ACCOUNT RECORD NOT FOUND", 76);
        } else {
            BigDecimal cyCredit = acctRec.getZoned(78, 12, 2, true);
            BigDecimal cyDebit = acctRec.getZoned(90, 12, 2, true);
            BigDecimal amt = dalyRec.getZoned(132, 11, 2, true);
            BigDecimal tempBal = trunc(cyCredit.subtract(cyDebit).add(amt), 9, 2);
            BigDecimal creditLimit = acctRec.getZoned(24, 12, 2, true);

            if (creditLimit.compareTo(tempBal) >= 0) {
                // CONTINUE
            } else {
                validationFailReason = 102;
                validationFailReasonDesc = pad("OVERLIMIT TRANSACTION", 76);
            }
            String expDate = acctRec.getAlpha(58, 10);
            String origTs10 = dalyRec.getAlpha(278, 10);
            if (expDate.compareTo(origTs10) >= 0) {
                // CONTINUE
            } else {
                validationFailReason = 103;
                validationFailReasonDesc = pad("TRANSACTION RECEIVED AFTER ACCT EXPIRATION", 76);
            }
        }
    }

    // COBOL: 2000-POST-TRANSACTION
    private void p2000PostTransaction() {
        tranRec.fill((byte) ' ');
        // ID, TYPE-CD, CAT-CD, SOURCE, DESC, AMT, MERCHANT-ID/NAME/CITY/ZIP, CARD-NUM, ORIG-TS
        tranRec.copyFrom(concat(dalyRec.get(0, 330), tranRec.get(330, 20)));
        pZ_GetDb2FormatTimestamp();
        tranRec.putAlpha(304, 26, db2FormatTs);

        p2700UpdateTcatbal();
        p2800UpdateAccountRec();
        p2900WriteTransactionFile();
    }

    // COBOL: 2500-WRITE-REJECT-REC
    private void p2500WriteRejectRec() {
        rejectRec.putAlpha(0, 350, dalyRec.get(0, 350));
        String trailer = String.format("%04d", validationFailReason) + validationFailReasonDesc;
        rejectRec.putAlpha(350, 80, trailer);
        applResult = 8;
        try {
            rejsWriter.write(rejectRec);
            dalyrejsStatus = "00";
        } catch (IOException e) {
            dalyrejsStatus = "30";
        }
        if (dalyrejsStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR WRITING TO REJECTS FILE");
            ioStatus = dalyrejsStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 2700-UPDATE-TCATBAL
    private void p2700UpdateTcatbal() {
        byte[] key = concat(xrefRec.get(25, 11), dalyRec.get(16, 2), dalyRec.get(18, 4));
        createTrancatRec = 'N';
        tcatbalfStatus = tcatFile.read(key, tcatRec);
        if (tcatbalfStatus.equals("23")) {
            Display.line("TCATBAL record not found for key : ",
                    new String(key, StandardCharsets.ISO_8859_1), ".. Creating.");
            createTrancatRec = 'Y';
        }

        if (tcatbalfStatus.equals("00") || tcatbalfStatus.equals("23")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR READING TRANSACTION BALANCE FILE");
            ioStatus = tcatbalfStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }

        if (createTrancatRec == 'Y') {
            p2700ACreateTcatbalRec();
        } else {
            p2700BUpdateTcatbalRec();
        }
    }

    // COBOL: 2700-A-CREATE-TCATBAL-REC
    private void p2700ACreateTcatbalRec() {
        // INITIALIZE TRAN-CAT-BAL-RECORD
        tcatRec.fill((byte) ' ');
        tcatRec.putZoned(0, 11, 0, false, BigDecimal.ZERO);
        tcatRec.putZoned(13, 4, 0, false, BigDecimal.ZERO);
        tcatRec.putZoned(17, 11, 2, true, BigDecimal.ZERO);
        tcatRec.putAlpha(0, 11, xrefRec.get(25, 11));
        tcatRec.putAlpha(11, 2, dalyRec.get(16, 2));
        tcatRec.putAlpha(13, 4, dalyRec.get(18, 4));
        BigDecimal amt = dalyRec.getZoned(132, 11, 2, true);
        BigDecimal bal = tcatRec.getZoned(17, 11, 2, true);
        tcatRec.putZoned(17, 11, 2, true, trunc(bal.add(amt), 9, 2));

        tcatbalfStatus = tcatFile.write(tcatRec.copyOut());

        if (tcatbalfStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR WRITING TRANSACTION BALANCE FILE");
            ioStatus = tcatbalfStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 2700-B-UPDATE-TCATBAL-REC
    private void p2700BUpdateTcatbalRec() {
        BigDecimal amt = dalyRec.getZoned(132, 11, 2, true);
        BigDecimal bal = tcatRec.getZoned(17, 11, 2, true);
        tcatRec.putZoned(17, 11, 2, true, trunc(bal.add(amt), 9, 2));
        tcatbalfStatus = tcatFile.rewrite(tcatRec.copyOut());

        if (tcatbalfStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR REWRITING TRANSACTION BALANCE FILE");
            ioStatus = tcatbalfStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 2800-UPDATE-ACCOUNT-REC
    private void p2800UpdateAccountRec() {
        BigDecimal amt = dalyRec.getZoned(132, 11, 2, true);
        BigDecimal currBal = acctRec.getZoned(12, 12, 2, true);
        acctRec.putZoned(12, 12, 2, true, trunc(currBal.add(amt), 10, 2));
        if (amt.signum() >= 0) {
            BigDecimal cyc = acctRec.getZoned(78, 12, 2, true);
            acctRec.putZoned(78, 12, 2, true, trunc(cyc.add(amt), 10, 2));
        } else {
            BigDecimal cyc = acctRec.getZoned(90, 12, 2, true);
            acctRec.putZoned(90, 12, 2, true, trunc(cyc.add(amt), 10, 2));
        }

        acctfileStatus = acctFile.rewrite(acctRec.copyOut());
        if (acctfileStatus.equals("23")) {
            validationFailReason = 109;
            validationFailReasonDesc = pad("ACCOUNT RECORD NOT FOUND", 76);
        }
    }

    // COBOL: 2900-WRITE-TRANSACTION-FILE
    private void p2900WriteTransactionFile() {
        applResult = 8;
        tranfileStatus = tranFile.write(tranRec.copyOut());

        if (tranfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR WRITING TO TRANSACTION FILE");
            ioStatus = tranfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9000-DALYTRAN-CLOSE
    private void p9000DalytranClose() {
        applResult = 8;
        dalytranStatus = "00";
        if (dalytranStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING DALYTRAN FILE");
            ioStatus = dalytranStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9100-TRANFILE-CLOSE
    private void p9100TranfileClose() {
        applResult = 8;
        try {
            tranFile.writeFixed(Dd.path("TRANFILE"));
            tranfileStatus = "00";
        } catch (IOException e) {
            tranfileStatus = "30";
        }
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
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9200-XREFFILE-CLOSE
    private void p9200XreffileClose() {
        applResult = 8;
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
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9300-DALYREJS-CLOSE
    private void p9300DalyrejsClose() {
        applResult = 8;
        try {
            rejsWriter.close();
            dalyrejsStatus = "00";
        } catch (IOException e) {
            dalyrejsStatus = "30";
        }
        if (dalyrejsStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING DAILY REJECTS FILE");
            ioStatus = xreffileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9400-ACCTFILE-CLOSE
    private void p9400AcctfileClose() {
        applResult = 8;
        try {
            acctFile.writeFixed(Dd.path("ACCTFILE"));
            acctfileStatus = "00";
        } catch (IOException e) {
            acctfileStatus = "30";
        }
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
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9500-TCATBALF-CLOSE
    private void p9500TcatbalfClose() {
        applResult = 8;
        try {
            tcatFile.writeFixed(Dd.path("TCATBALF"));
            tcatbalfStatus = "00";
        } catch (IOException e) {
            tcatbalfStatus = "30";
        }
        if (tcatbalfStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING TRANSACTION BALANCE FILE");
            ioStatus = tcatbalfStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: Z-GET-DB2-FORMAT-TIMESTAMP
    private void pZ_GetDb2FormatTimestamp() {
        LocalDateTime now = LocalDateTime.now();
        int mil = now.getNano() / 10_000_000;
        db2FormatTs = String.format("%04d-%02d-%02d-%02d.%02d.%02d.%02d0000",
                now.getYear(), now.getMonthValue(), now.getDayOfMonth(),
                now.getHour(), now.getMinute(), now.getSecond(), mil);
    }

    // COBOL: 9999-ABEND-PROGRAM
    private void p9999AbendProgram() {
        Display.line("ABENDING PROGRAM");
        int timing = 0;
        int abcode = 999;
        Abend.cee3abd(abcode);
        throw new AbendException();
    }

    // COBOL: 9910-DISPLAY-IO-STATUS
    private void p9910DisplayIoStatus() {
        String st = (ioStatus + "  ").substring(0, 2);
        char stat1 = st.charAt(0);
        char stat2 = st.charAt(1);
        boolean numeric = Character.isDigit(stat1) && Character.isDigit(stat2)
                && stat1 < 128 && stat2 < 128;
        if (!numeric || stat1 == '9') {
            String first = String.valueOf(stat1);
            int two = stat2 & 0xFF;
            String io04 = first + String.format("%03d", two % 1000);
            Display.line("FILE STATUS IS: NNNN", io04);
        } else {
            String io04 = "00" + st;
            Display.line("FILE STATUS IS: NNNN", io04);
        }
    }

    // ---- helpers ----

    private static String pad(String s, int len) {
        if (s.length() >= len) {
            return s.substring(0, len);
        }
        return s + " ".repeat(len - s.length());
    }

    private static byte[] concat(byte[]... parts) {
        int n = 0;
        for (byte[] p : parts) {
            n += p.length;
        }
        byte[] out = new byte[n];
        int pos = 0;
        for (byte[] p : parts) {
            System.arraycopy(p, 0, out, pos, p.length);
            pos += p.length;
        }
        return out;
    }

    /** COBOL truncation (no ROUNDED, no SIZE ERROR): drop excess decimals and high-order digits. */
    private static BigDecimal trunc(BigDecimal v, int intDigits, int scale) {
        BigDecimal t = v.setScale(scale, RoundingMode.DOWN);
        BigInteger u = t.unscaledValue();
        BigInteger m = BigInteger.TEN.pow(intDigits + scale);
        BigInteger mag = u.abs().mod(m);
        if (u.signum() < 0) {
            mag = mag.negate();
        }
        return new BigDecimal(mag, scale);
    }
}
