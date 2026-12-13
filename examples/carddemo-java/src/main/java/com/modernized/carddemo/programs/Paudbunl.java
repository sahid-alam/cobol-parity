package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.io.IOException;
import java.time.LocalDate;

public final class Paudbunl implements CobolProgram {

    // ---- layout constants -------------------------------------------------
    private static final int PCB_LEN = 291;
    private static final int PCB_STATUS_OFF = 10;
    private static final int PCB_SEGNAME_OFF = 20;
    private static final int PCB_SEGLEVEL_OFF = 8;
    private static final int PCB_KEYFB_OFF = 36;
    private static final int PCB_KEYFB_LEN = 255;

    private static final int SUMMARY_LEN = 100;
    private static final int DETAIL_LEN = 198;
    private static final int OPFIL1_LEN = 100;
    private static final int ROOT_KEY_LEN = 6;
    private static final int CHILD_REC_LEN = 200;
    private static final int OPFIL2_LEN = ROOT_KEY_LEN + CHILD_REC_LEN;

    private static final String FUNC_GN = "GN  ";
    private static final String FUNC_GNP = "GNP ";

    private static final class AbendException extends RuntimeException {
        AbendException() {
            super(null, null, false, false);
        }
    }

    // ---- working storage --------------------------------------------------
    private String wsPgmname = "IMSUNLOD";
    private long currentDate;
    private long currentYyddd;
    private long wsNoSumryRead;
    private long wsAuthSmryProcCnt;
    private char wsEndOfRootSeg = ' ';
    private char wsEndOfChildSeg = ' ';
    private boolean endOfAuthdb = false;
    private boolean moreAuths = false;
    private String wsOutfl1Status = "  ";
    private String wsOutfl2Status = "  ";

    private final CobRecord pautbpcb = new CobRecord(PCB_LEN);
    private final CobRecord pendingAuthSummary = new CobRecord(SUMMARY_LEN);
    private final CobRecord pendingAuthDetails = new CobRecord(DETAIL_LEN);
    private final CobRecord opfil1Rec = new CobRecord(OPFIL1_LEN);
    private final CobRecord opfil2Rec = new CobRecord(OPFIL2_LEN);

    private FixedWriter opfile1;
    private FixedWriter opfile2;

    private int returnCode = 0;

    public Paudbunl() {
        pautbpcb.fill((byte) ' ');
        pendingAuthSummary.fill((byte) ' ');
        pendingAuthDetails.fill((byte) ' ');
        opfil1Rec.fill((byte) ' ');
        opfil2Rec.fill((byte) ' ');
    }

    public static void main(String[] a) {
        System.exit(new Paudbunl().run(a));
    }

    // COBOL: MAIN-PARA
    @Override
    public int run(String[] args) {
        returnCode = 0;
        try {
            p1000Initialize();
            while (wsEndOfRootSeg != 'Y') {
                p2000FindNextAuthSummary();
            }
            p4000FileClose();
        } catch (AbendException e) {
            // 9999-ABEND: RETURN-CODE 16, GOBACK
        } finally {
            closeQuietly(opfile1);
            closeQuietly(opfile2);
            opfile1 = null;
            opfile2 = null;
        }
        return returnCode;
    }

    private static void closeQuietly(FixedWriter w) {
        if (w != null) {
            try {
                w.close();
            } catch (IOException ignored) {
                // nothing further to do
            }
        }
    }

    // COBOL: 1000-INITIALIZE
    private void p1000Initialize() {
        LocalDate today = LocalDate.now();
        currentDate = (today.getYear() % 100) * 10000L + today.getMonthValue() * 100L + today.getDayOfMonth();
        currentYyddd = (today.getYear() % 100) * 1000L + today.getDayOfYear();

        Display.line("STARTING PROGRAM PAUDBUNL::");
        Display.line("*-------------------------------------*");
        Display.line("TODAYS DATE            :", String.format("%06d", currentDate));
        Display.line(" ");

        try {
            opfile1 = new FixedWriter(Dd.path("OUTFIL1"), OPFIL1_LEN);
            wsOutfl1Status = "00";
        } catch (IOException | RuntimeException e) {
            wsOutfl1Status = "37";
        }
        if (wsOutfl1Status.equals("  ") || wsOutfl1Status.equals("00")) {
            // CONTINUE
        } else {
            Display.line("ERROR IN OPENING OPFILE1:", wsOutfl1Status);
            p9999Abend();
        }

        try {
            opfile2 = new FixedWriter(Dd.path("OUTFIL2"), OPFIL2_LEN);
            wsOutfl2Status = "00";
        } catch (IOException | RuntimeException e) {
            wsOutfl2Status = "37";
        }
        if (wsOutfl2Status.equals("  ") || wsOutfl2Status.equals("00")) {
            // CONTINUE
        } else {
            Display.line("ERROR IN OPENING OPFILE2:", wsOutfl2Status);
            p9999Abend();
        }
    }

