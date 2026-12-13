package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

public final class Paudblod implements CobolProgram {

    /** Thrown to emulate GOBACK from inside a performed paragraph. */
    private static final class GoBack extends RuntimeException {
        private static final long serialVersionUID = 1L;
        GoBack() { super(null, null, false, false); }
    }

    private static final int INFIL1_LEN = 100;
    private static final int INFIL2_LEN = 206; // 6 (COMP-3 S9(11)) + 200

    // FILE SECTION
    private final CobRecord infil1Rec = new CobRecord(INFIL1_LEN);
    private final CobRecord infil2Rec = new CobRecord(INFIL2_LEN);

    private List<byte[]> infile1Data;
    private List<byte[]> infile2Data;
    private int infile1Pos;
    private int infile2Pos;

    // WORKING-STORAGE
    private String wsInfil1Status = "  ";
    private String wsInfil2Status = "  ";
    private String endRootSegFile = " ";
    private String endChildSegFile = " ";
    private int currentDate;   // PIC 9(06)
    private int currentYyddd;  // PIC 9(05)

    // ROOT-QUAL-SSA (26 bytes)
    private final CobRecord rootQualSsa = new CobRecord(26);
    // ROOT-UNQUAL-SSA / CHILD-UNQUAL-SSA (9 bytes)
    private final CobRecord rootUnqualSsa = new CobRecord(9);
    private final CobRecord childUnqualSsa = new CobRecord(9);

    // Segments
    private final CobRecord pendingAuthSummary = new CobRecord(100);
    private final CobRecord pendingAuthDetails = new CobRecord(200);

    // FUNC codes
    private static final String FUNC_GU = "GU  ";
    private static final String FUNC_ISRT = "ISRT";

    // PAUTBPCB (8+2+2+4+4+8+4+4+255 = 291)
    private static final int PCB_LEN = 291;
    private static final int PCB_STATUS_OFF = 12;
    private static final int PCB_KEYFB_OFF = 36;
    private final CobRecord pautbpcb = new CobRecord(PCB_LEN);

    public Paudblod() {
        rootQualSsa.putAlpha(0, 8, "PAUTSUM0");
        rootQualSsa.putAlpha(8, 1, "(");
        rootQualSsa.putAlpha(9, 8, "ACCNTID ");
        rootQualSsa.putAlpha(17, 2, "EQ");
        // 19..24 QUAL-SSA-KEY-VALUE COMP-3
        rootQualSsa.putAlpha(25, 1, ")");
        rootUnqualSsa.putAlpha(0, 8, "PAUTSUM0");
        rootUnqualSsa.putAlpha(8, 1, " ");
        childUnqualSsa.putAlpha(0, 8, "PAUTDTL1");
        childUnqualSsa.putAlpha(8, 1, " ");
        pautbpcb.fill((byte) ' ');
    }

    public static void main(String[] a) {
        System.exit(new Paudblod().run(a));
    }

    @Override
    public int run(String[] args) {
        int rc = 0;
        try {
            mainPara();
        } catch (GoBack g) {
            rc = returnCode;
        }
        return rc;
    }

    private int returnCode = 0;

    private String pcbStatus() {
        return pautbpcb.getAlpha(PCB_STATUS_OFF, 2);
    }

    private boolean pcbStatusSpaces() {
        return "  ".equals(pcbStatus());
    }

    private static boolean statusOk(String s) {
        return "  ".equals(s) || "00".equals(s);
    }

    // COBOL: MAIN-PARA
    private void mainPara() {
        Display.line("STARTING PAUDBLOD");
        p1000Initialize();
        while (!"Y".equals(endRootSegFile)) {
            p2000ReadRootSegFile();
        }
        while (!"Y".equals(endChildSegFile)) {
            p3000ReadChildSegFile();
        }
        p4000FileClose();
        throw new GoBack();
    }

