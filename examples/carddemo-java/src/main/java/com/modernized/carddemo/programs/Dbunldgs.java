package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.time.LocalDate;

public final class Dbunldgs implements CobolProgram {

    // PCB layouts: DBDNAME(0,8) SEG-LEVEL(8,2) PCB-STATUS(10,2) PROCOPT(12,4)
    // FILLER COMP(16,4) SEG-NAME(20,8) KEYFB-NAME(28,4) NUM-SENSEGS(32,4) KEYFB(36,n)
    private static final int PCB_STATUS_OFF = 10;
    private static final int PCB_KEYFB_OFF = 36;

    private static final String FUNC_GN = "GN  ";
    private static final String FUNC_GNP = "GNP ";
    private static final String FUNC_ISRT = "ISRT";

    // SSAs
    private static final String ROOT_UNQUAL_SSA = "PAUTSUM0 ";
    private static final String CHILD_UNQUAL_SSA = "PAUTDTL1 ";

    private final CobRecord pautbpcb = new CobRecord(PCB_KEYFB_OFF + 255);
    private final CobRecord pasflpcb = new CobRecord(PCB_KEYFB_OFF + 100);
    private final CobRecord padflpcb = new CobRecord(PCB_KEYFB_OFF + 255);

    private final CobRecord opfil1Rec = new CobRecord(100);
    // ROOT-SEG-KEY (6 bytes comp-3) + CHILD-SEG-REC (200)
    private final CobRecord opfil2Rec = new CobRecord(206);

    private final CobRecord pendingAuthSummary = new CobRecord(100);
    private final CobRecord pendingAuthDetails = new CobRecord(200);

    private String currentDate = "000000";
    private String currentYyddd = "00000";

    private long wsAuthSmryProcCnt = 0;   // PIC 9(8)
    private long wsNoSumryRead = 0;       // S9(8) COMP
    private char wsEndOfRootSeg = ' ';
    private char wsEndOfChildSeg = ' ';
    private boolean moreAuths = false;
    private boolean endOfAuthdb = false;

    private int returnCode = 0;