    // COBOL: 2000-FIND-NEXT-AUTH-SUMMARY
    private void p2000FindNextAuthSummary() {
        pautbpcb.putAlpha(PCB_STATUS_OFF, 2, "  ");
        cbltdli(FUNC_GN, pautbpcb, pendingAuthSummary, "PAUTSUM0 ");

        if (pcbStatus().equals("  ")) {
            wsNoSumryRead = (wsNoSumryRead + 1) % 100000000L;
            wsAuthSmryProcCnt = (wsAuthSmryProcCnt + 1) % 100000000L;
            opfil1Rec.copyFrom(pendingAuthSummary);
            // INITIALIZE ROOT-SEG-KEY (packed zero), INITIALIZE CHILD-SEG-REC (spaces)
            byte[] zeroKey = new byte[] {0, 0, 0, 0, 0, 0x0C};
            System.arraycopy(zeroKey, 0, opfil2Rec.bytes(), 0, ROOT_KEY_LEN);
            for (int i = ROOT_KEY_LEN; i < OPFIL2_LEN; i++) {
                opfil2Rec.bytes()[i] = (byte) ' ';
            }
            // MOVE PA-ACCT-ID TO ROOT-SEG-KEY
            System.arraycopy(pendingAuthSummary.bytes(), 0, opfil2Rec.bytes(), 0, ROOT_KEY_LEN);
            if (isPackedNumeric(pendingAuthSummary.bytes(), 0, ROOT_KEY_LEN)) {
                writeOpfil1();
                wsEndOfChildSeg = ' ';
                while (wsEndOfChildSeg != 'Y') {
                    p3000FindNextAuthDtl();
                }
            }
        }
        if (pcbStatus().equals("GB")) {
            endOfAuthdb = true;
            wsEndOfRootSeg = 'Y';
        }
        if (!pcbStatus().equals("  ") && !pcbStatus().equals("GB")) {
            Display.line("AUTH SUM  GN FAILED  :", pcbStatus());
            Display.line("KEY FEEDBACK AREA    :", pautbpcb.getAlpha(PCB_KEYFB_OFF, PCB_KEYFB_LEN));
            p9999Abend();
        }
    }

    // COBOL: 3000-FIND-NEXT-AUTH-DTL
    private void p3000FindNextAuthDtl() {
        cbltdli(FUNC_GNP, pautbpcb, pendingAuthDetails, "PAUTDTL1 ");

        if (pcbStatus().equals("  ")) {
            moreAuths = true;
            wsNoSumryRead = (wsNoSumryRead + 1) % 100000000L;
            wsAuthSmryProcCnt = (wsAuthSmryProcCnt + 1) % 100000000L;
            // MOVE PENDING-AUTH-DETAILS TO CHILD-SEG-REC (space padded to 200)
            byte[] buf = opfil2Rec.bytes();
            for (int i = ROOT_KEY_LEN; i < OPFIL2_LEN; i++) {
                buf[i] = (byte) ' ';
            }
            System.arraycopy(pendingAuthDetails.bytes(), 0, buf, ROOT_KEY_LEN, DETAIL_LEN);
            writeOpfil2();
        }
        if (pcbStatus().equals("GE")) {
            wsEndOfChildSeg = 'Y';
            Display.line("CHILD SEG FLAG GE : ", String.valueOf(wsEndOfChildSeg));
        }
        if (!pcbStatus().equals("  ") && !pcbStatus().equals("GE")) {
            Display.line("GNP CALL FAILED  :", pcbStatus());
            Display.line("KFB AREA IN CHILD:", pautbpcb.getAlpha(PCB_KEYFB_OFF, PCB_KEYFB_LEN));
            p9999Abend();
        }
        pautbpcb.putAlpha(PCB_STATUS_OFF, 2, "  ");
    }

    // COBOL: 4000-FILE-CLOSE
    private void p4000FileClose() {
        Display.line("CLOSING THE FILE");
        try {
            if (opfile1 != null) {
                opfile1.close();
            }
            wsOutfl1Status = "00";
        } catch (IOException e) {
            wsOutfl1Status = "30";
        }
        opfile1 = null;
        if (wsOutfl1Status.equals("  ") || wsOutfl1Status.equals("00")) {
            // CONTINUE
        } else {
            Display.line("ERROR IN CLOSING 1ST FILE:", wsOutfl1Status);
        }
        try {
            if (opfile2 != null) {
                opfile2.close();
            }
            wsOutfl2Status = "00";
        } catch (IOException e) {
            wsOutfl2Status = "30";
        }
        opfile2 = null;
        if (wsOutfl2Status.equals("  ") || wsOutfl2Status.equals("00")) {
            // CONTINUE
        } else {
            Display.line("ERROR IN CLOSING 2ND FILE:", wsOutfl2Status);
        }
    }

    // COBOL: 9999-ABEND
    private void p9999Abend() {
        Display.line("IMSUNLOD ABENDING ...");
        returnCode = 16;
        throw new AbendException();
    }

    // ---- helpers ----------------------------------------------------------

    // COBOL: WRITE OPFIL1-REC
    private void writeOpfil1() {
        try {
            opfile1.write(opfil1Rec);
            wsOutfl1Status = "00";
        } catch (IOException e) {
            wsOutfl1Status = "30";
        }
    }

    // COBOL: WRITE OPFIL2-REC
    private void writeOpfil2() {
        try {
            opfile2.write(opfil2Rec);
            wsOutfl2Status = "00";
        } catch (IOException e) {
            wsOutfl2Status = "30";
        }
    }

    private String pcbStatus() {
        return pautbpcb.getAlpha(PCB_STATUS_OFF, 2);
    }

    // COBOL: CALL 'CBLTDLI' (IMS middleware, not available)
    private void cbltdli(String func, CobRecord pcb, CobRecord segment, String ssa) {
        throw new UnsupportedOperationException(
                "IMS call CBLTDLI " + func.trim() + " (SSA " + ssa.trim() + ") is not supported");
    }

    // COBOL: IF PA-ACCT-ID IS NUMERIC (packed decimal class test)
    private static boolean isPackedNumeric(byte[] b, int off, int len) {
        for (int i = 0; i < len; i++) {
            int v = b[off + i] & 0xFF;
            int hi = v >> 4;
            int lo = v & 0x0F;
            if (hi > 9) {
                return false;
            }
            if (i < len - 1) {
                if (lo > 9) {
                    return false;
                }
            } else {
                if (lo != 0x0C && lo != 0x0D && lo != 0x0F) {
                    return false;
                }
            }
        }
        return true;
    }
}
