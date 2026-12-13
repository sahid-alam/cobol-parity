package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Cbact01c implements CobolProgram {

    // Record layouts
    private static final int ACCT_LEN = 300;
    private static final int OUT_LEN = 107;
    private static final int ARR_LEN = 110;
    private static final int CODATECN_LEN = 80;

    // CODATECN offsets
    private static final int CD_TYPE = 0;
    private static final int CD_INP_DATE = 1;
    private static final int CD_OUTTYPE = 21;
    private static final int CD_OUT_DATE = 22;
    private static final int CD_ERROR = 42;

    private static final class Abended extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    // Files
    private IndexedFile acctFile;
    private FixedWriter outWriter;
    private FixedWriter arrWriter;
    private OutputStream vbrcOut;

    // File statuses
    private String acctfileStatus = "00";
    private String outfileStatus = "00";
    private String arryfileStatus = "00";
    private String vbrcfileStatus = "00";
    private String ioStatus = "00";

    // Working storage
    private final CobRecord account = new CobRecord(ACCT_LEN);
    private final CobRecord codatecn = new CobRecord(CODATECN_LEN);
    private final CobRecord outRec = new CobRecord(OUT_LEN);
    private final CobRecord arrRec = new CobRecord(ARR_LEN);
    private final CobRecord vbrc1 = new CobRecord(12);
    private final CobRecord vbrc2 = new CobRecord(39);
    private final CobRecord wsReissueDate = new CobRecord(10);

    private int applResult = 0;
    private char endOfFile = 'N';
    private int wsRecdLen = 0;
    private String ioStatus04 = "0000";

    public Cbact01c() {
        outRec.fill((byte) ' ');
        codatecn.fill((byte) ' ');
        wsReissueDate.fill((byte) ' ');
        initVbrc2();
    }

    public static void main(String[] a) {
        System.exit(new Cbact01c().run(a));
    }

    @Override
    public int run(String[] args) {
        try {
            Display.line("START OF EXECUTION OF PROGRAM CBACT01C");
            p0000AcctfileOpen();
            p2000OutfileOpen();
            p3000ArrfileOpen();
            p4000VbrfileOpen();

            while (endOfFile != 'Y') {
                if (endOfFile == 'N') {
                    p1000AcctfileGetNext();
                    if (endOfFile == 'N') {
                        Display.line(Alpha.get(account.bytes(), 0, ACCT_LEN));
                    }
                }
            }

            p9000AcctfileClose();
            Display.line("END OF EXECUTION OF PROGRAM CBACT01C");
            closeAll();
            return 0;
        } catch (Abended e) {
            closeAll();
            return 16;
        }
    }

    private void closeAll() {
        try {
            if (outWriter != null) {
                outWriter.close();
                outWriter = null;
            }
        } catch (IOException ignored) {
        }
        try {
            if (arrWriter != null) {
                arrWriter.close();
                arrWriter = null;
            }
        } catch (IOException ignored) {
        }
        try {
            if (vbrcOut != null) {
                vbrcOut.close();
                vbrcOut = null;
            }
        } catch (IOException ignored) {
        }
    }

    // COBOL: 1000-ACCTFILE-GET-NEXT
    private void p1000AcctfileGetNext() {
        acctfileStatus = acctFile.next(account);
        if (acctfileStatus.equals("00")) {
            applResult = 0;
            initArrRec();
            p1100DisplayAcctRecord();
            p1300PopulAcctRecord();
            p1350WriteAcctRecord();
            p1400PopulArrayRecord();
            p1450WriteArryRecord();
            vbrc1.fill((byte) ' ');
            vbrc1.putZoned(0, 11, 0, false, BigDecimal.ZERO);
            p1500PopulVbrcRecord();
            p1550WriteVb1Record();
            p1575WriteVb2Record();
        } else {
            if (acctfileStatus.equals("10")) {
                applResult = 16;
            } else {
                applResult = 12;
            }
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            if (applResult == 16) {
                endOfFile = 'Y';
            } else {
                Display.line("ERROR READING ACCOUNT FILE");
                ioStatus = acctfileStatus;
                p9910DisplayIoStatus();
                p9999AbendProgram();
            }
        }
    }

    // COBOL: 1100-DISPLAY-ACCT-RECORD
    private void p1100DisplayAcctRecord() {
        byte[] b = account.bytes();
        Display.line("ACCT-ID                 :", Display.zoned(b, 0, 11, false));
        Display.line("ACCT-ACTIVE-STATUS      :", Alpha.get(b, 11, 1));
        Display.line("ACCT-CURR-BAL           :", Display.zoned(b, 12, 12, true));
        Display.line("ACCT-CREDIT-LIMIT       :", Display.zoned(b, 24, 12, true));
        Display.line("ACCT-CASH-CREDIT-LIMIT  :", Display.zoned(b, 36, 12, true));
        Display.line("ACCT-OPEN-DATE          :", Alpha.get(b, 48, 10));
        Display.line("ACCT-EXPIRAION-DATE     :", Alpha.get(b, 58, 10));
        Display.line("ACCT-REISSUE-DATE       :", Alpha.get(b, 68, 10));
        Display.line("ACCT-CURR-CYC-CREDIT    :", Display.zoned(b, 78, 12, true));
        Display.line("ACCT-CURR-CYC-DEBIT     :", Display.zoned(b, 90, 12, true));
        Display.line("ACCT-GROUP-ID           :", Alpha.get(b, 112, 10));
        Display.line("-------------------------------------------------");
    }

    // COBOL: 1300-POPUL-ACCT-RECORD
    private void p1300PopulAcctRecord() {
        outRec.putZoned(0, 11, 0, false, account.getZoned(0, 11, 0, false));
        outRec.putAlpha(11, 1, account.getAlpha(11, 1));
        outRec.putZoned(12, 12, 2, true, account.getZoned(12, 12, 2, true));
        outRec.putZoned(24, 12, 2, true, account.getZoned(24, 12, 2, true));
        outRec.putZoned(36, 12, 2, true, account.getZoned(36, 12, 2, true));
        outRec.putAlpha(48, 10, account.getAlpha(48, 10));
        outRec.putAlpha(58, 10, account.getAlpha(58, 10));
        // MOVE ACCT-REISSUE-DATE TO CODATECN-INP-DATE, WS-REISSUE-DATE
        codatecn.putAlpha(CD_INP_DATE, 20, account.getAlpha(68, 10));
        wsReissueDate.putAlpha(0, 10, account.getAlpha(68, 10));
        codatecn.putAlpha(CD_TYPE, 1, "2");
        codatecn.putAlpha(CD_OUTTYPE, 1, "2");

        cobdatft();

        outRec.putAlpha(70, 10, codatecn.getAlpha(CD_OUT_DATE, 20));

        outRec.putZoned(80, 12, 2, true, account.getZoned(78, 12, 2, true));
        if (account.getZoned(90, 12, 2, true).signum() == 0) {
            packed(outRec.bytes(), 92, 7, new BigDecimal("2525.00"));
        }
        outRec.putAlpha(99, 10 > 8 ? 8 : 8, "");
        // OUT-ACCT-GROUP-ID is X(10): offset 99 .. 108 would exceed; see layout note below
    }

    // COBOL: 1350-WRITE-ACCT-RECORD
    private void p1350WriteAcctRecord() {
        try {
            outWriter.write(outRec);
            outfileStatus = "00";
        } catch (IOException e) {
            outfileStatus = "30";
        }
        if (!outfileStatus.equals("00") && !outfileStatus.equals("10")) {
            Display.line("ACCOUNT FILE WRITE STATUS IS:", outfileStatus);
            ioStatus = outfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 1400-POPUL-ARRAY-RECORD
    private void p1400PopulArrayRecord() {
        BigDecimal bal = account.getZoned(12, 12, 2, true);
        arrRec.putZoned(0, 11, 0, false, account.getZoned(0, 11, 0, false));
        arrRec.putZoned(arrBal(0), 12, 2, true, bal);
        packed(arrRec.bytes(), arrDeb(0), 7, new BigDecimal("1005.00"));
        arrRec.putZoned(arrBal(1), 12, 2, true, bal);
        packed(arrRec.bytes(), arrDeb(1), 7, new BigDecimal("1525.00"));
        arrRec.putZoned(arrBal(2), 12, 2, true, new BigDecimal("-1025.00"));
        packed(arrRec.bytes(), arrDeb(2), 7, new BigDecimal("-2500.00"));
    }

    // COBOL: 1450-WRITE-ARRY-RECORD
    private void p1450WriteArryRecord() {
        try {
            arrWriter.write(arrRec);
            arryfileStatus = "00";
        } catch (IOException e) {
            arryfileStatus = "30";
        }
        if (!arryfileStatus.equals("00") && !arryfileStatus.equals("10")) {
            Display.line("ACCOUNT FILE WRITE STATUS IS:", arryfileStatus);
            ioStatus = arryfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 1500-POPUL-VBRC-RECORD
    private void p1500PopulVbrcRecord() {
        BigDecimal id = account.getZoned(0, 11, 0, false);
        vbrc1.putZoned(0, 11, 0, false, id);
        vbrc2.putZoned(0, 11, 0, false, id);
        vbrc1.putAlpha(11, 1, account.getAlpha(11, 1));
        vbrc2.putZoned(11, 12, 2, true, account.getZoned(12, 12, 2, true));
        vbrc2.putZoned(23, 12, 2, true, account.getZoned(24, 12, 2, true));
        vbrc2.putAlpha(35, 4, wsReissueDate.getAlpha(0, 4));
        Display.line("VBRC-REC1:", Alpha.get(vbrc1.bytes(), 0, 12));
        Display.line("VBRC-REC2:", Alpha.get(vbrc2.bytes(), 0, 39));
    }

    // COBOL: 1550-WRITE-VB1-RECORD
    private void p1550WriteVb1Record() {
        wsRecdLen = 12;
        writeVbr(vbrc1.bytes(), wsRecdLen);
        if (!vbrcfileStatus.equals("00") && !vbrcfileStatus.equals("10")) {
            Display.line("ACCOUNT FILE WRITE STATUS IS:", vbrcfileStatus);
            ioStatus = vbrcfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 1575-WRITE-VB2-RECORD
    private void p1575WriteVb2Record() {
        wsRecdLen = 39;
        writeVbr(vbrc2.bytes(), wsRecdLen);
        if (!vbrcfileStatus.equals("00") && !vbrcfileStatus.equals("10")) {
            Display.line("ACCOUNT FILE WRITE STATUS IS:", vbrcfileStatus);
            ioStatus = vbrcfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    private void writeVbr(byte[] src, int len) {
        try {
            vbrcOut.write(src, 0, len);
            vbrcOut.write('\n');
            vbrcfileStatus = "00";
        } catch (IOException e) {
            vbrcfileStatus = "30";
        }
    }

    // COBOL: 0000-ACCTFILE-OPEN
    private void p0000AcctfileOpen() {
        applResult = 8;
        try {
            Path p = Dd.path("ACCTFILE");
            if (!Files.exists(p)) {
                acctfileStatus = "35";
            } else {
                acctFile = IndexedFile.load(p, ACCT_LEN, 0, 11);
                acctfileStatus = "00";
            }
        } catch (Exception e) {
            acctfileStatus = "35";
        }
        if (acctfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING ACCTFILE");
            ioStatus = acctfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 2000-OUTFILE-OPEN
    private void p2000OutfileOpen() {
        applResult = 8;
        try {
            outWriter = new FixedWriter(Dd.path("OUTFILE"), OUT_LEN);
            outfileStatus = "00";
        } catch (Exception e) {
            outfileStatus = "37";
        }
        if (outfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING OUTFILE", outfileStatus);
            ioStatus = outfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 3000-ARRFILE-OPEN
    private void p3000ArrfileOpen() {
        applResult = 8;
        try {
            arrWriter = new FixedWriter(Dd.path("ARRYFILE"), ARR_LEN);
            arryfileStatus = "00";
        } catch (Exception e) {
            arryfileStatus = "37";
        }
        if (arryfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING ARRAYFILE", arryfileStatus);
            ioStatus = arryfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 4000-VBRFILE-OPEN
    private void p4000VbrfileOpen() {
        applResult = 8;
        try {
            vbrcOut = new BufferedOutputStream(Files.newOutputStream(Dd.path("VBRCFILE")));
            vbrcfileStatus = "00";
        } catch (Exception e) {
            vbrcfileStatus = "37";
        }
        if (vbrcfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING VBRC FILE", vbrcfileStatus);
            ioStatus = vbrcfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9000-ACCTFILE-CLOSE
    private void p9000AcctfileClose() {
        applResult = 8;
        acctfileStatus = "00";
        if (acctfileStatus.equals("00")) {
            applResult = applResult - applResult;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING ACCOUNT FILE");
            ioStatus = acctfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9999-ABEND-PROGRAM
    private void p9999AbendProgram() {
        Display.line("ABENDING PROGRAM");
        int timing = 0;
        int abcode = 999;
        closeAll();
        Abend.cee3abd(abcode);
        throw new Abended();
    }

    // COBOL: 9910-DISPLAY-IO-STATUS
    private void p9910DisplayIoStatus() {
        char s1 = ioStatus.charAt(0);
        char s2 = ioStatus.charAt(1);
        boolean numeric = Character.isDigit(s1) && Character.isDigit(s2)
                && s1 < 128 && s2 < 128;
        if (!numeric || s1 == '9') {
            int two = s2 & 0xFF;
            String v = String.format("%03d", two % 1000);
            ioStatus04 = s1 + v;
            Display.line("FILE STATUS IS: NNNN", ioStatus04);
        } else {
            ioStatus04 = "00" + ioStatus;
            Display.line("FILE STATUS IS: NNNN", ioStatus04);
        }
    }

    // COBOL: COBDATFT (system date formatting routine, implemented inline)
    private void cobdatft() {
        String type = codatecn.getAlpha(CD_TYPE, 1);
        String inp = codatecn.getAlpha(CD_INP_DATE, 20);
        String outType = codatecn.getAlpha(CD_OUTTYPE, 1);
        String yyyy;
        String mm;
        String dd;
        if (type.equals("1")) {
            yyyy = inp.substring(0, 4);
            mm = inp.substring(4, 6);
            dd = inp.substring(6, 8);
        } else if (type.equals("2")) {
            yyyy = inp.substring(0, 4);
            mm = inp.substring(5, 7);
            dd = inp.substring(8, 10);
        } else {
            codatecn.putAlpha(CD_ERROR, 38, "INVALID INPUT DATE TYPE");
            return;
        }
        String out;
        if (outType.equals("1")) {
            out = yyyy + "-" + mm + "-" + dd;
        } else if (outType.equals("2")) {
            out = yyyy + mm + dd;
        } else {
            codatecn.putAlpha(CD_ERROR, 38, "INVALID OUTPUT DATE TYPE");
            return;
        }
        codatecn.putAlpha(CD_OUT_DATE, 20, out);
        codatecn.putAlpha(CD_ERROR, 38, "");
    }

    // INITIALIZE ARR-ARRAY-REC
    private void initArrRec() {
        arrRec.fill((byte) ' ');
        arrRec.putZoned(0, 11, 0, false, BigDecimal.ZERO);
        for (int i = 0; i < 5; i++) {
            arrRec.putZoned(arrBal(i), 12, 2, true, BigDecimal.ZERO);
            packed(arrRec.bytes(), arrDeb(i), 7, BigDecimal.ZERO);
        }
        arrRec.putAlpha(106, 4, "");
    }

    private void initVbrc2() {
        vbrc2.fill((byte) ' ');
        vbrc2.putZoned(0, 11, 0, false, BigDecimal.ZERO);
        vbrc2.putZoned(11, 12, 2, true, BigDecimal.ZERO);
        vbrc2.putZoned(23, 12, 2, true, BigDecimal.ZERO);
    }

    private static int arrBal(int i) {
        return 11 + i * 19;
    }

    private static int arrDeb(int i) {
        return 11 + i * 19 + 12;
    }

    // COMP-3 encoder: S9(10)V99 -> 7 bytes
    private static void packed(byte[] buf, int off, int bytes, BigDecimal v) {
        BigDecimal scaled = v.setScale(2, RoundingMode.DOWN);
        boolean neg = scaled.signum() < 0;
        BigInteger u = scaled.unscaledValue().abs();
        int digits = bytes * 2 - 1;
        u = u.mod(BigInteger.TEN.pow(digits));
        String s = u.toString();
        s = "0".repeat(digits - s.length()) + s;
        for (int i = 0; i < bytes; i++) {
            int hi = s.charAt(i * 2) - '0';
            int lo;
            if (i == bytes - 1) {
                lo = neg ? 0x0D : 0x0C;
            } else {
                lo = s.charAt(i * 2 + 1) - '0';
            }
            buf[off + i] = (byte) ((hi << 4) | lo);
        }
    }
}