    // COBOL: 1000-INITIALIZE
    private void p1000Initialize() {
        LocalDate d = LocalDate.now();
        currentDate = (d.getYear() % 100) * 10000 + d.getMonthValue() * 100 + d.getDayOfMonth();
        currentYyddd = (d.getYear() % 100) * 1000 + d.getDayOfYear();

        Display.line("*-------------------------------------*");
        Display.line("TODAYS DATE            :", String.format("%06d", currentDate));
        Display.line(" ");

        // OPEN INPUT INFILE1
        wsInfil1Status = openInput("INFILE1", INFIL1_LEN, 1);
        if (statusOk(wsInfil1Status)) {
            // CONTINUE
        } else {
            Display.line("ERROR IN OPENING INFILE1:", wsInfil1Status);
            p9999Abend();
        }

        // OPEN INPUT INFILE2
        wsInfil2Status = openInput("INFILE2", INFIL2_LEN, 2);
        if (statusOk(wsInfil2Status)) {
            // CONTINUE
        } else {
            Display.line("ERROR IN OPENING INFILE2:", wsInfil2Status);
            p9999Abend();
        }
    }

    private String openInput(String dd, int recLen, int which) {
        try {
            Path p = Dd.path(dd);
            if (p == null || !Files.exists(p)) {
                return "35";
            }
            List<byte[]> data = LineSeq.read(p, recLen);
            if (which == 1) {
                infile1Data = data;
                infile1Pos = 0;
            } else {
                infile2Data = data;
                infile2Pos = 0;
            }
            return "00";
        } catch (IOException e) {
            return "35";
        }
    }

    // COBOL: 2000-READ-ROOT-SEG-FILE
    private void p2000ReadRootSegFile() {
        // READ INFILE1
        if (infile1Data != null && infile1Pos < infile1Data.size()) {
            infil1Rec.fill((byte) ' ');
            infil1Rec.putAlpha(0, INFIL1_LEN, infile1Data.get(infile1Pos++));
            wsInfil1Status = "00";
        } else {
            wsInfil1Status = "10";
        }

        if (statusOk(wsInfil1Status)) {
            // MOVE INFIL1-REC TO PENDING-AUTH-SUMMARY
            pendingAuthSummary.putAlpha(0, 100, infil1Rec.get(0, INFIL1_LEN));
            p2100InsertRootSeg();
        } else {
            if ("10".equals(wsInfil1Status)) {
                endRootSegFile = "Y";
            } else {
                Display.line("ERROR READING ROOT SEG INFILE");
            }
        }
    }

    // COBOL: 2100-INSERT-ROOT-SEG
    private void p2100InsertRootSeg() {
        cbltdli(FUNC_ISRT, pautbpcb, pendingAuthSummary, rootUnqualSsa);
        Display.line(" *******************************");
        Display.line(" *******************************");
        if (pcbStatusSpaces()) {
            Display.line("ROOT INSERT SUCCESS    ");
        }
        if ("II".equals(pcbStatus())) {
            Display.line("ROOT SEGMENT ALREADY IN DB");
        }
        if (!pcbStatusSpaces() && !"II".equals(pcbStatus())) {
            Display.line("ROOT INSERT FAILED  :", pcbStatus());
            p9999Abend();
        }
    }

    // COBOL: 3000-READ-CHILD-SEG-FILE
    private void p3000ReadChildSegFile() {
        // READ INFILE2
        if (infile2Data != null && infile2Pos < infile2Data.size()) {
            infil2Rec.fill((byte) ' ');
            infil2Rec.putAlpha(0, INFIL2_LEN, infile2Data.get(infile2Pos++));
            wsInfil2Status = "00";
        } else {
            wsInfil2Status = "10";
        }

        if (statusOk(wsInfil2Status)) {
            if (rootSegKeyIsNumeric()) {
                // MOVE ROOT-SEG-KEY TO QUAL-SSA-KEY-VALUE (COMP-3 to COMP-3, same pic)
                rootQualSsa.putAlpha(19, 6, infil2Rec.get(0, 6));
                // MOVE CHILD-SEG-REC TO PENDING-AUTH-DETAILS
                pendingAuthDetails.putAlpha(0, 200, infil2Rec.get(6, 200));
                p3100InsertChildSeg();
            }
        } else {
            if ("10".equals(wsInfil2Status)) {
                endChildSegFile = "Y";
            } else {
                Display.line("ERROR READING CHILD SEG INFILE");
            }
        }
    }

