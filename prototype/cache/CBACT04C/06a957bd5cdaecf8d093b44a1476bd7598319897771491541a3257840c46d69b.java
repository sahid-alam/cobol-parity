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
import java.util.Locale;

/**
 * Translation of COBOL program CBACT04C (interest calculator) to Java 21.
 */
public final class Cbact04c {

    // ------------------------------------------------------------------
    // FILE SECTION: FD record buffers (low-values at start)
    // ------------------------------------------------------------------
    private final CobRecord fdTranCatBalRecord = new CobRecord(50);  // FD-TRAN-CAT-BAL-RECORD
    private final CobRecord fdXrefFileRec = new CobRecord(50);       // FD-XREFFILE-REC
    private final CobRecord fdDiscgrpRec = new CobRecord(50);        // FD-DISCGRP-REC
    private final CobRecord fdAcctFileRec = new CobRecord(300);      // FD-ACCTFILE-REC
    private final CobRecord fdTranFileRec = new CobRecord(350);      // FD-TRANFILE-REC

    // ------------------------------------------------------------------
    // Files
    // ------------------------------------------------------------------
    private IndexedFile tcatbalFile;   // TCATBAL-FILE  (INDEXED, SEQUENTIAL)
    private IndexedFile xrefFile;      // XREF-FILE     (INDEXED, RANDOM, alt key)
    private IndexedFile acctFile;      // ACCOUNT-FILE  (INDEXED, RANDOM, I-O)
    private IndexedFile discgrpFile;   // DISCGRP-FILE  (INDEXED, RANDOM)
    private FixedWriter transactWriter; // TRANSACT-FILE (SEQUENTIAL, OUTPUT)
    private boolean transactOpen = false;
    private Path acctOutPath;

    // ------------------------------------------------------------------
    // WORKING-STORAGE SECTION
    // ------------------------------------------------------------------
    private final CobRecord tranCatBalRecord = new CobRecord(50);  // TRAN-CAT-BAL-RECORD
    private String tcatbalfStatus = "\u0000\u0000";                // TCATBALF-STATUS
    private final CobRecord cardXrefRecord = new CobRecord(50);    // CARD-XREF-RECORD
    private String xreffileStatus = "\u0000\u0000";                // XREFFILE-STATUS
    private final CobRecord disGroupRecord = new CobRecord(50);    // DIS-GROUP-RECORD
    private String discgrpStatus = "\u0000\u0000";                 // DISCGRP-STATUS
    private final CobRecord accountRecord = new CobRecord(300);    // ACCOUNT-RECORD
    private String acctfileStatus = "\u0000\u0000";                // ACCTFILE-STATUS
    private final CobRecord tranRecord = new CobRecord(350);       // TRAN-RECORD
    private String tranfileStatus = "\u0000\u0000";                // TRANFILE-STATUS
    private final CobRecord ioStatus = new CobRecord(2);           // IO-STATUS
    private final CobRecord twoBytesBinary = new CobRecord(2);     // TWO-BYTES-BINARY / TWO-BYTES-ALPHA
    private final CobRecord ioStatus04 = new CobRecord(4);         // IO-STATUS-04
    private int applResult = 0;                                    // APPL-RESULT S9(9) COMP
    private String endOfFile = "N";                                // END-OF-FILE VALUE 'N'
    private int abcode = 0;                                        // ABCODE S9(9) BINARY
    private int timing = 0;                                        // TIMING S9(9) BINARY
    private final CobRecord cobolTs = new CobRecord(21);           // COBOL-TS
    private final CobRecord db2FormatTs = new CobRecord(26);       // DB2-FORMAT-TS
    private final CobRecord wsMiscVars = new CobRecord(34);        // WS-MISC-VARS
    private final CobRecord wsCounters = new CobRecord(15);        // WS-COUNTERS

    // LINKAGE SECTION: EXTERNAL-PARMS (PARM-LENGTH S9(4) COMP, PARM-DATE X(10))
    private final CobRecord externalParms = new CobRecord(12);

    // WS-MISC-VARS offsets
    private static final int WS_LAST_ACCT_NUM = 0;   // X(11)
    private static final int WS_MONTHLY_INT = 11;    // S9(09)V99
    private static final int WS_TOTAL_INT = 22;      // S9(09)V99
    private static final int WS_FIRST_TIME = 33;     // X(01)

