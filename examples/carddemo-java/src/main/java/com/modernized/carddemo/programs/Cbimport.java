package com.modernized.carddemo.programs;

import com.cobolparity.platform.CobolProgram;
import com.cobolparity.platform.Dd;
import com.cobolparity.runtime.Abend;
import com.cobolparity.runtime.CobRecord;
import com.cobolparity.runtime.Display;
import com.cobolparity.runtime.FixedWriter;
import com.cobolparity.runtime.IndexedFile;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class Cbimport implements CobolProgram {

    /** Raised after the CEE3ABD emulation so run() unwinds with return code 16. */
    private static final class AbendSignal extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    // Export record (CVEXPORT) - 500 bytes
    private final CobRecord exportRecord = new CobRecord(500);
    private IndexedFile exportFile;

    private FixedWriter customerOut;
    private FixedWriter accountOut;
    private FixedWriter xrefOut;
    private FixedWriter tranOut;
    private FixedWriter cardOut;
    private FixedWriter errorOut;

    // File status variables
    private String wsExportStatus = "  ";
    private String wsCustomerStatus = "  ";
    private String wsAccountStatus = "  ";
    private String wsXrefStatus = "  ";
    private String wsTransactionStatus = "  ";
    private String wsCardStatus = "  ";
    private String wsErrorStatus = "  ";

    // Import control
    private String wsImportDate = "          ";
    private String wsImportTime = "        ";

    // Statistics counters PIC 9(09)
    private long wsTotalRecordsRead = 0;
    private long wsCustomerRecordsImported = 0;
    private long wsAccountRecordsImported = 0;
    private long wsXrefRecordsImported = 0;
    private long wsTranRecordsImported = 0;
    private long wsCardRecordsImported = 0;
    private long wsErrorRecordsWritten = 0;
    private long wsUnknownRecordTypeCount = 0;

    // WS-ERROR-RECORD (130 bytes)
    private final byte[] wsErrorRecord = new byte[130];

    public Cbimport() {
    }

    public static void main(String[] a) {
        System.exit(new Cbimport().run(a));
    }

    @Override
    public int run(String[] args) {
        try {
            p0000MainProcessing();
            return 0;
        } catch (AbendSignal e) {
            return 16;
        }
    }

    // ------------------------------------------------------------------
    // 88-levels
    // ------------------------------------------------------------------
    private boolean wsExportEof() {
        return "10".equals(wsExportStatus);
    }

    private boolean wsExportOk() {
        return "00".equals(wsExportStatus);
    }

    private static boolean ok(String status) {
        return "00".equals(status);
    }

    // COBOL: 0000-MAIN-PROCESSING
    private void p0000MainProcessing() {
        p1000Initialize();
        p2000ProcessExportFile();
        p3000ValidateImport();
        p4000Finalize();
    }

    // COBOL: 1000-INITIALIZE
    private void p1000Initialize() {
        Display.line("CBIMPORT: Starting Customer Data Import");

        String cd = currentDate();
        wsImportDate = cd.substring(0, 4) + "-" + cd.substring(4, 6) + "-" + cd.substring(6, 8);
        wsImportTime = cd.substring(8, 10) + ":" + cd.substring(10, 12) + ":" + cd.substring(12, 14);

        p1100OpenFiles();

        Display.line("CBIMPORT: Import Date: ", wsImportDate);
        Display.line("CBIMPORT: Import Time: ", wsImportTime);
    }

    // COBOL: 1100-OPEN-FILES
    private void p1100OpenFiles() {
        // OPEN INPUT EXPORT-INPUT
        try {
            Path p = Dd.path("EXPFILE");
            if (p == null || !Files.exists(p)) {
                wsExportStatus = "35";
            } else {
                exportFile = IndexedFile.load(p, 500, 27, 4);
                wsExportStatus = "00";
            }
        } catch (Exception e) {
            wsExportStatus = "37";
        }
        if (!wsExportOk()) {
            Display.line("ERROR: Cannot open EXPORT-INPUT, Status: ", wsExportStatus);
            p9999AbendProgram();
        }

        // OPEN OUTPUT CUSTOMER-OUTPUT
        try {
            customerOut = new FixedWriter(Dd.path("CUSTOUT"), 500);
            wsCustomerStatus = "00";
        } catch (Exception e) {
            wsCustomerStatus = "37";
        }
        if (!ok(wsCustomerStatus)) {
            Display.line("ERROR: Cannot open CUSTOMER-OUTPUT, Status: ", wsCustomerStatus);
            p9999AbendProgram();
        }

        // OPEN OUTPUT ACCOUNT-OUTPUT
        try {
            accountOut = new FixedWriter(Dd.path("ACCTOUT"), 300);
            wsAccountStatus = "00";
        } catch (Exception e) {
            wsAccountStatus = "37";
        }
        if (!ok(wsAccountStatus)) {
            Display.line("ERROR: Cannot open ACCOUNT-OUTPUT, Status: ", wsAccountStatus);
            p9999AbendProgram();
        }

        // OPEN OUTPUT XREF-OUTPUT
        try {
            xrefOut = new FixedWriter(Dd.path("XREFOUT"), 50);
            wsXrefStatus = "00";
        } catch (Exception e) {
            wsXrefStatus = "37";
        }
        if (!ok(wsXrefStatus)) {
            Display.line("ERROR: Cannot open XREF-OUTPUT, Status: ", wsXrefStatus);
            p9999AbendProgram();
        }

        // OPEN OUTPUT TRANSACTION-OUTPUT
        try {
            tranOut = new FixedWriter(Dd.path("TRNXOUT"), 350);
            wsTransactionStatus = "00";
        } catch (Exception e) {
            wsTransactionStatus = "37";
        }
        if (!ok(wsTransactionStatus)) {
            Display.line("ERROR: Cannot open TRANSACTION-OUTPUT, Status: ", wsTransactionStatus);
            p9999AbendProgram();
        }

        // OPEN OUTPUT CARD-OUTPUT
        try {
            cardOut = new FixedWriter(Dd.path("CARDOUT"), 150);
            wsCardStatus = "00";
        } catch (Exception e) {
            wsCardStatus = "37";
        }
        if (!ok(wsCardStatus)) {
            Display.line("ERROR: Cannot open CARD-OUTPUT, Status: ", wsCardStatus);
            p9999AbendProgram();
        }

        // OPEN OUTPUT ERROR-OUTPUT
        try {
            errorOut = new FixedWriter(Dd.path("ERROUT"), 132);
            wsErrorStatus = "00";
        } catch (Exception e) {
            wsErrorStatus = "37";
        }
        if (!ok(wsErrorStatus)) {
            Display.line("ERROR: Cannot open ERROR-OUTPUT, Status: ", wsErrorStatus);
            p9999AbendProgram();
        }
    }

    // COBOL: 2000-PROCESS-EXPORT-FILE
    private void p2000ProcessExportFile() {
        p2100ReadExportRecord();

        while (!wsExportEof()) {
            wsTotalRecordsRead++;
            p2200ProcessRecordByType();
            p2100ReadExportRecord();
        }
    }

    // COBOL: 2100-READ-EXPORT-RECORD
    private void p2100ReadExportRecord() {
        String st;
        try {
            st = exportFile.next(exportRecord);
        } catch (Exception e) {
            st = "30";
        }
        wsExportStatus = st == null ? "00" : st;

        if (!wsExportOk() && !wsExportEof()) {
            Display.line("ERROR: Reading EXPORT-INPUT, Status: ", wsExportStatus);
            p9999AbendProgram();
        }
    }

    // COBOL: 2200-PROCESS-RECORD-BY-TYPE
    private void p2200ProcessRecordByType() {
        byte t = exportRecord.bytes()[0];
        switch (t) {
            case 'C' -> p2300ProcessCustomerRecord();
            case 'A' -> p2400ProcessAccountRecord();
            case 'X' -> p2500ProcessXrefRecord();
            case 'T' -> p2600ProcessTranRecord();
            case 'D' -> p2650ProcessCardRecord();
            default -> p2700ProcessUnknownRecord();
        }
    }

    // COBOL: 2300-PROCESS-CUSTOMER-RECORD
    private void p2300ProcessCustomerRecord() {
        byte[] e = exportRecord.bytes();
        CobRecord out = new CobRecord(500);
        out.fill((byte) ' ');
        // INITIALIZE: numeric items to zero
        out.putZoned(0, 9, 0, false, BigDecimal.ZERO);
        out.putZoned(279, 9, 0, false, BigDecimal.ZERO);
        out.putZoned(329, 3, 0, false, BigDecimal.ZERO);
        byte[] o = out.bytes();

        out.putZoned(0, 9, 0, false, new BigDecimal(unsignedBinary(e, 40, 4)));
        System.arraycopy(e, 44, o, 9, 25);     // first name
        System.arraycopy(e, 69, o, 34, 25);    // middle name
        System.arraycopy(e, 94, o, 59, 25);    // last name
        System.arraycopy(e, 119, o, 84, 50);   // addr line 1
        System.arraycopy(e, 169, o, 134, 50);  // addr line 2
        System.arraycopy(e, 219, o, 184, 50);  // addr line 3
        System.arraycopy(e, 269, o, 234, 2);   // state
        System.arraycopy(e, 271, o, 236, 3);   // country
        System.arraycopy(e, 274, o, 239, 10);  // zip
        System.arraycopy(e, 284, o, 249, 15);  // phone 1
        System.arraycopy(e, 299, o, 264, 15);  // phone 2
        System.arraycopy(e, 314, o, 279, 9);   // ssn
        System.arraycopy(e, 323, o, 288, 20);  // govt id
        System.arraycopy(e, 343, o, 308, 10);  // dob
        System.arraycopy(e, 353, o, 318, 10);  // eft account
        System.arraycopy(e, 363, o, 328, 1);   // primary card holder
        BigDecimal fico = packed(e, 364, 2, 0);
        out.putZoned(329, 3, 0, false, fico);

        wsCustomerStatus = write(customerOut, o);

        if (!ok(wsCustomerStatus)) {
            Display.line("ERROR: Writing customer record, Status: ", wsCustomerStatus);
            p9999AbendProgram();
        }

        wsCustomerRecordsImported++;
    }

    // COBOL: 2400-PROCESS-ACCOUNT-RECORD
    private void p2400ProcessAccountRecord() {
        byte[] e = exportRecord.bytes();
        CobRecord out = new CobRecord(300);
        out.fill((byte) ' ');
        out.putZoned(0, 11, 0, false, BigDecimal.ZERO);
        out.putZoned(12, 12, 2, true, BigDecimal.ZERO);
        out.putZoned(24, 12, 2, true, BigDecimal.ZERO);
        out.putZoned(36, 12, 2, true, BigDecimal.ZERO);
        out.putZoned(78, 12, 2, true, BigDecimal.ZERO);
        out.putZoned(90, 12, 2, true, BigDecimal.ZERO);
        byte[] o = out.bytes();

        System.arraycopy(e, 40, o, 0, 11);     // acct id
        System.arraycopy(e, 51, o, 11, 1);     // active status
        out.putZoned(12, 12, 2, true, packed(e, 52, 7, 2));            // curr bal
        System.arraycopy(e, 59, o, 24, 12);    // credit limit
        out.putZoned(36, 12, 2, true, packed(e, 71, 7, 2));            // cash credit limit
        System.arraycopy(e, 78, o, 48, 10);    // open date
        System.arraycopy(e, 88, o, 58, 10);    // expiration date
        System.arraycopy(e, 98, o, 68, 10);    // reissue date
        System.arraycopy(e, 108, o, 78, 12);   // curr cyc credit
        out.putZoned(90, 12, 2, true, signedBinary(e, 120, 8, 2));     // curr cyc debit
        System.arraycopy(e, 128, o, 102, 10);  // zip
        System.arraycopy(e, 138, o, 112, 10);  // group id

        wsAccountStatus = write(accountOut, o);

        if (!ok(wsAccountStatus)) {
            Display.line("ERROR: Writing account record, Status: ", wsAccountStatus);
            p9999AbendProgram();
        }

        wsAccountRecordsImported++;
    }

    // COBOL: 2500-PROCESS-XREF-RECORD
    private void p2500ProcessXrefRecord() {
        byte[] e = exportRecord.bytes();
        CobRecord out = new CobRecord(50);
        out.fill((byte) ' ');
        out.putZoned(16, 9, 0, false, BigDecimal.ZERO);
        out.putZoned(25, 11, 0, false, BigDecimal.ZERO);
        byte[] o = out.bytes();

        System.arraycopy(e, 40, o, 0, 16);     // card num
        System.arraycopy(e, 56, o, 16, 9);     // cust id
        out.putZoned(25, 11, 0, false, new BigDecimal(unsignedBinary(e, 65, 8)));

        wsXrefStatus = write(xrefOut, o);

        if (!ok(wsXrefStatus)) {
            Display.line("ERROR: Writing xref record, Status: ", wsXrefStatus);
            p9999AbendProgram();
        }

        wsXrefRecordsImported++;
    }

    // COBOL: 2600-PROCESS-TRAN-RECORD
    private void p2600ProcessTranRecord() {
        byte[] e = exportRecord.bytes();
        CobRecord out = new CobRecord(350);
        out.fill((byte) ' ');
        out.putZoned(18, 4, 0, false, BigDecimal.ZERO);
        out.putZoned(132, 11, 2, true, BigDecimal.ZERO);
        out.putZoned(143, 9, 0, false, BigDecimal.ZERO);
        byte[] o = out.bytes();

        System.arraycopy(e, 40, o, 0, 16);     // tran id
        System.arraycopy(e, 56, o, 16, 2);     // type cd
        System.arraycopy(e, 58, o, 18, 4);     // cat cd
        System.arraycopy(e, 62, o, 22, 10);    // source
        System.arraycopy(e, 72, o, 32, 100);   // desc
        out.putZoned(132, 11, 2, true, packed(e, 172, 6, 2));          // amount
        out.putZoned(143, 9, 0, false, new BigDecimal(unsignedBinary(e, 178, 4))); // merchant id
        System.arraycopy(e, 182, o, 152, 50);  // merchant name
        System.arraycopy(e, 232, o, 202, 50);  // merchant city
        System.arraycopy(e, 282, o, 252, 10);  // merchant zip
        System.arraycopy(e, 292, o, 262, 16);  // card num
        System.arraycopy(e, 308, o, 278, 26);  // orig ts
        System.arraycopy(e, 334, o, 304, 26);  // proc ts

        wsTransactionStatus = write(tranOut, o);

        if (!ok(wsTransactionStatus)) {
            Display.line("ERROR: Writing transaction record, Status: ", wsTransactionStatus);
            p9999AbendProgram();
        }

        wsTranRecordsImported++;
    }

    // COBOL: 2650-PROCESS-CARD-RECORD
    private void p2650ProcessCardRecord() {
        byte[] e = exportRecord.bytes();
        CobRecord out = new CobRecord(150);
        out.fill((byte) ' ');
        out.putZoned(16, 11, 0, false, BigDecimal.ZERO);
        out.putZoned(27, 3, 0, false, BigDecimal.ZERO);
        byte[] o = out.bytes();

        System.arraycopy(e, 40, o, 0, 16);     // card num
        out.putZoned(16, 11, 0, false, new BigDecimal(unsignedBinary(e, 56, 8)));  // acct id
        out.putZoned(27, 3, 0, false, new BigDecimal(unsignedBinary(e, 64, 2)));   // cvv
        System.arraycopy(e, 66, o, 30, 50);    // embossed name
        System.arraycopy(e, 116, o, 80, 10);   // expiration date
        System.arraycopy(e, 126, o, 90, 1);    // active status

        wsCardStatus = write(cardOut, o);

        if (!ok(wsCardStatus)) {
            Display.line("ERROR: Writing card record, Status: ", wsCardStatus);
            p9999AbendProgram();
        }

        wsCardRecordsImported++;
    }

    // COBOL: 2700-PROCESS-UNKNOWN-RECORD
    private void p2700ProcessUnknownRecord() {
        wsUnknownRecordTypeCount++;

        Arrays.fill(wsErrorRecord, (byte) ' ');
        wsErrorRecord[26] = '|';
        wsErrorRecord[28] = '|';
        wsErrorRecord[36] = '|';

        // MOVE FUNCTION CURRENT-DATE TO ERR-TIMESTAMP (21 chars into X(26))
        byte[] ts = currentDate().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        System.arraycopy(ts, 0, wsErrorRecord, 0, Math.min(ts.length, 26));
        // MOVE EXPORT-REC-TYPE TO ERR-RECORD-TYPE
        wsErrorRecord[27] = exportRecord.bytes()[0];
        // MOVE EXPORT-SEQUENCE-NUM TO ERR-SEQUENCE (9(9) -> 9(7), truncation)
        long seq = unsignedBinary(exportRecord.bytes(), 27, 4).longValue() % 1_000_000_000L;
        String seqText = String.format("%07d", seq % 10_000_000L);
        byte[] sb = seqText.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        System.arraycopy(sb, 0, wsErrorRecord, 29, 7);
        // MOVE 'Unknown record type encountered' TO ERR-MESSAGE
        byte[] msg = "Unknown record type encountered".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        System.arraycopy(msg, 0, wsErrorRecord, 37, msg.length);

        p2750WriteError();
    }

    // COBOL: 2750-WRITE-ERROR
    private void p2750WriteError() {
        byte[] rec = new byte[132];
        Arrays.fill(rec, (byte) ' ');
        System.arraycopy(wsErrorRecord, 0, rec, 0, wsErrorRecord.length);
        wsErrorStatus = write(errorOut, rec);

        if (!ok(wsErrorStatus)) {
            Display.line("ERROR: Writing error record, Status: ", wsErrorStatus);
        }

        wsErrorRecordsWritten++;
    }

    // COBOL: 3000-VALIDATE-IMPORT
    private void p3000ValidateImport() {
        Display.line("CBIMPORT: Import validation completed");
        Display.line("CBIMPORT: No validation errors detected");
    }

    // COBOL: 4000-FINALIZE
    private void p4000Finalize() {
        wsExportStatus = "00";
        closeQuietly(customerOut);
        closeQuietly(accountOut);
        closeQuietly(xrefOut);
        closeQuietly(tranOut);
        closeQuietly(cardOut);
        closeQuietly(errorOut);

        Display.line("CBIMPORT: Import completed");
        Display.line("CBIMPORT: Total Records Read: ", n9(wsTotalRecordsRead));
        Display.line("CBIMPORT: Customers Imported: ", n9(wsCustomerRecordsImported));
        Display.line("CBIMPORT: Accounts Imported: ", n9(wsAccountRecordsImported));
        Display.line("CBIMPORT: XRefs Imported: ", n9(wsXrefRecordsImported));
        Display.line("CBIMPORT: Transactions Imported: ", n9(wsTranRecordsImported));
        Display.line("CBIMPORT: Cards Imported: ", n9(wsCardRecordsImported));
        Display.line("CBIMPORT: Errors Written: ", n9(wsErrorRecordsWritten));
        Display.line("CBIMPORT: Unknown Record Types: ", n9(wsUnknownRecordTypeCount));
    }

    // COBOL: 9999-ABEND-PROGRAM
    private void p9999AbendProgram() {
        Display.line("CBIMPORT: ABENDING PROGRAM");
        // CALL 'CEE3ABD' (emulated by the runtime helper)
        List<AutoCloseable> open = new ArrayList<>();
        if (customerOut != null) open.add(customerOut);
        if (accountOut != null) open.add(accountOut);
        if (xrefOut != null) open.add(xrefOut);
        if (tranOut != null) open.add(tranOut);
        if (cardOut != null) open.add(cardOut);
        if (errorOut != null) open.add(errorOut);
        Abend.cee3abd(0, open.toArray(new AutoCloseable[0]));
        throw new AbendSignal();
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** WRITE of a fixed-length record; returns the FILE STATUS value. */
    private static String write(FixedWriter w, byte[] rec) {
        try {
            w.write(rec);
            return "00";
        } catch (Exception e) {
            return "30";
        }
    }

    private static void closeQuietly(FixedWriter w) {
        if (w == null) {
            return;
        }
        try {
            w.close();
        } catch (Exception e) {
            // CLOSE status is not checked by the program
        }
    }

    /** PIC 9(9) DISPLAY rendering of a counter. */
    private static String n9(long v) {
        return String.format("%09d", v % 1_000_000_000L);
    }

    /** FUNCTION CURRENT-DATE: YYYYMMDDHHMMSSss+HHMM (21 chars). */
    private static String currentDate() {
        ZonedDateTime now = ZonedDateTime.now(ZoneId.systemDefault());
        int offSecs = now.getOffset().getTotalSeconds();
        char sign = offSecs < 0 ? '-' : '+';
        int abs = Math.abs(offSecs) / 60;
        return String.format("%04d%02d%02d%02d%02d%02d%02d%c%02d%02d",
                now.getYear(), now.getMonthValue(), now.getDayOfMonth(),
                now.getHour(), now.getMinute(), now.getSecond(),
                now.getNano() / 10_000_000, sign, abs / 60, abs % 60);
    }

    /** Unsigned big-endian binary (COMP) value. */
    private static BigInteger unsignedBinary(byte[] b, int off, int len) {
        return new BigInteger(1, Arrays.copyOfRange(b, off, off + len));
    }

    /** Signed big-endian binary (COMP) value with implied decimals. */
    private static BigDecimal signedBinary(byte[] b, int off, int len, int scale) {
        return new BigDecimal(new BigInteger(Arrays.copyOfRange(b, off, off + len)), scale);
    }

    /** Packed decimal (COMP-3) decode. */
    private static BigDecimal packed(byte[] b, int off, int len, int scale) {
        BigInteger v = BigInteger.ZERO;
        for (int i = 0; i < len; i++) {
            int hi = (b[off + i] >> 4) & 0x0F;
            int lo = b[off + i] & 0x0F;
            v = v.multiply(BigInteger.TEN).add(BigInteger.valueOf(hi > 9 ? 0 : hi));
            if (i < len - 1) {
                v = v.multiply(BigInteger.TEN).add(BigInteger.valueOf(lo > 9 ? 0 : lo));
            } else if (lo == 0x0D || lo == 0x0B) {
                v = v.negate();
            }
        }
        return new BigDecimal(v, scale);
    }
}
