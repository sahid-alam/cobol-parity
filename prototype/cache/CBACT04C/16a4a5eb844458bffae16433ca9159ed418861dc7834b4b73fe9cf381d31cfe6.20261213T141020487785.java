package com.cobolparity.app;

import com.cobolparity.runtime.Abend;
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
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class Cbact04c {

    private Cbact04c() {
    }

    // ---------------------------------------------------------------
    // FILE SECTION: FD record buffers
    // ---------------------------------------------------------------
    /** FD-TRAN-CAT-BAL-RECORD (50 bytes). */
    private static final CobRecord fdTranCatBalRecord = new CobRecord(50);
    /** FD-XREFFILE-REC (50 bytes). */
    private static final CobRecord fdXrefFileRec = new CobRecord(50);
    /** FD-DISCGRP-REC (50 bytes). */
    private static final CobRecord fdDiscgrpRec = new CobRecord(50);
    /** FD-ACCTFILE-REC (300 bytes). */
    private static final CobRecord fdAcctFileRec = new CobRecord(300);
    /** FD-TRANFILE-REC (350 bytes). */
    private static final CobRecord fdTranFileRec = new CobRecord(350);

    // Files
    private static IndexedFile tcatbalFile;   // TCATBAL-FILE
    private static IndexedFile xrefFile;      // XREF-FILE
    private static IndexedFile accountFile;   // ACCOUNT-FILE (I-O)
    private static IndexedFile discgrpFile;   // DISCGRP-FILE
    private static FixedWriter transactFile;  // TRANSACT-FILE
    private static Path acctOutPath;

    // ---------------------------------------------------------------
    // WORKING-STORAGE SECTION
    // ---------------------------------------------------------------
    /** TRAN-CAT-BAL-RECORD (50 bytes). */
    private static final CobRecord tranCatBalRecord = new CobRecord(50);
    /** TCATBALF-STATUS. */
    private static String tcatbalfStatus = "\0\0";
    /** CARD-XREF-RECORD (50 bytes). */
    private static final CobRecord cardXrefRecord = new CobRecord(50);
    /** XREFFILE-STATUS. */
    private static String xreffileStatus = "\0\0";
    /** DIS-GROUP-RECORD (50 bytes). */
    private static final CobRecord disGroupRecord = new CobRecord(50);
    /** DISCGRP-STATUS. */
    private static String discgrpStatus = "\0\0";
    /** ACCOUNT-RECORD (300 bytes). */
    private static final CobRecord accountRecord = new CobRecord(300);
    /** ACCTFILE-STATUS. */
    private static String acctfileStatus = "\0\0";
    /** TRAN-RECORD (350 bytes). */
    private static final CobRecord tranRecord = new CobRecord(350);
    /** TRANFILE-STATUS. */
    private static String tranfileStatus = "\0\0";
    /** IO-STATUS (IO-STAT1, IO-STAT2). */
    private static final CobRecord ioStatus = new CobRecord(2);
    /** TWO-BYTES-BINARY PIC 9(4) BINARY, redefined by TWO-BYTES-ALPHA. */
    private static final CobRecord twoBytesBinary = new CobRecord(2);
    /** IO-STATUS-04: IO-STATUS-0401 PIC 9 VALUE 0, IO-STATUS-0403 PIC 999 VALUE 0. */
    private static final CobRecord ioStatus04 = new CobRecord(4);
    /** APPL-RESULT PIC S9(9) COMP; 88 APPL-AOK 0, 88 APPL-EOF 16. */
    private static int applResult = 0;
    /** END-OF-FILE PIC X(01) VALUE 'N'. */
    private static String endOfFile = "N";
    /** ABCODE PIC S9(9) BINARY. */
    private static int abcode = 0;
    /** TIMING PIC S9(9) BINARY. */
    private static int timing = 0;
    /** COBOL-TS (21 bytes). */
    private static final CobRecord cobolTs = new CobRecord(21);
    /** DB2-FORMAT-TS PIC X(26) and its REDEFINES. */
    private static final CobRecord db2FormatTs = new CobRecord(26);
    /** WS-MISC-VARS: WS-LAST-ACCT-NUM(0,11) WS-MONTHLY-INT(11,11) WS-TOTAL-INT(22,11) WS-FIRST-TIME(33,1). */
    private static final CobRecord wsMiscVars = new CobRecord(34);
    /** WS-COUNTERS: WS-RECORD-COUNT(0,9) WS-TRANID-SUFFIX(9,6). */
    private static final CobRecord wsCounters = new CobRecord(15);

    // LINKAGE SECTION
    /** EXTERNAL-PARMS: PARM-LENGTH S9(4) COMP (0,2), PARM-DATE X(10) (2,10). */
    private static final CobRecord externalParms = new CobRecord(12);

    static {
        // IO-STATUS-04 VALUE 0 / VALUE 0
        Zoned.move(ioStatus04.bytes(), 0, 1, 0, false, "0");
        Zoned.move(ioStatus04.bytes(), 1, 3, 0, false, "0");
        // WS-LAST-ACCT-NUM VALUE SPACES
        wsMiscVars.putAlpha(0, 11, "");
        // WS-FIRST-TIME VALUE 'Y'
        wsMiscVars.putAlpha(33, 1, "Y");
        // WS-RECORD-COUNT VALUE 0, WS-TRANID-SUFFIX VALUE 0
        Zoned.move(wsCounters.bytes(), 0, 9, 0, false, "0");
        Zoned.move(wsCounters.bytes(), 9, 6, 0, false, "0");
    }

    public static void main(String[] args) throws Exception {
        // Driver DRV04: PLEN PIC S9(4) COMP VALUE 10; ACCEPT PDATE FROM COMMAND-LINE
        externalParms.bytes()[0] = 0;
        externalParms.bytes()[1] = 10;
        // ASSUMPTION: ACCEPT FROM COMMAND-LINE yields the arguments joined by single spaces,
        // moved into PIC X(10) (padded with spaces / truncated on the right).
        externalParms.putAlpha(2, 10, String.join(" ", args));
        acctOutPath = envPath("ACCTOUT");

        procedureDivision();

        // Harness: unload indexed file acctdata after the program ends.
        if (acctOutPath != null && accountFile != null) {
            accountFile.writeFixed(acctOutPath);
        }
        System.out.flush();
    }

    private static Path envPath(String name) {
        String v = System.getenv(name);
        return v == null ? null : Path.of(v);
    }

    // PROCEDURE DIVISION USING EXTERNAL-PARMS
    private static void procedureDivision() {
        Display.line("START OF EXECUTION OF PROGRAM CBACT04C");
        p0000TcatbalfOpen();
        p0100XreffileOpen();
        p0200DiscgrpOpen();
        p0300AcctfileOpen();
        p0400TranfileOpen();

        while (!"Y".equals(endOfFile)) {
            if ("N".equals(endOfFile)) {
                p1000TcatbalfGetNext();
                if ("N".equals(endOfFile)) {
                    // ADD 1 TO WS-RECORD-COUNT
                    wsCounters.putUnsigned(0, 9, wsCounters.getUnsigned(0, 9) + 1);
                    // DISPLAY TRAN-CAT-BAL-RECORD
                    Display.line(tranCatBalRecord.copyOut());
                    // RULE R1
                    // IF TRANCAT-ACCT-ID NOT= WS-LAST-ACCT-NUM (unsigned zoned vs PIC X, same size: byte compare)
                    if (!Arrays.equals(tranCatBalRecord.bytes(), 0, 11, wsMiscVars.bytes(), 0, 11)) {
                        if (!"Y".equals(wsMiscVars.getAlpha(33, 1))) {
                            p1050UpdateAccount();
                        } else {
                            wsMiscVars.putAlpha(33, 1, "N");
                        }
                        // MOVE 0 TO WS-TOTAL-INT
                        Zoned.move(wsMiscVars.bytes(), 22, 11, 2, true, "0");
                        // MOVE TRANCAT-ACCT-ID TO WS-LAST-ACCT-NUM (unsigned integer to PIC X: digits)
                        wsMiscVars.putAlpha(0, 11, tranCatBalRecord.get(0, 11));
                        // MOVE TRANCAT-ACCT-ID TO FD-ACCT-ID
                        fdAcctFileRec.moveZoned(0, 11, 0, false, tranCatBalRecord, 0, 11, 0, false);
                        p1100GetAcctData();
                        // MOVE TRANCAT-ACCT-ID TO FD-XREF-ACCT-ID
                        fdXrefFileRec.moveZoned(25, 11, 0, false, tranCatBalRecord, 0, 11, 0, false);
                        p1110GetXrefData();
                    }
                    // MOVE ACCT-GROUP-ID TO FD-DIS-ACCT-GROUP-ID
                    fdDiscgrpRec.putAlpha(0, 10, accountRecord.get(112, 10));
                    // MOVE TRANCAT-CD TO FD-DIS-TRAN-CAT-CD
                    fdDiscgrpRec.moveZoned(12, 4, 0, false, tranCatBalRecord, 13, 4, 0, false);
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
                // RULE R3: dead ELSE branch (END-OF-FILE is always 'N' when the body starts)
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

    // 0000-TCATBALF-OPEN
    private static void p0000TcatbalfOpen() {
        applResult = 8;
        // OPEN INPUT TCATBAL-FILE
        try {
            Path p = envPath("TCATBALF");
            if (p == null) {
                throw new IOException("TCATBALF not set");
            }
            tcatbalFile = IndexedFile.load(p, 50, 0, 17);
            tcatbalfStatus = "00";
        } catch (IOException e) {
            // ASSUMPTION: a missing/unreadable input file maps to OPEN status 35.
            tcatbalfStatus = "35";
        }
        if ("00".equals(tcatbalfStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING TRANSACTION CATEGORY BALANCE");
            setIoStatus(tcatbalfStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 0100-XREFFILE-OPEN
    private static void p0100XreffileOpen() {
        applResult = 8;
        // OPEN INPUT XREF-FILE
        try {
            Path p = envPath("XREFFILE");
            if (p == null) {
                throw new IOException("XREFFILE not set");
            }
            // ASSUMPTION: the alternate key is loaded WITH DUPLICATES; a READ by alternate key returns
            // the first record written with that key either way, and XREF-FILE is input only.
            xrefFile = IndexedFile.load(p, 50, 0, 16, 25, 11);
            xreffileStatus = "00";
        } catch (IOException e) {
            // ASSUMPTION: a missing/unreadable input file maps to OPEN status 35.
            xreffileStatus = "35";
        }
        if ("00".equals(xreffileStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING CROSS REF FILE", xreffileStatus);
            setIoStatus(xreffileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 0200-DISCGRP-OPEN
    private static void p0200DiscgrpOpen() {
        applResult = 8;
        // OPEN INPUT DISCGRP-FILE
        try {
            Path p = envPath("DISCGRP");
            if (p == null) {
                throw new IOException("DISCGRP not set");
            }
            discgrpFile = IndexedFile.load(p, 50, 0, 16);
            discgrpStatus = "00";
        } catch (IOException e) {
            // ASSUMPTION: a missing/unreadable input file maps to OPEN status 35.
            discgrpStatus = "35";
        }
        if ("00".equals(discgrpStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING DALY REJECTS FILE");
            setIoStatus(discgrpStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 0300-ACCTFILE-OPEN
    private static void p0300AcctfileOpen() {
        applResult = 8;
        // OPEN I-O ACCOUNT-FILE
        try {
            Path p = envPath("ACCTFILE");
            if (p == null) {
                throw new IOException("ACCTFILE not set");
            }
            accountFile = IndexedFile.load(p, 300, 0, 11);
            acctfileStatus = "00";
        } catch (IOException e) {
            // ASSUMPTION: a missing/unreadable input file maps to OPEN status 35.
            acctfileStatus = "35";
        }
        if ("00".equals(acctfileStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING ACCOUNT MASTER FILE");
            setIoStatus(acctfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 0400-TRANFILE-OPEN
    private static void p0400TranfileOpen() {
        applResult = 8;
        // OPEN OUTPUT TRANSACT-FILE
        try {
            Path p = envPath("TRANSACT");
            if (p == null) {
                throw new IOException("TRANSACT not set");
            }
            transactFile = new FixedWriter(p, 350);
            tranfileStatus = "00";
        } catch (IOException e) {
            // ASSUMPTION: an OPEN OUTPUT failure maps to status 30.
            tranfileStatus = "30";
        }
        if ("00".equals(tranfileStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING TRANSACTION FILE");
            setIoStatus(tranfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1000-TCATBALF-GET-NEXT
    private static void p1000TcatbalfGetNext() {
        // READ TCATBAL-FILE INTO TRAN-CAT-BAL-RECORD
        tcatbalfStatus = tcatbalFile.next(fdTranCatBalRecord);
        if ("00".equals(tcatbalfStatus)) {
            tranCatBalRecord.copyFrom(fdTranCatBalRecord);
        }
        if ("00".equals(tcatbalfStatus)) {
            applResult = 0;
        } else {
            if ("10".equals(tcatbalfStatus)) {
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
                setIoStatus(tcatbalfStatus);
                p9910DisplayIoStatus();
                p9999AbendProgram();
            }
        }
    }

    // 1050-UPDATE-ACCOUNT
    private static void p1050UpdateAccount() {
        // RULE R4: ADD WS-TOTAL-INT TO ACCT-CURR-BAL
        BigDecimal totalInt = wsMiscVars.getZoned(22, 11, 2, true);
        BigDecimal currBal = accountRecord.getZoned(12, 12, 2, true);
        accountRecord.putZoned(12, 12, 2, true, currBal.add(totalInt));
        // MOVE 0 TO ACCT-CURR-CYC-CREDIT
        Zoned.move(accountRecord.bytes(), 78, 12, 2, true, "0");
        // MOVE 0 TO ACCT-CURR-CYC-DEBIT
        Zoned.move(accountRecord.bytes(), 90, 12, 2, true, "0");

        // RULE R5: REWRITE FD-ACCTFILE-REC FROM ACCOUNT-RECORD
        fdAcctFileRec.copyFrom(accountRecord);
        acctfileStatus = accountFile.rewrite(fdAcctFileRec);
        if ("00".equals(acctfileStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR RE-WRITING ACCOUNT FILE");
            setIoStatus(acctfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1100-GET-ACCT-DATA
    private static void p1100GetAcctData() {
        // READ ACCOUNT-FILE INTO ACCOUNT-RECORD
        acctfileStatus = accountFile.read(fdAcctFileRec.get(0, 11), fdAcctFileRec);
        if ("00".equals(acctfileStatus)) {
            accountRecord.copyFrom(fdAcctFileRec);
        } else if (acctfileStatus.startsWith("2")) {
            // INVALID KEY
            Display.line("ACCOUNT NOT FOUND: ", Display.zoned(fdAcctFileRec.bytes(), 0, 11, false));
        }
        if ("00".equals(acctfileStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR READING ACCOUNT FILE");
            setIoStatus(acctfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1110-GET-XREF-DATA
    private static void p1110GetXrefData() {
        // READ XREF-FILE INTO CARD-XREF-RECORD KEY IS FD-XREF-ACCT-ID
        xreffileStatus = xrefFile.readAlt(fdXrefFileRec.get(25, 11), fdXrefFileRec);
        if ("00".equals(xreffileStatus)) {
            cardXrefRecord.copyFrom(fdXrefFileRec);
        } else if (xreffileStatus.startsWith("2")) {
            // INVALID KEY
            Display.line("ACCOUNT NOT FOUND: ", Display.zoned(fdXrefFileRec.bytes(), 25, 11, false));
        }
        if ("00".equals(xreffileStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR READING XREF FILE");
            setIoStatus(xreffileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1200-GET-INTEREST-RATE
    private static void p1200GetInterestRate() {
        // READ DISCGRP-FILE INTO DIS-GROUP-RECORD
        discgrpStatus = discgrpFile.read(fdDiscgrpRec.get(0, 16), fdDiscgrpRec);
        if ("00".equals(discgrpStatus)) {
            disGroupRecord.copyFrom(fdDiscgrpRec);
        } else if (discgrpStatus.startsWith("2")) {
            // INVALID KEY
            Display.line("DISCLOSURE GROUP RECORD MISSING");
            Display.line("TRY WITH DEFAULT GROUP CODE");
        }
        if ("00".equals(discgrpStatus) || "23".equals(discgrpStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR READING DISCLOSURE GROUP FILE");
            setIoStatus(discgrpStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
        // RULE R6
        if ("23".equals(discgrpStatus)) {
            fdDiscgrpRec.putAlpha(0, 10, "DEFAULT");
            p1200AGetDefaultIntRate();
        }
    }

    // 1200-A-GET-DEFAULT-INT-RATE
    private static void p1200AGetDefaultIntRate() {
        // READ DISCGRP-FILE INTO DIS-GROUP-RECORD (no INVALID KEY clause; FILE STATUS is declared,
        // so execution continues on 23)
        discgrpStatus = discgrpFile.read(fdDiscgrpRec.get(0, 16), fdDiscgrpRec);
        if ("00".equals(discgrpStatus)) {
            disGroupRecord.copyFrom(fdDiscgrpRec);
        }
        if ("00".equals(discgrpStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR READING DEFAULT DISCLOSURE GROUP");
            setIoStatus(discgrpStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1300-COMPUTE-INTEREST
    private static void p1300ComputeInterest() {
        // RULE R7: COMPUTE WS-MONTHLY-INT = ( TRAN-CAT-BAL * DIS-INT-RATE) / 1200
        BigDecimal tranCatBal = tranCatBalRecord.getZoned(17, 11, 2, true);
        BigDecimal disIntRate = disGroupRecord.getZoned(16, 6, 2, true);
        BigDecimal monthly = Num.div(tranCatBal.multiply(disIntRate), new BigDecimal("1200"));
        wsMiscVars.putZoned(11, 11, 2, true, monthly);

        // RULE R8: ADD WS-MONTHLY-INT TO WS-TOTAL-INT
        BigDecimal monthlyStored = wsMiscVars.getZoned(11, 11, 2, true);
        BigDecimal totalInt = wsMiscVars.getZoned(22, 11, 2, true);
        wsMiscVars.putZoned(22, 11, 2, true, totalInt.add(monthlyStored));
        p1300BWriteTx();
    }

    // 1300-B-WRITE-TX
    private static void p1300BWriteTx() {
        // ADD 1 TO WS-TRANID-SUFFIX
        wsCounters.putUnsigned(9, 6, wsCounters.getUnsigned(9, 6) + 1);

        // RULE R9: STRING PARM-DATE, WS-TRANID-SUFFIX DELIMITED BY SIZE INTO TRAN-ID
        Str.delimitedBySize(tranRecord, 0, 16, externalParms.getAlpha(2, 10), wsCounters.getAlpha(9, 6));

        // MOVE '01' TO TRAN-TYPE-CD
        tranRecord.putAlpha(16, 2, "01");
        // MOVE '05' TO TRAN-CAT-CD (digit-only alphanumeric literal to numeric: numeric move of 5)
        Zoned.move(tranRecord.bytes(), 18, 4, 0, false, new BigDecimal("05"));
        // MOVE 'System' TO TRAN-SOURCE
        tranRecord.putAlpha(22, 10, "System");
        // RULE R10: STRING 'Int. for a/c ', ACCT-ID DELIMITED BY SIZE INTO TRAN-DESC
        Str.delimitedBySize(tranRecord, 32, 100, "Int. for a/c ", accountRecord.getAlpha(0, 11));
        // MOVE WS-MONTHLY-INT TO TRAN-AMT
        tranRecord.moveZoned(132, 11, 2, true, wsMiscVars, 11, 11, 2, true);
        // MOVE 0 TO TRAN-MERCHANT-ID
        Zoned.move(tranRecord.bytes(), 143, 9, 0, false, "0");
        // MOVE SPACES TO TRAN-MERCHANT-NAME / CITY / ZIP
        tranRecord.putAlpha(152, 50, "");
        tranRecord.putAlpha(202, 50, "");
        tranRecord.putAlpha(252, 10, "");
        // MOVE XREF-CARD-NUM TO TRAN-CARD-NUM
        tranRecord.putAlpha(262, 16, cardXrefRecord.get(0, 16));
        zGetDb2FormatTimestamp();
        // MOVE DB2-FORMAT-TS TO TRAN-ORIG-TS / TRAN-PROC-TS
        tranRecord.putAlpha(278, 26, db2FormatTs.get(0, 26));
        tranRecord.putAlpha(304, 26, db2FormatTs.get(0, 26));

        // RULE R11: WRITE FD-TRANFILE-REC FROM TRAN-RECORD
        fdTranFileRec.copyFrom(tranRecord);
        try {
            transactFile.write(fdTranFileRec);
            tranfileStatus = "00";
        } catch (IOException e) {
            // ASSUMPTION: a WRITE I/O failure maps to status 30.
            tranfileStatus = "30";
        }
        if ("00".equals(tranfileStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR WRITING TRANSACTION RECORD");
            setIoStatus(tranfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1400-COMPUTE-FEES
    private static void p1400ComputeFees() {
        // EXIT (nothing to do)
    }

    // 9000-TCATBALF-CLOSE
    private static void p9000TcatbalfClose() {
        applResult = 8;
        // CLOSE TCATBAL-FILE
        tcatbalfStatus = "00";
        if ("00".equals(tcatbalfStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING TRANSACTION BALANCE FILE");
            setIoStatus(tcatbalfStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 9100-XREFFILE-CLOSE
    private static void p9100XreffileClose() {
        applResult = 8;
        // CLOSE XREF-FILE
        xreffileStatus = "00";
        if ("00".equals(xreffileStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING CROSS REF FILE");
            setIoStatus(xreffileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 9200-DISCGRP-CLOSE
    private static void p9200DiscgrpClose() {
        applResult = 8;
        // CLOSE DISCGRP-FILE
        discgrpStatus = "00";
        if ("00".equals(discgrpStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING DISCLOSURE GROUP FILE");
            setIoStatus(discgrpStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 9300-ACCTFILE-CLOSE
    private static void p9300AcctfileClose() {
        applResult = 8;
        // CLOSE ACCOUNT-FILE (the final state is unloaded by the harness after the run)
        acctfileStatus = "00";
        if ("00".equals(acctfileStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING ACCOUNT FILE");
            setIoStatus(acctfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 9400-TRANFILE-CLOSE
    private static void p9400TranfileClose() {
        applResult = 8;
        // CLOSE TRANSACT-FILE
        try {
            FixedWriter w = transactFile;
            transactFile = null;
            w.close();
            tranfileStatus = "00";
        } catch (IOException e) {
            // ASSUMPTION: a CLOSE I/O failure maps to status 30.
            tranfileStatus = "30";
        }
        if ("00".equals(tranfileStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applResult == 0) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING TRANSACTION FILE");
            setIoStatus(tranfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // Z-GET-DB2-FORMAT-TIMESTAMP
    private static void zGetDb2FormatTimestamp() {
        // MOVE FUNCTION CURRENT-DATE TO COBOL-TS  (YYYYMMDDHHMMSShh+hhmm)
        ZonedDateTime now = ZonedDateTime.now();
        int offSec = now.getOffset().getTotalSeconds();
        int absOff = Math.abs(offSec);
        String cur = String.format("%04d%02d%02d%02d%02d%02d%02d%c%02d%02d",
                now.getYear(), now.getMonthValue(), now.getDayOfMonth(),
                now.getHour(), now.getMinute(), now.getSecond(),
                now.getNano() / 10_000_000,
                offSec < 0 ? '-' : '+', absOff / 3600, (absOff % 3600) / 60);
        cobolTs.putAlpha(0, 21, cur);
        // MOVE COB-YYYY TO DB2-YYYY
        db2FormatTs.putAlpha(0, 4, cobolTs.get(0, 4));
        // MOVE COB-MM TO DB2-MM
        db2FormatTs.putAlpha(5, 2, cobolTs.get(4, 2));
        // MOVE COB-DD TO DB2-DD
        db2FormatTs.putAlpha(8, 2, cobolTs.get(6, 2));
        // MOVE COB-HH TO DB2-HH
        db2FormatTs.putAlpha(11, 2, cobolTs.get(8, 2));
        // MOVE COB-MIN TO DB2-MIN
        db2FormatTs.putAlpha(14, 2, cobolTs.get(10, 2));
        // MOVE COB-SS TO DB2-SS
        db2FormatTs.putAlpha(17, 2, cobolTs.get(12, 2));
        // MOVE COB-MIL TO DB2-MIL (PIC X(2) to PIC 9(2))
        db2FormatTs.moveFromAlpha(20, 2, 0, false, cobolTs.get(14, 2));
        // MOVE '0000' TO DB2-REST
        db2FormatTs.putAlpha(22, 4, "0000");
        // MOVE '-' TO DB2-STREEP-1 DB2-STREEP-2 DB2-STREEP-3
        db2FormatTs.putAlpha(4, 1, "-");
        db2FormatTs.putAlpha(7, 1, "-");
        db2FormatTs.putAlpha(10, 1, "-");
        // MOVE '.' TO DB2-DOT-1 DB2-DOT-2 DB2-DOT-3
        db2FormatTs.putAlpha(13, 1, ".");
        db2FormatTs.putAlpha(16, 1, ".");
        db2FormatTs.putAlpha(19, 1, ".");
    }

    // 9999-ABEND-PROGRAM
    private static void p9999AbendProgram() {
        Display.line("ABENDING PROGRAM");
        timing = 0;
        abcode = 999;
        // CALL 'CEE3ABD' USING ABCODE, TIMING
        Abend.cee3abd(abcode, openResources());
    }

    /** Open outputs to close on the abend path, in order: TRANSACT, then the acctdata unload. */
    private static AutoCloseable[] openResources() {
        List<AutoCloseable> open = new ArrayList<>();
        if (transactFile != null) {
            open.add(transactFile);
        }
        if (acctOutPath != null) {
            final Path out = acctOutPath;
            if (accountFile != null) {
                final IndexedFile f = accountFile;
                open.add(() -> f.writeFixed(out));
            } else {
                // ASSUMPTION: abend before ACCOUNT-FILE was opened: the harness still unloads the
                // indexed file, which then holds its initial contents.
                final Path in = envPath("ACCTFILE");
                if (in != null) {
                    open.add(() -> IndexedFile.load(in, 300, 0, 11).writeFixed(out));
                }
            }
        }
        return open.toArray(new AutoCloseable[0]);
    }

    // 9910-DISPLAY-IO-STATUS
    private static void p9910DisplayIoStatus() {
        byte[] io = ioStatus.bytes();
        if (!isNumeric(io) || io[0] == (byte) '9') {
            // MOVE IO-STAT1 TO IO-STATUS-04(1:1)
            ioStatus04.bytes()[0] = io[0];
            // MOVE 0 TO TWO-BYTES-BINARY
            twoBytesBinary.bytes()[0] = 0;
            twoBytesBinary.bytes()[1] = 0;
            // MOVE IO-STAT2 TO TWO-BYTES-RIGHT
            twoBytesBinary.bytes()[1] = io[1];
            // MOVE TWO-BYTES-BINARY TO IO-STATUS-0403 (big-endian binary)
            int v = ((twoBytesBinary.bytes()[0] & 0xFF) << 8) | (twoBytesBinary.bytes()[1] & 0xFF);
            Zoned.move(ioStatus04.bytes(), 1, 3, 0, false, new BigDecimal(Integer.toString(v)));
            Display.line("FILE STATUS IS: NNNN", ioStatus04.copyOut());
        } else {
            // MOVE '0000' TO IO-STATUS-04
            ioStatus04.putAlpha(0, 4, "0000");
            // MOVE IO-STATUS TO IO-STATUS-04(3:2)
            ioStatus04.bytes()[2] = io[0];
            ioStatus04.bytes()[3] = io[1];
            Display.line("FILE STATUS IS: NNNN", ioStatus04.copyOut());
        }
    }

    /** MOVE xxx-STATUS TO IO-STATUS (group move of 2 bytes). */
    private static void setIoStatus(String status) {
        ioStatus.putAlpha(0, 2, status);
    }

    /** Class test NUMERIC on an alphanumeric item: every byte a digit. */
    private static boolean isNumeric(byte[] b) {
        for (byte x : b) {
            if (x < (byte) '0' || x > (byte) '9') {
                return false;
            }
        }
        return true;
    }
}