    // WS-COUNTERS offsets
    private static final int WS_RECORD_COUNT = 0;    // 9(09)
    private static final int WS_TRANID_SUFFIX = 9;   // 9(06)

    private Cbact04c() {
        // IO-STATUS-04: IO-STATUS-0401 PIC 9 VALUE 0, IO-STATUS-0403 PIC 999 VALUE 0
        ioStatus04.putAlpha(0, 4, "0000");
        // WS-LAST-ACCT-NUM VALUE SPACES; WS-MONTHLY-INT / WS-TOTAL-INT no VALUE (low-values)
        wsMiscVars.putAlpha(WS_LAST_ACCT_NUM, 11, "");
        // WS-FIRST-TIME VALUE 'Y'
        wsMiscVars.putAlpha(WS_FIRST_TIME, 1, "Y");
        // WS-RECORD-COUNT VALUE 0, WS-TRANID-SUFFIX VALUE 0
        wsCounters.putAlpha(0, 15, "000000000000000");
    }

    public static void main(String[] args) throws Exception {
        Cbact04c prog = new Cbact04c();
        prog.driver(args);
        prog.loadIndexedFiles();
        prog.procedureDivision();
        // Harness: unload the indexed account file after the program ends.
        if (prog.acctFile != null && prog.acctOutPath != null) {
            prog.acctFile.writeFixed(prog.acctOutPath);
        }
        System.out.flush();
    }

    /** DRV04: PLEN = 10, ACCEPT PDATE FROM COMMAND-LINE, CALL 'CBACT04C' USING PARMS. */
    private void driver(String[] args) {
        // PLEN PIC S9(4) COMP VALUE 10 (big-endian binary)
        externalParms.bytes()[0] = 0;
        externalParms.bytes()[1] = 10;
        // ASSUMPTION: ACCEPT ... FROM COMMAND-LINE yields the arguments joined by single spaces,
        // moved to PDATE X(10) (padded with spaces / truncated on the right).
        String cmdLine = String.join(" ", args);
        Alpha.move(externalParms.bytes(), 2, 10, cmdLine);
    }

    /** The harness loads the indexed files before the program runs. */
    private void loadIndexedFiles() {
        String acctOut = System.getenv("ACCTOUT");
        acctOutPath = acctOut == null ? null : Path.of(acctOut);
        // ASSUMPTION: a missing/unreadable input file makes its OPEN fail (status 35).
        try {
            tcatbalFile = IndexedFile.load(Path.of(System.getenv("TCATBALF")), 50, 0, 17);
        } catch (IOException | NullPointerException e) {
            tcatbalFile = null;
        }
        try {
            // ASSUMPTION: ALTERNATE RECORD KEY without DUPLICATES is a unique alternate key.
            xrefFile = IndexedFile.load(Path.of(System.getenv("XREFFILE")), 50, 0, 16, 25, 11, false);
        } catch (IOException | NullPointerException e) {
            xrefFile = null;
        }
        try {
            acctFile = IndexedFile.load(Path.of(System.getenv("ACCTFILE")), 300, 0, 11);
        } catch (IOException | NullPointerException e) {
            acctFile = null;
        }
        try {
            discgrpFile = IndexedFile.load(Path.of(System.getenv("DISCGRP")), 50, 0, 16);
        } catch (IOException | NullPointerException e) {
            discgrpFile = null;
        }
    }

