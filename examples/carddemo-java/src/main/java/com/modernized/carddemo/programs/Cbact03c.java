package com.modernized.carddemo.programs;

import java.nio.file.Files;
import java.nio.file.Path;

import com.cobolparity.platform.CobolProgram;
import com.cobolparity.platform.Dd;
import com.cobolparity.runtime.Abend;
import com.cobolparity.runtime.CobRecord;
import com.cobolparity.runtime.Display;
import com.cobolparity.runtime.IndexedFile;

public final class Cbact03c implements CobolProgram {

    private static final int REC_LEN = 50;
    private static final int KEY_OFF = 0;
    private static final int KEY_LEN = 16;

    // CARD-XREF-RECORD (CVACT03Y)
    private final CobRecord cardXrefRecord = new CobRecord(REC_LEN);

    private IndexedFile xrefFile;
    private boolean xrefOpen = false;

    private String xreffileStatus = "00";
    private String ioStatus = "00";
    private String ioStatus04 = "0000";

    private int applResult = 0;
    private char endOfFile = 'N';
    private int returnCode = 0;

    public Cbact03c() {
        cardXrefRecord.fill((byte) ' ');
    }

    public static void main(String[] a) {
        System.exit(new Cbact03c().run(a));
    }

    private boolean applAok() {
        return applResult == 0;
    }

    private boolean applEof() {
        return applResult == 16;
    }

    @Override
    public int run(String[] args) {
        Display.line("START OF EXECUTION OF PROGRAM CBACT03C");
        p0000XreffileOpen();

        while (endOfFile != 'Y') {
            if (endOfFile == 'N') {
                p1000XreffileGetNext();
                if (endOfFile == 'N') {
                    Display.line(cardXrefRecord.getAlpha(0, REC_LEN));
                }
            }
        }

        p9000XreffileClose();

        Display.line("END OF EXECUTION OF PROGRAM CBACT03C");
        return returnCode;
    }

    // COBOL: 1000-XREFFILE-GET-NEXT
    private void p1000XreffileGetNext() {
        // READ XREFFILE-FILE INTO CARD-XREF-RECORD
        if (xrefOpen) {
            CobRecord into = new CobRecord(REC_LEN);
            into.fill((byte) ' ');
            String st = xrefFile.next(into);
            xreffileStatus = st == null ? "00" : st;
            if ("00".equals(xreffileStatus)) {
                cardXrefRecord.copyFrom(into);
            }
        } else {
            xreffileStatus = "47";
        }

        if ("00".equals(xreffileStatus)) {
            applResult = 0;
            Display.line(cardXrefRecord.getAlpha(0, REC_LEN));
        } else {
            if ("10".equals(xreffileStatus)) {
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
                Display.line("ERROR READING XREFFILE");
                ioStatus = xreffileStatus;
                p9910DisplayIoStatus();
                p9999AbendProgram();
            }
        }
    }

    // COBOL: 0000-XREFFILE-OPEN
    private void p0000XreffileOpen() {
        applResult = 8;
        try {
            Path p = Dd.path("XREFFILE");
            if (p == null || !Files.exists(p)) {
                xreffileStatus = "35";
            } else {
                xrefFile = IndexedFile.load(p, REC_LEN, KEY_OFF, KEY_LEN);
                xrefOpen = true;
                xreffileStatus = "00";
            }
        } catch (Exception e) {
            xreffileStatus = "37";
        }
        if ("00".equals(xreffileStatus)) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING XREFFILE");
            ioStatus = xreffileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9000-XREFFILE-CLOSE
    private void p9000XreffileClose() {
        applResult = 8;
        if (xrefOpen) {
            xrefOpen = false;
            xreffileStatus = "00";
        } else {
            xreffileStatus = "42";
        }
        if ("00".equals(xreffileStatus)) {
            applResult = applResult - applResult;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING XREFFILE");
            ioStatus = xreffileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9999-ABEND-PROGRAM
    private void p9999AbendProgram() {
        Display.line("ABENDING PROGRAM");
        int timing = 0;
        int abcode = 999;
        Abend.cee3abd(abcode);
        returnCode = 16;
        throw new IllegalStateException("ABEND " + abcode + " timing=" + timing);
    }

    // COBOL: 9910-DISPLAY-IO-STATUS
    private void p9910DisplayIoStatus() {
        char stat1 = ioStatus.charAt(0);
        char stat2 = ioStatus.length() > 1 ? ioStatus.charAt(1) : ' ';
        boolean numeric = Character.isDigit(stat1) && Character.isDigit(stat2)
                && stat1 < 128 && stat2 < 128;
        if (!numeric || stat1 == '9') {
            int twoBytesBinary = stat2 & 0xFF; // left byte 0, right byte = IO-STAT2
            int d3 = twoBytesBinary % 1000;
            String first = (stat1 >= '0' && stat1 <= '9') ? String.valueOf(stat1) : "0";
            ioStatus04 = first + String.format("%03d", d3);
            Display.line("FILE STATUS IS: NNNN" + ioStatus04);
        } else {
            ioStatus04 = "00" + ioStatus.substring(0, 2);
            Display.line("FILE STATUS IS: NNNN" + ioStatus04);
        }
    }
}
