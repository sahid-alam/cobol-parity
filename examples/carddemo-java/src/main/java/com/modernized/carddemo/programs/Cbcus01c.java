package com.modernized.carddemo.programs;

import com.cobolparity.platform.CobolProgram;
import com.cobolparity.platform.Dd;
import com.cobolparity.runtime.Abend;
import com.cobolparity.runtime.CobRecord;
import com.cobolparity.runtime.Display;
import com.cobolparity.runtime.IndexedFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

public final class Cbcus01c implements CobolProgram {

    private static final int REC_LEN = 500;

    // CUSTOMER-RECORD (CVCUS01Y), 500 bytes
    private final CobRecord customerRecord = new CobRecord(REC_LEN);
    private final CobRecord fdRec = new CobRecord(REC_LEN);

    private IndexedFile custFile;
    private boolean fileOpen;

    private String custfileStatus = "00";   // CUSTFILE-STATUS
    private String ioStatus = "00";         // IO-STATUS
    private String ioStatus04 = "0000";     // IO-STATUS-04
    private int applResult;                 // APPL-RESULT
    private char endOfFile = 'N';           // END-OF-FILE
    private int abcode;                     // ABCODE
    private int timing;                     // TIMING
    private boolean abended;
    private int returnCode;

    public Cbcus01c() {
        customerRecord.fill((byte) ' ');
    }

    public static void main(String[] a) {
        System.exit(new Cbcus01c().run(a));
    }

    private boolean applAok() { return applResult == 0; }
    private boolean applEof() { return applResult == 16; }

    private String customerRecordText() {
        return new String(customerRecord.bytes(), StandardCharsets.ISO_8859_1);
    }

    @Override
    public int run(String[] args) {
        Display.line("START OF EXECUTION OF PROGRAM CBCUS01C");
        p0000CustfileOpen();

        while (!abended && endOfFile != 'Y') {
            if (endOfFile == 'N') {
                p1000CustfileGetNext();
                if (abended) {
                    break;
                }
                if (endOfFile == 'N') {
                    Display.line(customerRecordText());
                }
            }
        }

        if (!abended) {
            p9000CustfileClose();
        }
        if (abended) {
            return returnCode;
        }

        Display.line("END OF EXECUTION OF PROGRAM CBCUS01C");
        return returnCode;
    }

    // COBOL: 1000-CUSTFILE-GET-NEXT
    private void p1000CustfileGetNext() {
        // READ CUSTFILE-FILE INTO CUSTOMER-RECORD
        String st;
        if (!fileOpen || custFile == null) {
            st = "47";
        } else {
            st = custFile.next(fdRec);
            if (st == null) {
                st = "00";
            }
        }
        custfileStatus = st;
        if ("00".equals(st)) {
            customerRecord.copyFrom(fdRec);
        }

        if (custfileStatus.equals("00")) {
            applResult = 0;
            Display.line(customerRecordText());
        } else {
            if (custfileStatus.equals("10")) {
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
                Display.line("ERROR READING CUSTOMER FILE");
                ioStatus = custfileStatus;
                zDisplayIoStatus();
                zAbendProgram();
            }
        }
    }

    // COBOL: 0000-CUSTFILE-OPEN
    private void p0000CustfileOpen() {
        applResult = 8;
        // OPEN INPUT CUSTFILE-FILE
        try {
            Path p = Dd.path("CUSTFILE");
            if (p == null || !Files.exists(p)) {
                custfileStatus = "35";
            } else {
                custFile = IndexedFile.load(p, REC_LEN, 0, 9);
                fileOpen = true;
                custfileStatus = "00";
            }
        } catch (Exception e) {
            custfileStatus = "37";
        }
        if (custfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING CUSTFILE");
            ioStatus = custfileStatus;
            zDisplayIoStatus();
            zAbendProgram();
        }
    }

    // COBOL: 9000-CUSTFILE-CLOSE
    private void p9000CustfileClose() {
        applResult = 8;
        // CLOSE CUSTFILE-FILE (input only, nothing to write back)
        if (fileOpen) {
            fileOpen = false;
            custfileStatus = "00";
        } else {
            custfileStatus = "42";
        }
        if (custfileStatus.equals("00")) {
            applResult = applResult - applResult;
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

    // COBOL: Z-ABEND-PROGRAM
    private void zAbendProgram() {
        Display.line("ABENDING PROGRAM");
        timing = 0;
        abcode = 999;
        abended = true;
        returnCode = 16;
        Abend.cee3abd(abcode);
    }

    // COBOL: Z-DISPLAY-IO-STATUS
    private void zDisplayIoStatus() {
        String s = ioStatus;
        while (s.length() < 2) {
            s = s + " ";
        }
        char stat1 = s.charAt(0);
        char stat2 = s.charAt(1);
        boolean numeric = Character.isDigit(stat1) && Character.isDigit(stat2)
                && stat1 < 128 && stat2 < 128;
        if (!numeric || stat1 == '9') {
            int twoBytesBinary = 0;
            twoBytesBinary = (stat2 & 0xFF); // MOVE IO-STAT2 TO TWO-BYTES-RIGHT
            int v = twoBytesBinary % 1000;
            String d3 = String.format("%03d", v);
            ioStatus04 = String.valueOf(stat1) + d3;
            Display.line("FILE STATUS IS: NNNN", ioStatus04);
        } else {
            ioStatus04 = "00" + s.substring(0, 2);
            Display.line("FILE STATUS IS: NNNN", ioStatus04);
        }
    }
}