    // PROCEDURE DIVISION USING EXTERNAL-PARMS
    private void procedureDivision() {
        Display.line("START OF EXECUTION OF PROGRAM CBACT04C");
        p0000TcatbalfOpen();
        p0100XreffileOpen();
        p0200DiscgrpOpen();
        p0300AcctfileOpen();
        p0400TranfileOpen();

        while (!"Y".equals(endOfFile)) {                       // PERFORM UNTIL END-OF-FILE = 'Y'
            if ("N".equals(endOfFile)) {
                p1000TcatbalfGetNext();
                if ("N".equals(endOfFile)) {
                    // ADD 1 TO WS-RECORD-COUNT
                    wsCounters.putUnsigned(WS_RECORD_COUNT, 9,
                            wsCounters.getUnsigned(WS_RECORD_COUNT, 9) + 1);
                    Display.line(tranCatBalRecord);           // DISPLAY TRAN-CAT-BAL-RECORD
                    // RULE R1
                    if (!Arrays.equals(tranCatBalRecord.get(0, 11),
                            wsMiscVars.get(WS_LAST_ACCT_NUM, 11))) {
                        if (!"Y".equals(wsMiscVars.getAlpha(WS_FIRST_TIME, 1))) {
                            p1050UpdateAccount();
                        } else {
                            wsMiscVars.putAlpha(WS_FIRST_TIME, 1, "N");
                        }
                        // MOVE 0 TO WS-TOTAL-INT
                        Zoned.move(wsMiscVars.bytes(), WS_TOTAL_INT, 11, 2, true, "0");
                        // MOVE TRANCAT-ACCT-ID TO WS-LAST-ACCT-NUM (numeric integer to PIC X)
                        wsMiscVars.putAlpha(WS_LAST_ACCT_NUM, 11, tranCatBalRecord.get(0, 11));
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
                    if (disGroupRecord.getZoned(16, 6, 2, true).compareTo(BigDecimal.ZERO) != 0) {
                        p1300ComputeInterest();
                        p1400ComputeFees();
                    }
                }
            } else {
                // RULE R3: dead ELSE branch - the loop exits as soon as END-OF-FILE = 'Y',
                // so 1050-UPDATE-ACCOUNT never runs for the last account group.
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
    private void p0000TcatbalfOpen() {
        applResult = 8;
        tcatbalfStatus = tcatbalFile != null ? "00" : "35";   // OPEN INPUT TCATBAL-FILE
        if ("00".equals(tcatbalfStatus)) {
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

    // 0100-XREFFILE-OPEN
    private void p0100XreffileOpen() {
        applResult = 8;
        xreffileStatus = xrefFile != null ? "00" : "35";      // OPEN INPUT XREF-FILE
        if ("00".equals(xreffileStatus)) {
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

    // 0200-DISCGRP-OPEN
    private void p0200DiscgrpOpen() {
        applResult = 8;
        discgrpStatus = discgrpFile != null ? "00" : "35";    // OPEN INPUT DISCGRP-FILE
        if ("00".equals(discgrpStatus)) {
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

    // 0300-ACCTFILE-OPEN
    private void p0300AcctfileOpen() {
        applResult = 8;
        acctfileStatus = acctFile != null ? "00" : "35";      // OPEN I-O ACCOUNT-FILE
        if ("00".equals(acctfileStatus)) {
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

    // 0400-TRANFILE-OPEN
    private void p0400TranfileOpen() {
        applResult = 8;
        // OPEN OUTPUT TRANSACT-FILE
        try {
            transactWriter = new FixedWriter(Path.of(System.getenv("TRANSACT")), 350);
            transactOpen = true;
            tranfileStatus = "00";
        } catch (IOException | NullPointerException e) {
            // ASSUMPTION: an output file that cannot be created gives status 30.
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
            ioStatus.putAlpha(0, 2, tranfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1000-TCATBALF-GET-NEXT
    private void p1000TcatbalfGetNext() {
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
                ioStatus.putAlpha(0, 2, tcatbalfStatus);
                p9910DisplayIoStatus();
                p9999AbendProgram();
            }
        }
    }

    // 1050-UPDATE-ACCOUNT
    private void p1050UpdateAccount() {
        // RULE R4: ADD WS-TOTAL-INT TO ACCT-CURR-BAL (truncation, high-order digits dropped)
        BigDecimal totalInt = wsMiscVars.getZoned(WS_TOTAL_INT, 11, 2, true);
        BigDecimal currBal = accountRecord.getZoned(12, 12, 2, true);
        accountRecord.putZoned(12, 12, 2, true, currBal.add(totalInt));
        // MOVE 0 TO ACCT-CURR-CYC-CREDIT
        Zoned.move(accountRecord.bytes(), 78, 12, 2, true, "0");
        // MOVE 0 TO ACCT-CURR-CYC-DEBIT
        Zoned.move(accountRecord.bytes(), 90, 12, 2, true, "0");

        // RULE R5: REWRITE FD-ACCTFILE-REC FROM ACCOUNT-RECORD
        fdAcctFileRec.copyFrom(accountRecord);
        acctfileStatus = acctFile.rewrite(fdAcctFileRec);
        if ("00".equals(acctfileStatus)) {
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

    // 1100-GET-ACCT-DATA
    private void p1100GetAcctData() {
        // READ ACCOUNT-FILE INTO ACCOUNT-RECORD
        acctfileStatus = acctFile.read(fdAcctFileRec.get(0, 11), fdAcctFileRec);
        if ("00".equals(acctfileStatus)) {
            accountRecord.copyFrom(fdAcctFileRec);
        }
        if (acctfileStatus.charAt(0) == '2') {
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
            ioStatus.putAlpha(0, 2, acctfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1110-GET-XREF-DATA
    private void p1110GetXrefData() {
        // READ XREF-FILE INTO CARD-XREF-RECORD KEY IS FD-XREF-ACCT-ID
        xreffileStatus = xrefFile.readAlt(fdXrefFileRec.get(25, 11), fdXrefFileRec);
        if ("00".equals(xreffileStatus)) {
            cardXrefRecord.copyFrom(fdXrefFileRec);
        }
        if (xreffileStatus.charAt(0) == '2') {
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
            ioStatus.putAlpha(0, 2, xreffileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1200-GET-INTEREST-RATE
    private void p1200GetInterestRate() {
        // READ DISCGRP-FILE INTO DIS-GROUP-RECORD
        discgrpStatus = discgrpFile.read(fdDiscgrpRec.get(0, 16), fdDiscgrpRec);
        if ("00".equals(discgrpStatus)) {
            disGroupRecord.copyFrom(fdDiscgrpRec);
        }
        if (discgrpStatus.charAt(0) == '2') {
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
            ioStatus.putAlpha(0, 2, discgrpStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
        // RULE R6: status 23 falls back to the DEFAULT disclosure group
        if ("23".equals(discgrpStatus)) {
            fdDiscgrpRec.putAlpha(0, 10, "DEFAULT");
            p1200AGetDefaultIntRate();
        }
    }

    // 1200-A-GET-DEFAULT-INT-RATE
    private void p1200AGetDefaultIntRate() {
        // READ DISCGRP-FILE INTO DIS-GROUP-RECORD (no INVALID KEY clause)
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
            ioStatus.putAlpha(0, 2, discgrpStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1300-COMPUTE-INTEREST
    private void p1300ComputeInterest() {
        // RULE R7: COMPUTE WS-MONTHLY-INT = (TRAN-CAT-BAL * DIS-INT-RATE) / 1200
        BigDecimal tranCatBal = tranCatBalRecord.getZoned(17, 11, 2, true);
        BigDecimal disIntRate = disGroupRecord.getZoned(16, 6, 2, true);
        BigDecimal monthly = Num.div(tranCatBal.multiply(disIntRate), new BigDecimal("1200"));
        wsMiscVars.putZoned(WS_MONTHLY_INT, 11, 2, true, monthly);

        // RULE R8: ADD WS-MONTHLY-INT TO WS-TOTAL-INT
        BigDecimal monthlyStored = wsMiscVars.getZoned(WS_MONTHLY_INT, 11, 2, true);
        BigDecimal total = wsMiscVars.getZoned(WS_TOTAL_INT, 11, 2, true);
        wsMiscVars.putZoned(WS_TOTAL_INT, 11, 2, true, total.add(monthlyStored));
        p1300BWriteTx();
    }

    // 1300-B-WRITE-TX
    private void p1300BWriteTx() {
        // ADD 1 TO WS-TRANID-SUFFIX
        wsCounters.putUnsigned(WS_TRANID_SUFFIX, 6, wsCounters.getUnsigned(WS_TRANID_SUFFIX, 6) + 1);

        // RULE R9: STRING PARM-DATE, WS-TRANID-SUFFIX DELIMITED BY SIZE INTO TRAN-ID
        Str.delimitedBySize(tranRecord, 0, 16,
                externalParms.getAlpha(2, 10),
                wsCounters.getAlpha(WS_TRANID_SUFFIX, 6));

        tranRecord.putAlpha(16, 2, "01");                                   // MOVE '01' TO TRAN-TYPE-CD
        Zoned.move(tranRecord.bytes(), 18, 4, 0, false, new BigDecimal("05")); // MOVE '05' TO TRAN-CAT-CD
        tranRecord.putAlpha(22, 10, "System");                              // MOVE 'System' TO TRAN-SOURCE
        // RULE R10: STRING 'Int. for a/c ', ACCT-ID DELIMITED BY SIZE INTO TRAN-DESC
        Str.delimitedBySize(tranRecord, 32, 100, "Int. for a/c ", accountRecord.getAlpha(0, 11));
        // MOVE WS-MONTHLY-INT TO TRAN-AMT (MOVE semantics: sign copied as stored)
        tranRecord.moveZoned(132, 11, 2, true, wsMiscVars, WS_MONTHLY_INT, 11, 2, true);
        Zoned.move(tranRecord.bytes(), 143, 9, 0, false, "0");              // MOVE 0 TO TRAN-MERCHANT-ID
        tranRecord.putAlpha(152, 50, "");                                   // MOVE SPACES TO TRAN-MERCHANT-NAME
        tranRecord.putAlpha(202, 50, "");                                   // MOVE SPACES TO TRAN-MERCHANT-CITY
        tranRecord.putAlpha(252, 10, "");                                   // MOVE SPACES TO TRAN-MERCHANT-ZIP
        tranRecord.putAlpha(262, 16, cardXrefRecord.get(0, 16));            // MOVE XREF-CARD-NUM TO TRAN-CARD-NUM
        pZGetDb2FormatTimestamp();
        tranRecord.putAlpha(278, 26, db2FormatTs.get(0, 26));               // MOVE DB2-FORMAT-TS TO TRAN-ORIG-TS
        tranRecord.putAlpha(304, 26, db2FormatTs.get(0, 26));               // MOVE DB2-FORMAT-TS TO TRAN-PROC-TS

        // RULE R11: WRITE FD-TRANFILE-REC FROM TRAN-RECORD
        fdTranFileRec.copyFrom(tranRecord);
        try {
            transactWriter.write(fdTranFileRec);
            tranfileStatus = "00";
        } catch (IOException e) {
            // ASSUMPTION: a failed physical write is reported as status 30.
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
            ioStatus.putAlpha(0, 2, tranfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // 1400-COMPUTE-FEES
    private void p1400ComputeFees() {
        // EXIT (to be implemented in the original program)
    }

    // 9000-TCATBALF-CLOSE
    private void p9000TcatbalfClose() {
        applResult = 8;
        tcatbalfStatus = "00";                                  // CLOSE TCATBAL-FILE
        if ("00".equals(tcatbalfStatus)) {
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

    // 9100-XREFFILE-CLOSE
    private void p9100XreffileClose() {
        applResult = 8;
        xreffileStatus = "00";                                  // CLOSE XREF-FILE
        if ("00".equals(xreffileStatus)) {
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

    // 9200-DISCGRP-CLOSE
    private void p9200DiscgrpClose() {
        applResult = 8;
        discgrpStatus = "00";                                   // CLOSE DISCGRP-FILE
        if ("00".equals(discgrpStatus)) {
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

    // 9300-ACCTFILE-CLOSE
    private void p9300AcctfileClose() {
        applResult = 8;
        acctfileStatus = "00";                                  // CLOSE ACCOUNT-FILE (unloaded by the harness at the end)
        if ("00".equals(acctfileStatus)) {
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

    // 9400-TRANFILE-CLOSE
    private void p9400TranfileClose() {
        applResult = 8;
        // CLOSE TRANSACT-FILE
        try {
            transactWriter.close();
            transactOpen = false;
            tranfileStatus = "00";
        } catch (IOException e) {
            // ASSUMPTION: a failed physical close is reported as status 30.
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
            ioStatus.putAlpha(0, 2, tranfileStatus);
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // Z-GET-DB2-FORMAT-TIMESTAMP
    private void pZGetDb2FormatTimestamp() {
        // MOVE FUNCTION CURRENT-DATE TO COBOL-TS  (YYYYMMDDHHMMSScc+HHMM)
        OffsetDateTime now = OffsetDateTime.now();
        int offMin = now.getOffset().getTotalSeconds() / 60;
        char sign = offMin < 0 ? '-' : '+';
        int absOff = Math.abs(offMin);
        String current = String.format(Locale.ROOT, "%04d%02d%02d%02d%02d%02d%02d%c%02d%02d",
                now.getYear(), now.getMonthValue(), now.getDayOfMonth(),
                now.getHour(), now.getMinute(), now.getSecond(),
                now.getNano() / 10_000_000, sign, absOff / 60, absOff % 60);
        cobolTs.putAlpha(0, 21, current);

        db2FormatTs.putAlpha(0, 4, cobolTs.get(0, 4));      // MOVE COB-YYYY TO DB2-YYYY
        db2FormatTs.putAlpha(5, 2, cobolTs.get(4, 2));      // MOVE COB-MM   TO DB2-MM
        db2FormatTs.putAlpha(8, 2, cobolTs.get(6, 2));      // MOVE COB-DD   TO DB2-DD
        db2FormatTs.putAlpha(11, 2, cobolTs.get(8, 2));     // MOVE COB-HH   TO DB2-HH
        db2FormatTs.putAlpha(14, 2, cobolTs.get(10, 2));    // MOVE COB-MIN  TO DB2-MIN
        db2FormatTs.putAlpha(17, 2, cobolTs.get(12, 2));    // MOVE COB-SS   TO DB2-SS
        // MOVE COB-MIL TO DB2-MIL (PIC X(2) to PIC 9(2))
        Zoned.moveFromAlpha(cobolTs.bytes(), 14, 2, db2FormatTs.bytes(), 20, 2, 0, false);
        db2FormatTs.putAlpha(22, 4, "0000");                // MOVE '0000' TO DB2-REST
        db2FormatTs.putAlpha(4, 1, "-");                    // MOVE '-' TO DB2-STREEP-1
        db2FormatTs.putAlpha(7, 1, "-");                    //             DB2-STREEP-2
        db2FormatTs.putAlpha(10, 1, "-");                   //             DB2-STREEP-3
        db2FormatTs.putAlpha(13, 1, ".");                   // MOVE '.' TO DB2-DOT-1
        db2FormatTs.putAlpha(16, 1, ".");                   //             DB2-DOT-2
        db2FormatTs.putAlpha(19, 1, ".");                   //             DB2-DOT-3
    }

    // 9999-ABEND-PROGRAM
    private void p9999AbendProgram() {
        Display.line("ABENDING PROGRAM");
        timing = 0;
        abcode = 999;
        // CALL 'CEE3ABD' USING ABCODE, TIMING
        List<AutoCloseable> open = new ArrayList<>();
        if (transactOpen && transactWriter != null) {
            open.add(transactWriter);
        }
        if (acctFile != null && acctOutPath != null) {
            final IndexedFile acct = acctFile;
            final Path out = acctOutPath;
            // The harness unloads the indexed account file whatever the exit code.
            open.add(() -> acct.writeFixed(out));
        }
        Abend.cee3abd(abcode, open.toArray(new AutoCloseable[0]));
    }

    // 9910-DISPLAY-IO-STATUS
    private void p9910DisplayIoStatus() {
        byte stat1 = ioStatus.bytes()[0];
        byte stat2 = ioStatus.bytes()[1];
        boolean numeric = isDigit(stat1) && isDigit(stat2);
        if (!numeric || stat1 == '9') {
            ioStatus04.bytes()[0] = stat1;                  // MOVE IO-STAT1 TO IO-STATUS-04(1:1)
            twoBytesBinary.fill((byte) 0);                  // MOVE 0 TO TWO-BYTES-BINARY
            twoBytesBinary.bytes()[1] = stat2;              // MOVE IO-STAT2 TO TWO-BYTES-RIGHT
            // MOVE TWO-BYTES-BINARY TO IO-STATUS-0403 (big-endian PIC 9(4) BINARY)
            long value = ((twoBytesBinary.bytes()[0] & 0xFF) << 8) | (twoBytesBinary.bytes()[1] & 0xFF);
            ioStatus04.putUnsigned(1, 3, value);
            Display.line("FILE STATUS IS: NNNN", ioStatus04);
        } else {
            ioStatus04.putAlpha(0, 4, "0000");              // MOVE '0000' TO IO-STATUS-04
            ioStatus04.putAlpha(2, 2, ioStatus.get(0, 2));  // MOVE IO-STATUS TO IO-STATUS-04(3:2)
            Display.line("FILE STATUS IS: NNNN", ioStatus04);
        }
    }

    private static boolean isDigit(byte b) {
        return b >= '0' && b <= '9';
    }
}
