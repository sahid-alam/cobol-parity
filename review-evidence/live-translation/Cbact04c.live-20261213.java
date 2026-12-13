package com.cobolparity.app;

import com.cobolparity.runtime.Abend;
import com.cobolparity.runtime.Alpha;
import com.cobolparity.runtime.CobRecord;
import com.cobolparity.runtime.Display;
import com.cobolparity.runtime.FixedWriter;
import com.cobolparity.runtime.IndexedFile;
import com.cobolparity.runtime.Num;
import com.cobolparity.runtime.Str;
import com.cobolparity.runtime.Zoned;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class Cbact04c {

    // ---------------------------------------------------------------- harness paths
    private Path tcatbalPath;
    private Path xrefPath;
    private Path acctPath;
    private Path acctOutPath;
    private Path discgrpPath;
    private Path transactPath;

    // ---------------------------------------------------------------- files
    private IndexedFile tcatbalFile;   // TCATBAL-FILE  (INDEXED, SEQUENTIAL)
    private IndexedFile xrefFile;      // XREF-FILE     (INDEXED, RANDOM)
    private IndexedFile acctFile;      // ACCOUNT-FILE  (INDEXED, RANDOM, I-O)
    private IndexedFile discgrpFile;   // DISCGRP-FILE  (INDEXED, RANDOM)
    private FixedWriter transactWriter; // TRANSACT-FILE (SEQUENTIAL, OUTPUT)

    // ---------------------------------------------------------------- FD record areas
    private final CobRecord fdTranCatBalRecord = new CobRecord(50);
    private final CobRecord fdXrefileRec = new CobRecord(50);
    private final CobRecord fdDiscgrpRec = new CobRecord(50);
    private final CobRecord fdAcctfileRec = new CobRecord(300);
    private final CobRecord fdTranfileRec = new CobRecord(350);

    // ---------------------------------------------------------------- WORKING-STORAGE
    private final CobRecord tranCatBalRecord = new CobRecord(50);
    private String tcatbalfStatus = "\0\0";
    private final CobRecord cardXrefRecord = new CobRecord(50);
    private String xreffileStatus = "\0\0";
    private final CobRecord disGroupRecord = new CobRecord(50);
    private String discgrpStatus = "\0\0";
    private final CobRecord accountRecord = new CobRecord(300);
    private String acctfileStatus = "\0\0";
    private final CobRecord tranRecord = new CobRecord(350);
    private String tranfileStatus = "\0\0";
    private final CobRecord ioStatus = new CobRecord(2);
    private final CobRecord twoBytesBinary = new CobRecord(2);   // PIC 9(4) BINARY, redefined by TWO-BYTES-ALPHA
    private final CobRecord ioStatus04 = new CobRecord(4);
    private int applResult = 0;                                  // PIC S9(9) COMP
    private String endOfFile = "N";                              // PIC X(01) VALUE 'N'
    private int abcode = 0;                                      // PIC S9(9) BINARY
    private int timing = 0;                                      // PIC S9(9) BINARY
    private final CobRecord cobolTs = new CobRecord(21);
    private final CobRecord db2FormatTs = new CobRecord(26);
    private final CobRecord wsMiscVars = new CobRecord(34);
    private final CobRecord wsCounters = new CobRecord(15);

    // ---------------------------------------------------------------- LINKAGE (driver PARMS)
    private final CobRecord externalParms = new CobRecord(12);

    private Cbact04c() {
        // IO-STATUS-04: IO-STATUS-0401 PIC 9 VALUE 0, IO-STATUS-0403 PIC 999 VALUE 0
        Zoned.move(ioStatus04.bytes(), 0, 1, 0, false, new BigDecimal("0"));
        Zoned.move(ioStatus04.bytes(), 1, 3, 0, false, new BigDecimal("0"));
        // WS-MISC-VARS: WS-LAST-ACCT-NUM VALUE SPACES, WS-FIRST-TIME VALUE 'Y'
        wsMiscVars.putAlpha(0, 11, "");
        wsMiscVars.putAlpha(33, 1, "Y");
        // WS-COUNTERS: VALUE 0
        Zoned.move(wsCounters.bytes(), 0, 9, 0, false, new BigDecimal("0"));
        Zoned.move(wsCounters.bytes(), 9, 6, 0, false, new BigDecimal("0"));
    }

    public static void main(String[] args) throws Exception {
        Cbact04c prog = new Cbact04c();
        prog.harness(args);
    }

    private void harness(String[] args) throws Exception {
        // Driver DRV04: PLEN PIC S9(4) COMP VALUE 10; ACCEPT PDATE FROM COMMAND-LINE
        externalParms.bytes()[0] = 0;
        externalParms.bytes()[1] = 10;
        // ASSUMPTION: ACCEPT FROM COMMAND-LINE receives the arguments joined by single spaces
        String cmdLine = String.join(" ", args);
        Alpha.move(externalParms.bytes(), 2, 10, cmdLine);

        tcatbalPath = Path.of(System.getenv("TCATBALF"));
        xrefPath = Path.of(System.getenv("XREFFILE"));
        acctPath = Path.of(System.getenv("ACCTFILE"));
        acctOutPath = Path.of(System.getenv("ACCTOUT"));
        discgrpPath = Path.of(System.getenv("DISCGRP"));
        transactPath = Path.of(System.getenv("TRANSACT"));

        // The harness loads the indexed files before the program runs.
        tcatbalFile = IndexedFile.load(tcatbalPath, 50, 0, 17);
        // ASSUMPTION: the SELECT declares FD-XREF-ACCT-ID without DUPLICATES; the program only
        // reads by that key, and the first record written with a key value is returned either way.
        xrefFile = IndexedFile.load(xrefPath, 50, 0, 16, 25, 11);
        acctFile = IndexedFile.load(acctPath, 300, 0, 11);
        discgrpFile = IndexedFile.load(discgrpPath, 50, 0, 16);

        procedureDivision();

        // Harness unloads the I-O indexed file after the program ends.
        acctFile.writeFixed(acctOutPath);
        System.out.flush();
    }

    // PROCEDURE DIVISION USING EXTERNAL-PARMS.
    private void procedureDivision() throws Exception {
        Display.line("START OF EXECUTION OF PROGRAM CBACT04C");
        p0000TcatbalfOpen();
        p0100XreffileOpen();
        p0200DiscgrpOpen();
        p0300AcctfileOpen();
        p0400TranfileOpen();

        while (!endOfFile.equals("Y")) {
            // RULE R3
            if (endOfFile.equals("N")) {
                p1000TcatbalfGetNext();
                if (endOfFile.equals("N")) {
                    // ADD 1 TO WS-RECORD-COUNT
                    wsCounters.putUnsigned(0, 9, wsCounters.getUnsigned(0, 9) + 1);
                    Display.line(tranCatBalRecord);
                    // RULE R1
                    // ASSUMPTION: 9(11) DISPLAY vs X(11) compares as alphanumeric (byte-wise) in GnuCOBOL
                    if (!Arrays.equals(tranCatBalRecord.get(0, 11), wsMiscVars.get(0, 11))) {
                        if (!wsMiscVars.getAlpha(33, 1).equals("Y")) {
                            p1050UpdateAccount();
                        } else {
                            wsMiscVars.putAlpha(33, 1, "N");
                        }
                        // MOVE 0 TO WS-TOTAL-INT
                        Zoned.move(wsMiscVars.bytes(), 22, 11, 2, true, new BigDecimal("0"));
                        // MOVE TRANCAT-ACCT-ID TO WS-LAST-ACCT-NUM (unsigned integer to X: its digits)
                        wsMiscVars.putAlpha(0, 11, tranCatBalRecord.get(0, 11));
                        // MOVE TRANCAT-ACCT-ID TO FD-ACCT-ID (same PIC 9(11): byte copy)
                        System.arraycopy(tranCatBalRecord.bytes(), 0, fdAcctfileRec.bytes(), 0, 11);
                        p1100GetAcctData();
                        // MOVE TRANCAT-ACCT-ID TO FD-XREF-ACCT-ID (same PIC 9(11): byte copy)
                        System.arraycopy(tranCatBalRecord.bytes(), 0, fdXrefileRec.bytes(), 25, 11);
                        p1110GetXrefData();
                    }
                    // MOVE ACCT-GROUP-ID TO FD-DIS-ACCT-GROUP-ID
                    fdDiscgrpRec.putAlpha(0, 10, accountRecord.get(112, 10));
                    // MOVE TRANCAT-CD TO FD-DIS-TRAN-CAT-CD (same PIC 9(04): byte copy)
                    System.arraycopy(tranCatBalRecord.bytes(), 13, fdDiscgrpRec.bytes(), 12, 4);
                    // MOVE TRANCAT-TYPE-CD TO FD-DIS-TRAN-TYPE-CD
                    fdDiscgrpRec.putAlpha(10, 2, tranCatBalRecord.get(11, 2));
                    p1200GetInterestRate();
                    // RULE R2
                    if (disGroupRecord.getZoned(16, 6, 2, true).signum() != 0) {
                        p1300ComputeInterest();
                        p1400ComputeFees();
                    }
                }
            } else {
                // RULE R3 (dead branch: END-OF-FILE is always 'N' when the body starts)
                p1050UpdateAccount();
            }
        }

        p9000TcatbalfClose();
        p9100XreffileClose();
        p9200DiscgrpClose();
        p9300AcctfileClose();
        p9400TranfileClose();

        Display.line("END OF EXECUTION OF PROGRAM CBACT04C");
        // GOBACK
    }

    // 0000-TCATBALF-OPEN.
    private void p0000TcatbalfOpen() throws Exception {
        applResult = 8;
        // OPEN INPUT TCATBAL-FILE (loaded by the harness)
        tcatbalfStatus = "00";
        if (tcatbalfStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING TRANSACTION CATEGORY BALANCE");
            ioStatus.putAlpha(0, 2, tcatbalfStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 0100-XREFFILE-OPEN.
    private void p0100XreffileOpen() throws Exception {
        applResult = 8;
        // OPEN INPUT XREF-FILE (loaded by the harness)
        xreffileStatus = "00";
        if (xreffileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING CROSS REF FILE", xreffileStatus);
            ioStatus.putAlpha(0, 2, xreffileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 0200-DISCGRP-OPEN.
    private void p0200DiscgrpOpen() throws Exception {
        applResult = 8;
        // OPEN INPUT DISCGRP-FILE (loaded by the harness)
        discgrpStatus = "00";
        if (discgrpStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING DALY REJECTS FILE");
            ioStatus.putAlpha(0, 2, discgrpStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 0300-ACCTFILE-OPEN.
    private void p0300AcctfileOpen() throws Exception {
        applResult = 8;
        // OPEN I-O ACCOUNT-FILE (loaded by the harness)
        acctfileStatus = "00";
        if (acctfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING ACCOUNT MASTER FILE");
            ioStatus.putAlpha(0, 2, acctfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 0400-TRANFILE-OPEN.
    private void p0400TranfileOpen() throws Exception {
        applResult = 8;
        // OPEN OUTPUT TRANSACT-FILE
        try {
            transactWriter = new FixedWriter(transactPath, 350);
            tranfileStatus = "00";
        } catch (IOException e) {
            // ASSUMPTION: an OS-level open failure maps to status 30
            transactWriter = null;
            tranfileStatus = "30";
        }
        if (tranfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING TRANSACTION FILE");
            ioStatus.putAlpha(0, 2, tranfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1000-TCATBALF-GET-NEXT.
    private void p1000TcatbalfGetNext() throws Exception {
        // READ TCATBAL-FILE INTO TRAN-CAT-BAL-RECORD
        tcatbalfStatus = tcatbalFile.next(fdTranCatBalRecord);
        if (tcatbalfStatus.equals("00")) {
            tranCatBalRecord.copyFrom(fdTranCatBalRecord);
        }
        if (tcatbalfStatus.equals("00")) {
            applResult = 0;
        } else {
            if (tcatbalfStatus.equals("10")) {
                applResult = 16;
            } else {
                applResult = 12;
            }
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            if (applResult == 16) {
                endOfFile = "Y";
            } else {
                Display.line("ERROR READING TRANSACTION CATEGORY FILE");
                ioStatus.putAlpha(0, 2, tcatbalfStatus);
                p9910DisplayIoStatus();
                p9999AbendProgram();
            }
        }
    }

    // 1050-UPDATE-ACCOUNT.
    private void p1050UpdateAccount() throws Exception {
        // RULE R4
        BigDecimal newBal = accountRecord.getZoned(12, 12, 2, true)
                .add(wsMiscVars.getZoned(22, 11, 2, true));
        accountRecord.putZoned(12, 12, 2, true, newBal);
        // MOVE 0 TO ACCT-CURR-CYC-CREDIT / ACCT-CURR-CYC-DEBIT
        Zoned.move(accountRecord.bytes(), 78, 12, 2, true, new BigDecimal("0"));
        Zoned.move(accountRecord.bytes(), 90, 12, 2, true, new BigDecimal("0"));

        // RULE R5
        fdAcctfileRec.copyFrom(accountRecord);
        acctfileStatus = acctFile.rewrite(fdAcctfileRec);
        if (acctfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR RE-WRITING ACCOUNT FILE");
            ioStatus.putAlpha(0, 2, acctfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1100-GET-ACCT-DATA.
    private void p1100GetAcctData() throws Exception {
        // READ ACCOUNT-FILE INTO ACCOUNT-RECORD
        acctfileStatus = acctFile.read(fdAcctfileRec.get(0, 11), fdAcctfileRec);
        if (acctfileStatus.equals("00")) {
            accountRecord.copyFrom(fdAcctfileRec);
        } else if (acctfileStatus.equals("23")) {
            // INVALID KEY
            Display.line("ACCOUNT NOT FOUND: ", Display.zoned(fdAcctfileRec.bytes(), 0, 11, false));
        }
        if (acctfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR READING ACCOUNT FILE");
            ioStatus.putAlpha(0, 2, acctfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1110-GET-XREF-DATA.
    private void p1110GetXrefData() throws Exception {
        // READ XREF-FILE INTO CARD-XREF-RECORD KEY IS FD-XREF-ACCT-ID
        xreffileStatus = xrefFile.readAlt(fdXrefileRec.get(25, 11), fdXrefileRec);
        if (xreffileStatus.equals("00")) {
            cardXrefRecord.copyFrom(fdXrefileRec);
        } else if (xreffileStatus.equals("23")) {
            // INVALID KEY
            Display.line("ACCOUNT NOT FOUND: ", Display.zoned(fdXrefileRec.bytes(), 25, 11, false));
        }
        if (xreffileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR READING XREF FILE");
            ioStatus.putAlpha(0, 2, xreffileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1200-GET-INTEREST-RATE.
    private void p1200GetInterestRate() throws Exception {
        // READ DISCGRP-FILE INTO DIS-GROUP-RECORD
        discgrpStatus = discgrpFile.read(fdDiscgrpRec.get(0, 16), fdDiscgrpRec);
        if (discgrpStatus.equals("00")) {
            disGroupRecord.copyFrom(fdDiscgrpRec);
        } else if (discgrpStatus.equals("23")) {
            // INVALID KEY
            Display.line("DISCLOSURE GROUP RECORD MISSING");
            Display.line("TRY WITH DEFAULT GROUP CODE");
        }
        if (discgrpStatus.equals("00") || discgrpStatus.equals("23")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR READING DISCLOSURE GROUP FILE");
            ioStatus.putAlpha(0, 2, discgrpStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
        // RULE R6
        if (discgrpStatus.equals("23")) {
            fdDiscgrpRec.putAlpha(0, 10, "DEFAULT");
            p1200AGetDefaultIntRate();
        }
    }

    // 1200-A-GET-DEFAULT-INT-RATE.
    private void p1200AGetDefaultIntRate() throws Exception {
        // READ DISCGRP-FILE INTO DIS-GROUP-RECORD (no INVALID KEY clause)
        discgrpStatus = discgrpFile.read(fdDiscgrpRec.get(0, 16), fdDiscgrpRec);
        if (discgrpStatus.equals("00")) {
            disGroupRecord.copyFrom(fdDiscgrpRec);
        }
        if (discgrpStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR READING DEFAULT DISCLOSURE GROUP");
            ioStatus.putAlpha(0, 2, discgrpStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1300-COMPUTE-INTEREST.
    private void p1300ComputeInterest() throws Exception {
        // RULE R7
        BigDecimal tranCatBal = tranCatBalRecord.getZoned(17, 11, 2, true);
        BigDecimal disIntRate = disGroupRecord.getZoned(16, 6, 2, true);
        BigDecimal monthly = Num.div(tranCatBal.multiply(disIntRate), new BigDecimal("1200"));
        wsMiscVars.putZoned(11, 11, 2, true, monthly);

        // RULE R8
        BigDecimal total = wsMiscVars.getZoned(22, 11, 2, true)
                .add(wsMiscVars.getZoned(11, 11, 2, true));
        wsMiscVars.putZoned(22, 11, 2, true, total);

        p1300BWriteTx();
    }

    // 1300-B-WRITE-TX.
    private void p1300BWriteTx() throws Exception {
        // ADD 1 TO WS-TRANID-SUFFIX
        wsCounters.putUnsigned(9, 6, wsCounters.getUnsigned(9, 6) + 1);

        // RULE R9
        Str.delimitedBySize(tranRecord, 0, 16,
                Alpha.get(externalParms.bytes(), 2, 10),
                wsCounters.getAlpha(9, 6));

        tranRecord.putAlpha(16, 2, "01");
        // MOVE '05' TO TRAN-CAT-CD (digit literal to numeric: numeric move)
        Zoned.move(tranRecord.bytes(), 18, 4, 0, false, new BigDecimal("05"));
        tranRecord.putAlpha(22, 10, "System");

        // RULE R10
        Str.delimitedBySize(tranRecord, 32, 100, "Int. for a/c ", accountRecord.getAlpha(0, 11));

        // MOVE WS-MONTHLY-INT TO TRAN-AMT
        tranRecord.moveZoned(132, 11, 2, true, wsMiscVars, 11, 11, 2, true);
        // MOVE 0 TO TRAN-MERCHANT-ID
        Zoned.move(tranRecord.bytes(), 143, 9, 0, false, new BigDecimal("0"));
        tranRecord.putAlpha(152, 50, "");
        tranRecord.putAlpha(202, 50, "");
        tranRecord.putAlpha(252, 10, "");
        tranRecord.putAlpha(262, 16, cardXrefRecord.get(0, 16));
        zGetDb2FormatTimestamp();
        tranRecord.putAlpha(278, 26, db2FormatTs.get(0, 26));
        tranRecord.putAlpha(304, 26, db2FormatTs.get(0, 26));

        // RULE R11
        fdTranfileRec.copyFrom(tranRecord);
        try {
            transactWriter.write(fdTranfileRec.copyOut());
            tranfileStatus = "00";
        } catch (IOException e) {
            // ASSUMPTION: an OS-level write failure maps to status 30
            tranfileStatus = "30";
        }
        if (tranfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR WRITING TRANSACTION RECORD");
            ioStatus.putAlpha(0, 2, tranfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1400-COMPUTE-FEES.
    private void p1400ComputeFees() {
        // EXIT (empty paragraph)
    }

    // 9000-TCATBALF-CLOSE.
    private void p9000TcatbalfClose() throws Exception {
        applResult = 8;
        // CLOSE TCATBAL-FILE
        tcatbalfStatus = "00";
        if (tcatbalfStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING TRANSACTION BALANCE FILE");
            ioStatus.putAlpha(0, 2, tcatbalfStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 9100-XREFFILE-CLOSE.
    private void p9100XreffileClose() throws Exception {
        applResult = 8;
        // CLOSE XREF-FILE
        xreffileStatus = "00";
        if (xreffileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING CROSS REF FILE");
            ioStatus.putAlpha(0, 2, xreffileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 9200-DISCGRP-CLOSE.
    private void p9200DiscgrpClose() throws Exception {
        applResult = 8;
        // CLOSE DISCGRP-FILE
        discgrpStatus = "00";
        if (discgrpStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING DISCLOSURE GROUP FILE");
            ioStatus.putAlpha(0, 2, discgrpStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 9300-ACCTFILE-CLOSE.
    private void p9300AcctfileClose() throws Exception {
        applResult = 8;
        // CLOSE ACCOUNT-FILE (final state unloaded by the harness after the program ends)
        acctfileStatus = "00";
        if (acctfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING ACCOUNT FILE");
            ioStatus.putAlpha(0, 2, acctfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 9400-TRANFILE-CLOSE.
    private void p9400TranfileClose() throws Exception {
        applResult = 8;
        // CLOSE TRANSACT-FILE
        try {
            transactWriter.close();
            transactWriter = null;
            tranfileStatus = "00";
        } catch (IOException e) {
            // ASSUMPTION: an OS-level close failure maps to status 30
            tranfileStatus = "30";
        }
        if (tranfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING TRANSACTION FILE");
            ioStatus.putAlpha(0, 2, tranfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // Z-GET-DB2-FORMAT-TIMESTAMP.
    private void zGetDb2FormatTimestamp() {
        // MOVE FUNCTION CURRENT-DATE TO COBOL-TS
        cobolTs.putAlpha(0, 21, currentDate());
        db2FormatTs.putAlpha(0, 4, cobolTs.get(0, 4));     // DB2-YYYY
        db2FormatTs.putAlpha(5, 2, cobolTs.get(4, 2));     // DB2-MM
        db2FormatTs.putAlpha(8, 2, cobolTs.get(6, 2));     // DB2-DD
        db2FormatTs.putAlpha(11, 2, cobolTs.get(8, 2));    // DB2-HH
        db2FormatTs.putAlpha(14, 2, cobolTs.get(10, 2));   // DB2-MIN
        db2FormatTs.putAlpha(17, 2, cobolTs.get(12, 2));   // DB2-SS
        db2FormatTs.moveFromAlpha(20, 2, 0, false, cobolTs.get(14, 2)); // DB2-MIL PIC 9(002)
        db2FormatTs.putAlpha(22, 4, "0000");               // DB2-REST
        db2FormatTs.putAlpha(4, 1, "-");
        db2FormatTs.putAlpha(7, 1, "-");
        db2FormatTs.putAlpha(10, 1, "-");
        db2FormatTs.putAlpha(13, 1, ".");
        db2FormatTs.putAlpha(16, 1, ".");
        db2FormatTs.putAlpha(19, 1, ".");
    }

    /** FUNCTION CURRENT-DATE: YYYYMMDDHHMMSShh+hhmm (21 characters). */
    private static String currentDate() {
        OffsetDateTime now = OffsetDateTime.now();
        int offSec = now.getOffset().getTotalSeconds();
        char sign = offSec < 0 ? '-' : '+';
        int abs = offSec < 0 ? -offSec : offSec;
        int offH = abs / 3600;
        int offM = (abs % 3600) / 60;
        int hundredths = now.getNano() / 10_000_000;
        return String.format("%04d%02d%02d%02d%02d%02d%02d%c%02d%02d",
                now.getYear(), now.getMonthValue(), now.getDayOfMonth(),
                now.getHour(), now.getMinute(), now.getSecond(), hundredths,
                sign, offH, offM);
    }

    // 9999-ABEND-PROGRAM.
    private void p9999AbendProgram() {
        Display.line("ABENDING PROGRAM");
        timing = 0;
        abcode = 999;
        // CALL 'CEE3ABD' USING ABCODE, TIMING
        List<AutoCloseable> open = new ArrayList<>();
        if (transactWriter != null) {
            open.add(transactWriter);
        }
        final IndexedFile acct = acctFile;
        final Path out = acctOutPath;
        open.add(() -> acct.writeFixed(out));
        Abend.cee3abd(abcode, open.toArray(new AutoCloseable[0]));
    }

    // 9910-DISPLAY-IO-STATUS.
    private void p9910DisplayIoStatus() {
        byte[] io = ioStatus.bytes();
        boolean numeric = isDigit(io[0]) && isDigit(io[1]);
        if (!numeric || io[0] == '9') {
            // MOVE IO-STAT1 TO IO-STATUS-04(1:1)
            ioStatus04.bytes()[0] = io[0];
            // MOVE 0 TO TWO-BYTES-BINARY
            twoBytesBinary.fill((byte) 0);
            // MOVE IO-STAT2 TO TWO-BYTES-RIGHT
            twoBytesBinary.bytes()[1] = io[1];
            // MOVE TWO-BYTES-BINARY TO IO-STATUS-0403 (big-endian binary)
            byte[] tb = twoBytesBinary.bytes();
            long v = ((tb[0] & 0xFFL) << 8) | (tb[1] & 0xFFL);
            Zoned.move(ioStatus04.bytes(), 1, 3, 0, false, BigDecimal.valueOf(v));
            Display.line("FILE STATUS IS: NNNN", ioStatus04);
        } else {
            ioStatus04.putAlpha(0, 4, "0000");
            ioStatus04.putAlpha(2, 2, ioStatus.get(0, 2));
            Display.line("FILE STATUS IS: NNNN", ioStatus04);
        }
    }

    private static boolean isDigit(byte b) {
        return b >= '0' && b <= '9';
    }
}
