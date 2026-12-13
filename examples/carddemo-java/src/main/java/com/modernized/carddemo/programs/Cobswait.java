package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

public final class Cobswait implements CobolProgram {

    // 01 PARM-VALUE PIC X(8)
    private final byte[] parmValue = new byte[8];
    // 01 MVSWAIT-TIME PIC 9(8) COMP
    private long mvswaitTime = 0;

    public Cobswait() {
    }

    public static void main(String[] a) {
        System.exit(new Cobswait().run(a));
    }

    @Override
    public int run(String[] args) {
        int returnCode = 0;
        mainline(args);
        return returnCode;
    }

    // COBOL: MAIN-PARAGRAPH (PROCEDURE DIVISION)
    private void mainline(String[] args) {
        // ACCEPT PARM-VALUE FROM SYSIN.
        acceptParmValue(args);
        // MOVE PARM-VALUE TO MVSWAIT-TIME.
        moveParmToTime();
        // CALL 'MVSWAIT' USING MVSWAIT-TIME.
        mvswait(mvswaitTime);
        // STOP RUN.
    }

    // COBOL: ACCEPT PARM-VALUE FROM SYSIN
    private void acceptParmValue(String[] args) {
        String line = readSysinLine();
        if (line == null && args != null && args.length > 0 && args[0] != null) {
            line = args[0];
        }
        if (line == null) {
            line = "";
        }
        Alpha.move(parmValue, 0, 8, line);
        // Alpha.move pads with spaces / truncates to field length
    }

    private String readSysinLine() {
        try {
            InputStream in = System.in;
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            int c;
            boolean any = false;
            while ((c = in.read()) != -1) {
                any = true;
                if (c == '\n') {
                    break;
                }
                if (c != '\r') {
                    bos.write(c);
                }
            }
            if (!any) {
                return null;
            }
            return new String(bos.toByteArray(), StandardCharsets.ISO_8859_1);
        } catch (IOException e) {
            return null;
        }
    }

    // COBOL: MOVE PARM-VALUE TO MVSWAIT-TIME (alphanumeric to unsigned numeric)
    private void moveParmToTime() {
        long v = 0;
        for (int i = 0; i < 8; i++) {
            int d = parmValue[i] & 0x0F;
            v = v * 10 + d;
        }
        // PIC 9(8): keep 8 low-order digits
        mvswaitTime = v % 100_000_000L;
    }

    // COBOL: CALL 'MVSWAIT' (system routine: wait given centiseconds)
    private void mvswait(long centiseconds) {
        long millis = centiseconds * 10L;
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