    private static final class GobackException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        GobackException() {
            super(null, null, false, false);
        }
    }

    public Dbunldgs() {
        pautbpcb.fill((byte) ' ');
        pasflpcb.fill((byte) ' ');
        padflpcb.fill((byte) ' ');
        pendingAuthSummary.fill((byte) ' ');
        pendingAuthDetails.fill((byte) ' ');
        opfil1Rec.fill((byte) ' ');
        opfil2Rec.fill((byte) ' ');
    }

    public static void main(String[] a) {
        System.exit(new Dbunldgs().run(a));
    }

    @Override
    public int run(String[] args) {
        returnCode = 0;
        try {
            mainPara();
        } catch (GobackException g) {
            // GOBACK
        }
        return returnCode;
    }

    // COBOL: MAIN-PARA
    private void mainPara() {
        p1000Initialize();
        while (!(wsEndOfRootSeg == 'Y')) {
            p2000FindNextAuthSummary();
        }
        p4000FileClose();
        throw new GobackException();
    }

    // COBOL: 1000-INITIALIZE
    private void p1000Initialize() {
        LocalDate d = LocalDate.now();
        currentDate = String.format("%02d%02d%02d", d.getYear() % 100, d.getMonthValue(), d.getDayOfMonth());
        currentYyddd = String.format("%02d%03d", d.getYear() % 100, d.getDayOfYear());

        Display.line("STARTING PROGRAM DBUNLDGS::");
        Display.line("*-------------------------------------*");
        Display.line("TODAYS DATE            :", currentDate);
        Display.line(" ");
    }

    // COBOL: 2000-FIND-NEXT-AUTH-SUMMARY
    private void p2000FindNextAuthSummary() {
        pautbpcb.putAlpha(PCB_STATUS_OFF, 2, "  ");
        cbltdli(FUNC_GN, pautbpcb, pendingAuthSummary, ROOT_UNQUAL_SSA);

        if (pautStatus().equals("  ")) {
            wsNoSumryRead = (wsNoSumryRead + 1) % 100000000L;
            wsAuthSmryProcCnt = (wsAuthSmryProcCnt + 1) % 100000000L;
            opfil1Rec.copyFrom(pendingAuthSummary);
            // INITIALIZE ROOT-SEG-KEY (packed zero), CHILD-SEG-REC (spaces)
            opfil2Rec.putZoned(0, 0, 0, false, java.math.BigDecimal.ZERO);
            writePackedZero(opfil2Rec.bytes(), 0, 6);
            opfil2Rec.putAlpha(6, 200, "");
            // MOVE PA-ACCT-ID TO ROOT-SEG-KEY
            byte[] acct = pendingAuthSummary.get(0, 6);
            System.arraycopy(acct, 0, opfil2Rec.bytes(), 0, 6);
            if (isPackedNumeric(acct)) {
                p3100InsertParentSegGsam();
                wsEndOfChildSeg = ' ';
                while (!(wsEndOfChildSeg == 'Y')) {
                    p3000FindNextAuthDtl();
                }
            }
        }
        if (pautStatus().equals("GB")) {
            endOfAuthdb = true;
            wsEndOfRootSeg = 'Y';
        }
        if (!pautStatus().equals("  ") && !pautStatus().equals("GB")) {
            Display.line("AUTH SUM  GN FAILED  :", pautStatus());
            Display.line("KEY FEEDBACK AREA    :", pautbpcb.getAlpha(PCB_KEYFB_OFF, 255));
            p9999Abend();
        }
    }

    // COBOL: 3000-FIND-NEXT-AUTH-DTL
    private void p3000FindNextAuthDtl() {
        cbltdli(FUNC_GNP, pautbpcb, pendingAuthDetails, CHILD_UNQUAL_SSA);
        if (pautStatus().equals("  ")) {
            moreAuths = true;
            wsNoSumryRead = (wsNoSumryRead + 1) % 100000000L;
            wsAuthSmryProcCnt = (wsAuthSmryProcCnt + 1) % 100000000L;
            System.arraycopy(pendingAuthDetails.bytes(), 0, opfil2Rec.bytes(), 6, 200);
            p3200InsertChildSegGsam();
        }
        if (pautStatus().equals("GE")) {
            wsEndOfChildSeg = 'Y';
            Display.line("CHILD SEG FLAG GE : ", String.valueOf(wsEndOfChildSeg));
        }
        if (!pautStatus().equals("  ") && !pautStatus().equals("GE")) {
            Display.line("GNP CALL FAILED  :", pautStatus());
            Display.line("KFB AREA IN CHILD:", pautbpcb.getAlpha(PCB_KEYFB_OFF, 255));
            p9999Abend();
        }
        pautbpcb.putAlpha(PCB_STATUS_OFF, 2, "  ");
    }

    // COBOL: 3100-INSERT-PARENT-SEG-GSAM
    private void p3100InsertParentSegGsam() {
        cbltdli(FUNC_ISRT, pasflpcb, pendingAuthSummary, null);
        String st = pasflpcb.getAlpha(PCB_STATUS_OFF, 2);
        if (!st.equals("  ")) {
            Display.line("GSAM PARENT FAIL :", st);
            Display.line("KFB AREA IN GSAM:", pasflpcb.getAlpha(PCB_KEYFB_OFF, 100));
            p9999Abend();
        }
    }

    // COBOL: 3200-INSERT-CHILD-SEG-GSAM
    private void p3200InsertChildSegGsam() {
        cbltdli(FUNC_ISRT, padflpcb, pendingAuthDetails, null);
        String st = padflpcb.getAlpha(PCB_STATUS_OFF, 2);
        if (!st.equals("  ")) {
            Display.line("GSAM PARENT FAIL :", st);
            Display.line("KFB AREA IN GSAM:", padflpcb.getAlpha(PCB_KEYFB_OFF, 255));
            p9999Abend();
        }
    }

    // COBOL: 4000-FILE-CLOSE
    private void p4000FileClose() {
        Display.line("CLOSING THE FILE");
    }

    // COBOL: 9999-ABEND
    private void p9999Abend() {
        Display.line("DBUNLDGS ABENDING ...");
        returnCode = 16;
        throw new GobackException();
    }

    // CALL 'CBLTDLI' - IMS middleware, not available
    private void cbltdli(String func, CobRecord pcb, CobRecord segment, String ssa) {
        throw new UnsupportedOperationException(
                "IMS call CBLTDLI function '" + func.trim() + "' is not supported");
    }

    private String pautStatus() {
        return pautbpcb.getAlpha(PCB_STATUS_OFF, 2);
    }

    private static void writePackedZero(byte[] buf, int off, int len) {
        for (int i = 0; i < len; i++) {
            buf[off + i] = 0;
        }
        buf[off + len - 1] = 0x0C;
    }

    private static boolean isPackedNumeric(byte[] b) {
        int n = b.length;
        for (int i = 0; i < n; i++) {
            int hi = (b[i] >> 4) & 0x0F;
            int lo = b[i] & 0x0F;
            if (hi > 9) {
                return false;
            }
            if (i < n - 1) {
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
