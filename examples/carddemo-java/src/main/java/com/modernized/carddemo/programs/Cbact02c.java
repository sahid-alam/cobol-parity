package com.modernized.carddemo.programs;

import java.nio.file.Files;
import java.nio.file.Path;

import com.cobolparity.platform.CobolProgram;
import com.cobolparity.platform.Dd;
import com.cobolparity.runtime.Abend;
import com.cobolparity.runtime.CobRecord;
import com.cobolparity.runtime.Display;
import com.cobolparity.runtime.IndexedFile;

public final class Cbact02c implements CobolProgram {

    private static final int REC_LEN = 150;
    private static final int KEY_OFF = 0;
    private static final int KEY_LEN = 16;

    private static final class AbendException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        AbendException() {
            super("CEE3ABD", null, false, false);
        }
    }

    // FD-CARDFILE-REC / CARD-RECORD (CVACT02Y), 150 bytes
    private final CobRecord cardRecord = new CobRecord(REC_LEN);

    private IndexedFile cardFile;
    private boolean cardFileOpen;
    private String cardfileStatus = "00";
    private String ioStatus = "  ";
    private String ioStatus04 = "0000";
    private int applResult = 0;
    private char endOfFile = 'N';
    private int returnCode = 0;

    public Cbact02c() {
        cardRecord.fill((byte) ' ');
    }

    public static void main(String[] a) {
        System.exit(new Cbact02c().run(a));
    }

    private boolean applAok() {
        return applResult == 0;
    }

    private boolean applEof() {
        return applResult == 16;
    }

    @Override
    public int run(String[] args) {
        try {
            Display.line("START OF EXECUTION OF PROGRAM CBACT02C");
            p0000CardfileOpen();

            while (endOfFile != 'Y') {
                if (endOfFile == 'N') {
                    p1000CardfileGetNext();
                    if (endOfFile == 'N') {
                        Display.line(cardRecord.getAlpha(0, REC_LEN));
                    }
                }
            }

            p9000CardfileClose();

            Display.line("END OF EXECUTION OF PROGRAM CBACT02C");
            return returnCode;
        } catch (AbendException e) {
            return 16;
        }
    }

    // COBOL: 1000-CARDFILE-GET-NEXT
    private void p1000CardfileGetNext() {
        String st = "47";
        if (cardFile != null && cardFileOpen) {
            st = cardFile.next(cardRecord);
        }
        cardfileStatus = st;
        if (cardfileStatus.equals("00")) {
            applResult = 0;
        } else {
            if (cardfileStatus.equals("10")) {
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
                Display.line("ERROR READING CARDFILE");
                ioStatus = cardfileStatus;
                p9910DisplayIoStatus();
                p9999AbendProgram();
            }
        }
    }

    // COBOL: 0000-CARDFILE-OPEN
    private void p0000CardfileOpen() {
        applResult = 8;
        Path p = null;
        try {
            p = Dd.path("CARDFILE");
        } catch (RuntimeException e) {
            p = null;
        }
        if (p == null || !Files.exists(p)) {
            cardfileStatus = "35";
        } else {
            try {
                cardFile = IndexedFile.load(p, REC_LEN, KEY_OFF, KEY_LEN);
                cardFileOpen = true;
                cardfileStatus = "00";
            } catch (Exception e) {
                cardfileStatus = "30";
            }
        }
        if (cardfileStatus.equals("00")) {
            applResult = 0;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR OPENING CARDFILE");
            ioStatus = cardfileStatus;
            p9910DisplayIoStatus();
            p9999AbendProgram();
        }
    }

    // COBOL: 9000-CARDFILE-CLOSE
    private void p9000CardfileClose() {
        applResult = 8;
        if (cardFileOpen) {
            cardFileOpen = false;
            cardfileStatus = "00";
        } else {
            cardfileStatus = "42";
        }
        if (cardfileStatus.equals("00")) {
            applResult = applResult - applResult;
        } else {
            applResult = 12;
        }
        if (applAok()) {
            // CONTINUE
        } else {
            Display.line("ERROR CLOSING CARDFILE");
            ioStatus = cardfileStatus;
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
        throw new AbendException();
    }

    // COBOL: 9910-DISPLAY-IO-STATUS
    private void p9910DisplayIoStatus() {
        String s = (ioStatus + "  ").substring(0, 2);
        char s1 = s.charAt(0);
        char s2 = s.charAt(1);
        boolean numeric = s1 >= '0' && s1 <= '9' && s2 >= '0' && s2 <= '9';
        if (!numeric || s1 == '9') {
            int bin = s2 & 0xFF; // TWO-BYTES-RIGHT of binary 0
            String d3 = String.format("%03d", bin % 1000);
            String first = (s1 >= '0' && s1 <= '9') ? String.valueOf(s1) : String.valueOf(s1);
            ioStatus04 = first + d3;
            Display.line("FILE STATUS IS: NNNN", ioStatus04);
        } else {
            ioStatus04 = "00" + s;
            Display.line("FILE STATUS IS: NNNN", ioStatus04);
        }
    }
}