    /** IS NUMERIC test for PIC S9(11) COMP-3 (6 bytes: 11 digit nibbles + sign nibble). */
    private boolean rootSegKeyIsNumeric() {
        byte[] b = infil2Rec.get(0, 6);
        for (int i = 0; i < 6; i++) {
            int hi = (b[i] >> 4) & 0x0F;
            int lo = b[i] & 0x0F;
            if (hi > 9) {
                return false;
            }
            if (i < 5) {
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

    // COBOL: 3100-INSERT-CHILD-SEG
    private void p3100InsertChildSeg() {
        // INITIALIZE PAUT-PCB-STATUS
        pautbpcb.putAlpha(PCB_STATUS_OFF, 2, "  ");
        cbltdli(FUNC_GU, pautbpcb, pendingAuthSummary, rootQualSsa);
        Display.line("***************************");
        Display.line("***************************");
        if (pcbStatusSpaces()) {
            Display.line("GU CALL TO ROOT SEG SUCCESS");
            p3200InsertImsCall();
            if (!pcbStatusSpaces() && !"II".equals(pcbStatus())) {
                Display.line("ROOT GU CALL FAIL:", pcbStatus());
                Display.line("KFB AREA IN CHILD:", pautbpcb.getAlpha(PCB_KEYFB_OFF, 255));
                p9999Abend();
            }
        }
    }

    // COBOL: 3200-INSERT-IMS-CALL
    private void p3200InsertImsCall() {
        cbltdli(FUNC_ISRT, pautbpcb, pendingAuthDetails, childUnqualSsa);

        if (pcbStatusSpaces()) {
            Display.line("CHILD SEGMENT INSERTED SUCCESS");
        }
        if ("II".equals(pcbStatus())) {
            Display.line("CHILD SEGMENT ALREADY IN DB");
        }
        if (!pcbStatusSpaces() && !"II".equals(pcbStatus())) {
            Display.line("INSERT CALL FAIL FOR CHILD:", pcbStatus());
            Display.line("KFB AREA IN CHILD:", pautbpcb.getAlpha(PCB_KEYFB_OFF, 255));
            p9999Abend();
        }
    }

    // COBOL: 4000-FILE-CLOSE
    private void p4000FileClose() {
        Display.line("CLOSING THE FILE");
        // CLOSE INFILE1
        infile1Data = null;
        wsInfil1Status = "00";
        if (statusOk(wsInfil1Status)) {
            // CONTINUE
        } else {
            Display.line("ERROR IN CLOSING 1ST FILE:", wsInfil1Status);
        }
        // CLOSE INFILE2
        infile2Data = null;
        wsInfil2Status = "00";
        if (statusOk(wsInfil2Status)) {
            // CONTINUE
        } else {
            Display.line("ERROR IN CLOSING 2ND FILE:", wsInfil2Status);
        }
    }

    // COBOL: 9999-ABEND
    private void p9999Abend() {
        Display.line("IMS LOAD ABENDING ...");
        returnCode = 16;
        throw new GoBack();
    }

    /** CALL 'CBLTDLI' - IMS DL/I middleware is not available. */
    private void cbltdli(String func, CobRecord pcb, CobRecord ioArea, CobRecord ssa) {
        throw new UnsupportedOperationException(
                "IMS DL/I call CBLTDLI (function " + func.trim() + ") is not supported");
    }
}
