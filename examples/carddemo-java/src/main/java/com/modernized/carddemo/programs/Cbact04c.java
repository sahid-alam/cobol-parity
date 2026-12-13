package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

public final class Cbact04c implements CobolProgram {

    private static final class AbendException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final int code;
        AbendException(int code) {
            super("ABEND " + code);
            this.code = code;
        }
    }

    // File status fields
    private String tcatbalfStatus = "  ";
    private String xreffileStatus = "  ";
    private String discgrpStatus = "  ";
    private String acctfileStatus = "  ";
    private String tranfileStatus = "  ";
    private String ioStatus = "  ";

    // Files
    private IndexedFile tcatbalFile;
    private IndexedFile xrefFile;
    private IndexedFile discgrpFile;
    private IndexedFile accountFile;
    private FixedWriter transactFile;
    private Path accountPath;

    // Records
    private final CobRecord tranCatBalRecord = new CobRecord(50);
    private final CobRecord cardXrefRecord = new CobRecord(50);
    private final CobRecord disGroupRecord = new CobRecord(50);
    private final CobRecord accountRecord = new CobRecord(300);
    private final CobRecord tranRecord = new CobRecord(350);

    // FD key areas
    private String fdAcctId = "";
    private String fdXrefAcctId = "";
    private String fdDisAcctGroupId = "          ";
    private String fdDisTranTypeCd = "  ";
    private String fdDisTranCatCd = "0000";

    private int applResult = 0;
    private String endOfFile = "N";
    private String dB2FormatTs = " ".repeat(26);

    private String wsLastAcctNum = " ".repeat(11);
    private BigDecimal wsMonthlyInt = BigDecimal.ZERO.setScale(2);
    private BigDecimal wsTotalInt = BigDecimal.ZERO.setScale(2);
    private String wsFirstTime = "Y";
    private long wsRecordCount = 0;
    private long wsTranidSuffix = 0;

    // LINKAGE
    private final CobRecord externalParms = new CobRecord(12);

    private boolean applAok() { return applResult == 0; }
    private boolean applEof() { return applResult == 16; }

    public Cbact04c() {
        tranRecord.fill((byte) ' ');
    }

    public static void main(String[] a) {
        System.exit(new Cbact04c().run(a));
    }

    private static BigDecimal truncInt(BigDecimal v, int intDigits, int scale) {
        BigDecimal s = v.setScale(scale, RoundingMode.DOWN);
        BigInteger unscaled = s.unscaledValue();
        BigInteger mod = BigInteger.TEN.pow(intDigits + scale);
        BigInteger mag = unscaled.abs().mod(mod);
        if (unscaled.signum() < 0) mag = mag.negate();
        return new BigDecimal(mag, scale);
    }

    @Override
    public int run(String[] args) {
        externalParms.fill((byte) ' ');
        externalParms.putUnsigned(0, 2, 0);
        if (args != null && args.length > 0 && args[0] != null) {
            externalParms.putAlpha(2, 10, args[0]);
            externalParms.putUnsigned(0, 2, Math.min(args[0].length(), 10));
        }
        try {
            procedureDivision();
        } catch (AbendException e) {
            return 16;
        }
        return 0;
    }

    // COBOL: PROCEDURE DIVISION
    private void procedureDivision() {
        Display.line("START OF EXECUTION OF PROGRAM CBACT04C");
        p0000TcatbalfOpen();
        p0100XreffileOpen();
        p0200DiscgrpOpen();
        p0300AcctfileOpen();
        p0400TranfileOpen();

        while (!endOfFile.equals("Y")) {
            if (endOfFile.equals("N")) {
                p1000TcatbalfGetNext();
                if (endOfFile.equals("N")) {
                    wsRecordCount = (wsRecordCount + 1) % 1_000_000_000L;
                    Display.line(Alpha.get(tranCatBalRecord.bytes(), 0, 50));
                    String trancatAcctId = tranCatBalRecord.getAlpha(0, 11);
                    if (!trancatAcctId.equals(wsLastAcctNum)) {
                        if (!wsFirstTime.equals("Y")) {
                            p1050UpdateAccount();
                        } else {
                            wsFirstTime = "N";
                        }
                        wsTotalInt = BigDecimal.ZERO.setScale(2);
                        wsLastAcctNum = trancatAcctId;
                        fdAcctId = trancatAcctId;
                        p1100GetAcctData();
                        fdXrefAcctId = trancatAcctId;
                        p1110GetXrefData();
                    }
                    fdDisAcctGroupId = accountRecord.getAlpha(112, 10);
                    fdDisTranCatCd = tranCatBalRecord.getAlpha(13, 4);
                    fdDisTranTypeCd = tranCatBalRecord.getAlpha(11, 2);
                    p1200GetInterestRate();
                    BigDecimal rate = disGroupRecord.getZoned(16, 6, 2, true);
                    if (rate.signum() != 0) {
                        p1300ComputeInterest();
                        p1400ComputeFees();
                    }
                }
            } else {
                p1050UpdateAccount();
            }
        }

        p9000TcatbalfClose();
        p9100XreffileClose();
        p9200DiscgrpClose();
        p9300AcctfileClose();
        p9400TranfileClose();

        Display.line("END OF EXECUTION OF PROGRAM CBACT04C");
    }

    private IndexedFile openIndexed(Path p, int recLen, int keyOff, int keyLen, int altOff, int altLen) throws IOException {
        if (!Files.exists(p)) return null;
        if (altLen > 0) {
            IndexedFile f = new IndexedFile(recLen, keyOff, keyLen, altOff, altLen);
            List<byte[]> recs = LineSeq.read(p, recLen);
            for (byte[] r : recs) f.write(r);
            return f;
        }
        return IndexedFile.load(p, recLen, keyOff, keyLen);
    }

    // COBOL: 0000-TCATBALF-OPEN
    private void p0000TcatbalfOpen() {
        applResult = 8;
        try {
            tcatbalFile = openIndexed(Dd.path("TCATBALF"), 50, 0, 17, 0, 0);
            tcatbalfStatus = tcatbalFile == null ? "35" : "00";
        } catch (Exception e) {
            tcatbalFile = null;
            tcatbalfStatus = "35";
        }
        if (tcatbalfStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING TRANSACTION CATEGORY BALANCE");
            ioStatus = tcatbalfStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0100-XREFFILE-OPEN
    private void p0100XreffileOpen() {
        applResult = 8;
        try {
            xrefFile = openIndexed(Dd.path("XREFFILE"), 50, 0, 16, 25, 11);
            xreffileStatus = xrefFile == null ? "35" : "00";
        } catch (Exception e) {
            xrefFile = null;
            xreffileStatus = "35";
        }
        if (xreffileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING CROSS REF FILE", xreffileStatus);
            ioStatus = xreffileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0200-DISCGRP-OPEN
    private void p0200DiscgrpOpen() {
        applResult = 8;
        try {
            discgrpFile = openIndexed(Dd.path("DISCGRP"), 50, 0, 16, 0, 0);
            discgrpStatus = discgrpFile == null ? "35" : "00";
        } catch (Exception e) {
            discgrpFile = null;
            discgrpStatus = "35";
        }
        if (discgrpStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING DALY REJECTS FILE");
            ioStatus = discgrpStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 0300-ACCTFILE-OPEN
    private void p0300AcctfileOpen() {
        applResult = 8;
        try {
            accountPath = Dd.path("ACCTFILE");
            accountFile = openIndexed(accountPath, 300, 0, 11, 0, 0);
            acctfileStatus = accountFile == null ? "35" : "00";
        } catch (Exception e) {
            accountFile = null;
            acctfileStatus = "35";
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

    // COBOL: 0400-TRANFILE-OPEN
    private void p0400TranfileOpen() {
        applResult = 8;
        try {
            transactFile = new FixedWriter(Dd.path("TRANSACT"), 350);
            tranfileStatus = "00";
        } catch (Exception e) {
            transactFile = null;
            tranfileStatus = "37";
        }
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

    // COBOL: 1000-TCATBALF-GET-NEXT
    private void p1000TcatbalfGetNext() {
        CobRecord tmp = new CobRecord(50);
        tcatbalfStatus = tcatbalFile.next(tmp);
        if (tcatbalfStatus.equals("00")) {
            tranCatBalRecord.copyFrom(tmp);
            applResult = 0;
        } else {
            if (tcatbalfStatus.equals("10")) {
                applResult = 16;
            } else {
                applResult = 12;
            }
        }
        if (applAok()) {
            // CONTINUE
        } else {
            if (applEof()) {
                endOfFile = "Y";
            } else {
                Display.line("ERROR READING TRANSACTION CATEGORY FILE");
                ioStatus = tcatbalfStatus;
                p9910DisplayIoStatus();
                p9999AbendProgram();
            }
        }
    }

    // COBOL: 1050-UPDATE-ACCOUNT
    private void p1050UpdateAccount() {
        BigDecimal bal = accountRecord.getZoned(12, 12, 2, true);
        accountRecord.putZoned(12, 12, 2, true, truncInt(bal.add(wsTotalInt), 10, 2));
        accountRecord.putZoned(78, 12, 2, true, BigDecimal.ZERO.setScale(2));
        accountRecord.putZoned(90, 12, 2, true, BigDecimal.ZERO.setScale(2));

        acctfileStatus = accountFile.rewrite(accountRecord);
        if (acctfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR RE-WRITING ACCOUNT FILE");
            ioStatus = acctfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 1100-GET-ACCT-DATA
    private void p1100GetAcctData() {
        CobRecord tmp = new CobRecord(300);
        acctfileStatus = accountFile.read(fdAcctId.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1), tmp);
        if (acctfileStatus.equals("00")) {
            accountRecord.copyFrom(tmp);
        } else if (acctfileStatus.equals("23")) {
            Display.line("ACCOUNT NOT FOUND: ", fdAcctId);
        }

        if (acctfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR READING ACCOUNT FILE");
            ioStatus = acctfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 1110-GET-XREF-DATA
    private void p1110GetXrefData() {
        CobRecord tmp = new CobRecord(50);
        xreffileStatus = xrefFile.readAlt(fdXrefAcctId.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1), tmp);
        if (xreffileStatus.equals("00")) {
            cardXrefRecord.copyFrom(tmp);
        } else if (xreffileStatus.equals("23")) {
            Display.line("ACCOUNT NOT FOUND: ", fdXrefAcctId);
        }

        if (xreffileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR READING XREF FILE");
            ioStatus = xreffileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    private byte[] discKey() {
        return (fdDisAcctGroupId + fdDisTranTypeCd + fdDisTranCatCd)
                .getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    // COBOL: 1200-GET-INTEREST-RATE
    private void p1200GetInterestRate() {
        CobRecord tmp = new CobRecord(50);
        discgrpStatus = discgrpFile.read(discKey(), tmp);
        if (discgrpStatus.equals("00")) {
            disGroupRecord.copyFrom(tmp);
        } else if (discgrpStatus.equals("23")) {
            Display.line("DISCLOSURE GROUP RECORD MISSING");
            Display.line("TRY WITH DEFAULT GROUP CODE");
        }

        if (discgrpStatus.equals("00") || discgrpStatus.equals("23")) {
            applResult = 0;
        } else {
            applResult = 12;
        }

        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR READING DISCLOSURE GROUP FILE");
            ioStatus = discgrpStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
        if (discgrpStatus.equals("23")) {
            fdDisAcctGroupId = "DEFAULT   ";
            p1200AGetDefaultIntRate();
        }
    }

    // COBOL: 1200-A-GET-DEFAULT-INT-RATE
    private void p1200AGetDefaultIntRate() {
        CobRecord tmp = new CobRecord(50);
        discgrpStatus = discgrpFile.read(discKey(), tmp);
        if (discgrpStatus.equals("00")) {
            disGroupRecord.copyFrom(tmp);
        }

        if (discgrpStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }

        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR READING DEFAULT DISCLOSURE GROUP");
            ioStatus = discgrpStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 1300-COMPUTE-INTEREST
    private void p1300ComputeInterest() {
        BigDecimal bal = tranCatBalRecord.getZoned(17, 11, 2, true);
        BigDecimal rate = disGroupRecord.getZoned(16, 6, 2, true);
        BigDecimal q = bal.multiply(rate).divide(new BigDecimal(1200), 2, RoundingMode.DOWN);
        wsMonthlyInt = truncInt(q, 9, 2);

        wsTotalInt = truncInt(wsTotalInt.add(wsMonthlyInt), 9, 2);
        p1300BWriteTx();
    }

    // COBOL: 1300-B-WRITE-TX
    private void p1300BWriteTx() {
        wsTranidSuffix = (wsTranidSuffix + 1) % 1_000_000L;

        String suffix = String.format("%06d", wsTranidSuffix);
        Str.delimitedBySize(tranRecord, 0, 16, externalParms.getAlpha(2, 10), suffix);

        tranRecord.putAlpha(16, 2, "01");
        tranRecord.putZoned(18, 4, 0, false, new BigDecimal(5));
        tranRecord.putAlpha(22, 10, "System");
        Str.delimitedBySize(tranRecord, 32, 100, "Int. for a/c ", accountRecord.getAlpha(0, 11));
        tranRecord.putZoned(132, 11, 2, true, wsMonthlyInt);
        tranRecord.putZoned(143, 9, 0, false, BigDecimal.ZERO);
        tranRecord.putAlpha(152, 50, " ".repeat(50));
        tranRecord.putAlpha(202, 50, " ".repeat(50));
        tranRecord.putAlpha(252, 10, " ".repeat(10));
        tranRecord.putAlpha(262, 16, cardXrefRecord.getAlpha(0, 16));
        zGetDb2FormatTimestamp();
        tranRecord.putAlpha(278, 26, dB2FormatTs);
        tranRecord.putAlpha(304, 26, dB2FormatTs);

        try {
            transactFile.write(tranRecord);
            tranfileStatus = "00";
        } catch (Exception e) {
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
            Display.line("ERROR WRITING TRANSACTION RECORD");
            ioStatus = tranfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 1400-COMPUTE-FEES
    private void p1400ComputeFees() {
        // To be implemented
    }

    // COBOL: 9000-TCATBALF-CLOSE
    private void p9000TcatbalfClose() {
        applResult = 8;
        tcatbalfStatus = "00";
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

    // COBOL: 9100-XREFFILE-CLOSE
    private void p9100XreffileClose() {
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

    // COBOL: 9200-DISCGRP-CLOSE
    private void p9200DiscgrpClose() {
        applResult = 8;
        discgrpStatus = "00";
        if (discgrpStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING DISCLOSURE GROUP FILE");
            ioStatus = discgrpStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9300-ACCTFILE-CLOSE
    private void p9300AcctfileClose() {
        applResult = 8;
        try {
            accountFile.writeFixed(accountPath);
            acctfileStatus = "00";
        } catch (Exception e) {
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

    // COBOL: 9400-TRANFILE-CLOSE
    private void p9400TranfileClose() {
        applResult = 8;
        try {
            transactFile.close();
            tranfileStatus = "00";
        } catch (Exception e) {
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

    // COBOL: Z-GET-DB2-FORMAT-TIMESTAMP
    private void zGetDb2FormatTimestamp() {
        LocalDateTime n = LocalDateTime.now();
        String yyyy = String.format("%04d", n.getYear());
        String mm = String.format("%02d", n.getMonthValue());
        String dd = String.format("%02d", n.getDayOfMonth());
        String hh = String.format("%02d", n.getHour());
        String min = String.format("%02d", n.getMinute());
        String ss = String.format("%02d", n.getSecond());
        String mil = String.format("%02d", n.getNano() / 10_000_000);
        dB2FormatTs = yyyy + "-" + mm + "-" + dd + "-" + hh + "." + min + "." + ss + "." + mil + "0000";
    }

    // COBOL: 9999-ABEND-PROGRAM
    private void p9999AbendProgram() {
        Display.line("ABENDING PROGRAM");
        int timing = 0;
        int abcode = 999;
        try {
            Abend.cee3abd(abcode);
        } finally {
            // abend never returns normally
        }
        throw new AbendException(abcode);
    }

    // COBOL: 9910-DISPLAY-IO-STATUS
    private void p9910DisplayIoStatus() {
        String st = (ioStatus + "  ").substring(0, 2);
        char s1 = st.charAt(0);
        char s2 = st.charAt(1);
        boolean numeric = Character.isDigit(s1) && Character.isDigit(s2);
        if (!numeric || s1 == '9') {
            int twoBytes = s2 & 0xFF;
            String io04 = s1 + String.format("%03d", twoBytes);
            Display.line("FILE STATUS IS: NNNN", io04);
        } else {
            String io04 = "00" + st;
            Display.line("FILE STATUS IS: NNNN", io04);
        }
    }
}
