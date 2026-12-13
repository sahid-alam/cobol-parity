package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;

public final class Cbpaup0c implements CobolProgram {

    /** Raised by 9999-ABEND to emulate GOBACK with RETURN-CODE 16. */
    private static final class AbendException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        AbendException() { super("CBPAUP0C ABENDING", null, false, false); }
    }

    // ---- WORKING-STORAGE ----
    private final String wsPgmname = "CBPAUP0C";
    private int currentDate;          // PIC 9(06)
    private int currentYyddd;         // PIC 9(05)
    private int wsAuthDate;           // PIC 9(05)
    private int wsExpiryDays;         // S9(4) COMP
    private int wsDayDiff;            // S9(4) COMP
    private int idx;                  // S9(4) COMP
    private long wsCurrAppId;         // PIC 9(11)

    private int wsNoChkp = 0;             // 9(8)
    private int wsAuthSmryProcCnt = 0;    // 9(8)
    private int wsTotRecWritten = 0;      // S9(8) COMP
    private int wsNoSumryRead = 0;        // S9(8) COMP
    private int wsNoSumryDeleted = 0;     // S9(8) COMP
    private int wsNoDtlRead = 0;          // S9(8) COMP
    private int wsNoDtlDeleted = 0;       // S9(8) COMP

    private char wsErrFlg = 'N';
    private char wsEndOfAuthdbFlag = 'N';
    private char wsMoreAuthsFlag = 'N';
    private char wsQualifyDeleteFlag = 'N';

    private String wkChkptId = "RMAD" + "0000";

    // IMS
    private String dibstat = "  ";
    private final int pautPcbNum = 2;

    // PRM-INFO (17 bytes)
    private final CobRecord prmInfo = new CobRecord(17);
    private static final int P_EXPIRY_DAYS = 0;   // 2
    private static final int P_CHKP_FREQ = 3;     // 5
    private static final int P_CHKP_DIS_FREQ = 9; // 5
    private static final int P_DEBUG_FLAG = 15;   // 1

    // PENDING-AUTH-SUMMARY (100 bytes)
    private final CobRecord sumry = new CobRecord(100);
    private static final int S_ACCT_ID = 0;        // S9(11) COMP-3, 6
    private static final int S_APPROVED_CNT = 50;  // S9(4) COMP
    private static final int S_DECLINED_CNT = 52;  // S9(4) COMP
    private static final int S_APPROVED_AMT = 54;  // S9(9)V99 COMP-3, 6
    private static final int S_DECLINED_AMT = 60;  // S9(9)V99 COMP-3, 6

    // PENDING-AUTH-DETAILS (200 bytes)
    private final CobRecord dtl = new CobRecord(200);
    private static final int D_AUTH_DATE_9C = 0;   // S9(5) COMP-3, 3
    private static final int D_RESP_CODE = 62;     // X(2)
    private static final int D_TRAN_AMT = 74;      // S9(10)V99 COMP-3, 7
    private static final int D_APPROVED_AMT = 81;  // S9(10)V99 COMP-3, 7

    public Cbpaup0c() {
        initRecords();
    }

    private void initRecords() {
        prmInfo.fill((byte) ' ');
        sumry.fill((byte) ' ');
        dtl.fill((byte) ' ');
    }

    // ---- 88-levels ----
    private boolean errFlgOn() { return wsErrFlg == 'Y'; }
    private boolean endOfAuthdb() { return wsEndOfAuthdbFlag == 'Y'; }
    private boolean moreAuths() { return wsMoreAuthsFlag == 'Y'; }
    private boolean noMoreAuths() { return wsMoreAuthsFlag == 'N'; }
    private boolean qualifiedForDelete() { return wsQualifyDeleteFlag == 'Y'; }
    private boolean debugOn() { return prmInfo.getAlpha(P_DEBUG_FLAG, 1).equals("Y"); }

    public static void main(String[] a) {
        System.exit(new Cbpaup0c().run(a));
    }

    @Override
    public int run(String[] args) {
        try {
            mainPara(args);
            return 0;
        } catch (AbendException e) {
            return 16;
        }
    }

    // COBOL: MAIN-PARA
    private void mainPara(String[] args) {
        p1000Initialize(args);

        p2000FindNextAuthSummary();

        while (!(errFlgOn() || endOfAuthdb())) {
            p3000FindNextAuthDtl();

            while (!noMoreAuths()) {
                p4000CheckIfExpired();

                if (qualifiedForDelete()) {
                    p5000DeleteAuthDtl();
                }

                p3000FindNextAuthDtl();
            }

            if (getBinary(sumry, S_APPROVED_CNT, 2) <= 0 && getBinary(sumry, S_APPROVED_CNT, 2) <= 0) {
                p6000DeleteAuthSummary();
            }

            if (wsAuthSmryProcCnt > numVal(prmInfo.getAlpha(P_CHKP_FREQ, 5))) {
                p9000TakeCheckpoint();

                wsAuthSmryProcCnt = 0;
            }
            p2000FindNextAuthSummary();
        }

        p9000TakeCheckpoint();

        Display.line(" ");
        Display.line("*-------------------------------------*");
        Display.line("# TOTAL SUMMARY READ  :", Display.binary(wsNoSumryRead, 4, true));
        Display.line("# SUMMARY REC DELETED :", Display.binary(wsNoSumryDeleted, 4, true));
        Display.line("# TOTAL DETAILS READ  :", Display.binary(wsNoDtlRead, 4, true));
        Display.line("# DETAILS REC DELETED :", Display.binary(wsNoDtlDeleted, 4, true));
        Display.line("*-------------------------------------*");
        Display.line(" ");
        // GOBACK
    }

    // COBOL: 1000-INITIALIZE
    private void p1000Initialize(String[] args) {
        java.time.LocalDate today = java.time.LocalDate.now();
        currentDate = (today.getYear() % 100) * 10000 + today.getMonthValue() * 100 + today.getDayOfMonth();
        currentYyddd = (today.getYear() % 100) * 1000 + today.getDayOfYear();

        // ACCEPT PRM-INFO FROM SYSIN
        String line = null;
        try {
            BufferedReader br = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.ISO_8859_1));
            line = br.readLine();
        } catch (java.io.IOException e) {
            line = null;
        }
        if ((line == null || line.isEmpty()) && args != null && args.length > 0 && args[0] != null) {
            line = args[0];
        }
        prmInfo.fill((byte) ' ');
        if (line != null) {
            prmInfo.putAlpha(0, 17, line);
        }

        Display.line("STARTING PROGRAM CBPAUP0C::");
        Display.line("*-------------------------------------*");
        Display.line("CBPAUP0C PARM RECEIVED :", prmInfo.getAlpha(0, 17));
        Display.line("TODAYS DATE            :", pad(currentYyddd, 5));
        Display.line(" ");

        String exp = prmInfo.getAlpha(P_EXPIRY_DAYS, 2);
        if (isDigits(exp)) {
            wsExpiryDays = Integer.parseInt(exp);
        } else {
            wsExpiryDays = 5;
        }
        String freq = prmInfo.getAlpha(P_CHKP_FREQ, 5);
        if (freq.trim().isEmpty() || freq.equals("0    ") || allChar(prmInfo.get(P_CHKP_FREQ, 5), (byte) 0)) {
            prmInfo.putAlpha(P_CHKP_FREQ, 5, "5");
        }
        String dis = prmInfo.getAlpha(P_CHKP_DIS_FREQ, 5);
        if (dis.trim().isEmpty() || dis.equals("0    ") || allChar(prmInfo.get(P_CHKP_DIS_FREQ, 5), (byte) 0)) {
            prmInfo.putAlpha(P_CHKP_DIS_FREQ, 5, "10");
        }
        if (!prmInfo.getAlpha(P_DEBUG_FLAG, 1).equals("Y")) {
            prmInfo.putAlpha(P_DEBUG_FLAG, 1, "N");
        }
    }

    // COBOL: 1000-EXIT
    // (EXIT paragraph - no logic)

    // COBOL: 2000-FIND-NEXT-AUTH-SUMMARY
    private void p2000FindNextAuthSummary() {
        if (debugOn()) {
            Display.line("DEBUG: AUTH SMRY READ : ", Display.binary(wsNoSumryRead, 4, true));
        }

        dibstat = dli("GN", "PAUTSUM0", sumry);

        if (dibstat.equals("  ")) {
            wsEndOfAuthdbFlag = 'N';
            wsNoSumryRead = wsNoSumryRead + 1;
            wsAuthSmryProcCnt = (wsAuthSmryProcCnt + 1) % 100000000;
            long acct = getPacked(sumry, S_ACCT_ID, 6, 0).abs().longValue();
            wsCurrAppId = acct % 100000000000L;
        } else if (dibstat.equals("GB")) {
            wsEndOfAuthdbFlag = 'Y';
        } else {
            Display.line("AUTH SUMMARY READ FAILED  :", dibstat);
            Display.line("SUMMARY READ BEFORE ABEND :", Display.binary(wsNoSumryRead, 4, true));
            p9999Abend();
        }
    }

    // COBOL: 3000-FIND-NEXT-AUTH-DTL
    private void p3000FindNextAuthDtl() {
        if (debugOn()) {
            Display.line("DEBUG: AUTH DTL READ : ", Display.binary(wsNoDtlRead, 4, true));
        }

        dibstat = dli("GNP", "PAUTDTL1", dtl);
        if (dibstat.equals("  ")) {
            wsMoreAuthsFlag = 'Y';
            wsNoDtlRead = wsNoDtlRead + 1;
        } else if (dibstat.equals("GE") || dibstat.equals("GB")) {
            wsMoreAuthsFlag = 'N';
        } else {
            Display.line("AUTH DETAIL READ FAILED  :", dibstat);
            Display.line("SUMMARY AUTH APP ID      :", acctIdDisplay());
            Display.line("DETAIL READ BEFORE ABEND :", Display.binary(wsNoDtlRead, 4, true));
            p9999Abend();
        }
    }

    // COBOL: 4000-CHECK-IF-EXPIRED
    private void p4000CheckIfExpired() {
        long authDate9c = getPacked(dtl, D_AUTH_DATE_9C, 3, 0).longValue();
        long diff = 99999L - authDate9c;
        wsAuthDate = (int) (Math.abs(diff) % 100000L);   // unsigned PIC 9(5)

        long dd = (long) currentYyddd - (long) wsAuthDate;
        wsDayDiff = (int) (dd % 10000L);                 // S9(4) COMP truncation

        if (wsDayDiff >= wsExpiryDays) {
            wsQualifyDeleteFlag = 'Y';

            if (dtl.getAlpha(D_RESP_CODE, 2).equals("00")) {
                putBinary(sumry, S_APPROVED_CNT, 2, getBinary(sumry, S_APPROVED_CNT, 2) - 1);
                BigDecimal v = getPacked(sumry, S_APPROVED_AMT, 6, 2)
                        .subtract(getPacked(dtl, D_APPROVED_AMT, 7, 2));
                putPacked(sumry, S_APPROVED_AMT, 6, 2, v);
            } else {
                putBinary(sumry, S_DECLINED_CNT, 2, getBinary(sumry, S_DECLINED_CNT, 2) - 1);
                BigDecimal v = getPacked(sumry, S_DECLINED_AMT, 6, 2)
                        .subtract(getPacked(dtl, D_TRAN_AMT, 7, 2));
                putPacked(sumry, S_DECLINED_AMT, 6, 2, v);
            }
        } else {
            wsQualifyDeleteFlag = 'N';
        }
    }

    // COBOL: 5000-DELETE-AUTH-DTL
    private void p5000DeleteAuthDtl() {
        if (debugOn()) {
            Display.line("DEBUG: AUTH DTL DLET : ", acctIdDisplay());
        }

        dibstat = dli("DLET", "PAUTDTL1", dtl);

        if (dibstat.equals("  ")) {
            wsNoDtlDeleted = wsNoDtlDeleted + 1;
        } else {
            Display.line("AUTH DETAIL DELETE FAILED :", dibstat);
            Display.line("AUTH APP ID               :", acctIdDisplay());
            p9999Abend();
        }
    }

    // COBOL: 6000-DELETE-AUTH-SUMMARY
    private void p6000DeleteAuthSummary() {
        if (debugOn()) {
            Display.line("DEBUG: AUTH SMRY DLET : ", acctIdDisplay());
        }

        dibstat = dli("DLET", "PAUTSUM0", sumry);

        if (dibstat.equals("  ")) {
            wsNoSumryDeleted = wsNoSumryDeleted + 1;
        } else {
            Display.line("AUTH SUMMARY DELETE FAILED :", dibstat);
            Display.line("AUTH APP ID                :", acctIdDisplay());
            p9999Abend();
        }
    }

    // COBOL: 9000-TAKE-CHECKPOINT
    private void p9000TakeCheckpoint() {
        dibstat = dli("CHKP", wkChkptId, null);

        if (dibstat.equals("  ")) {
            wsNoChkp = (wsNoChkp + 1) % 100000000;
            if (wsNoChkp >= numVal(prmInfo.getAlpha(P_CHKP_DIS_FREQ, 5))) {
                wsNoChkp = 0;
                Display.line("CHKP SUCCESS: AUTH COUNT - ", Display.binary(wsNoSumryRead, 4, true),
                        ", APP ID - ", pad(wsCurrAppId, 11));
            }
        } else {
            Display.line("CHKP FAILED: DIBSTAT - ", dibstat,
                    ", REC COUNT - ", Display.binary(wsNoSumryRead, 4, true),
                    ", APP ID - ", pad(wsCurrAppId, 11));
            p9999Abend();
        }
    }

    // COBOL: 9999-ABEND
    private void p9999Abend() {
        Display.line("CBPAUP0C ABENDING ...");
        throw new AbendException(); // MOVE 16 TO RETURN-CODE / GOBACK
    }

    // ---- IMS DL/I call (middleware; not available in this platform) ----
    private String dli(String function, String segmentOrId, CobRecord io) {
        throw new UnsupportedOperationException(
                "IMS DL/I call " + function + " (" + segmentOrId + ", PCB " + pautPcbNum
                        + ") is not supported in this environment");
    }

    // ---- helpers ----
    private String acctIdDisplay() {
        // PA-ACCT-ID is S9(11) COMP-3; DISPLAY shows signed zoned digits
        return Display.zoned(zonedFromPacked(getPacked(sumry, S_ACCT_ID, 6, 0), 11), 0, 11, true);
    }

    private static byte[] zonedFromPacked(BigDecimal v, int len) {
        byte[] b = new byte[len];
        Zoned.encode(b, 0, len, 0, true, v);
        return b;
    }

    private static String pad(long v, int digits) {
        String s = Long.toString(Math.abs(v));
        if (s.length() > digits) s = s.substring(s.length() - digits);
        return "0".repeat(digits - s.length()) + s;
    }

    private static boolean isDigits(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private static boolean allChar(byte[] b, byte v) {
        for (byte x : b) if (x != v) return false;
        return true;
    }

    /** Numeric value of an alphanumeric digits field (trailing spaces ignored, otherwise non-digits count as 0). */
    private static long numVal(String s) {
        int end = s.length();
        while (end > 0 && s.charAt(end - 1) == ' ') end--;
        long v = 0;
        for (int i = 0; i < end; i++) {
            char c = s.charAt(i);
            v = v * 10 + ((c >= '0' && c <= '9') ? (c - '0') : 0);
        }
        return v;
    }

    private static BigDecimal getPacked(CobRecord r, int off, int bytes, int scale) {
        byte[] b = r.bytes();
        BigInteger mag = BigInteger.ZERO;
        int digits = bytes * 2 - 1;
        for (int i = 0; i < bytes; i++) {
            int hi = (b[off + i] >> 4) & 0x0F;
            int lo = b[off + i] & 0x0F;
            mag = mag.multiply(BigInteger.TEN).add(BigInteger.valueOf(hi > 9 ? 0 : hi));
            if (i < bytes - 1) {
                mag = mag.multiply(BigInteger.TEN).add(BigInteger.valueOf(lo > 9 ? 0 : lo));
            }
        }
        int sign = b[off + bytes - 1] & 0x0F;
        boolean neg = (sign == 0x0D || sign == 0x0B);
        if (neg) mag = mag.negate();
        return new BigDecimal(mag, scale);
    }

    private static void putPacked(CobRecord r, int off, int bytes, int scale, BigDecimal v) {
        int digits = bytes * 2 - 1;
        BigDecimal t = v.setScale(scale, java.math.RoundingMode.DOWN);
        BigInteger unscaled = t.unscaledValue();
        boolean neg = unscaled.signum() < 0;
        BigInteger mag = unscaled.abs().mod(BigInteger.TEN.pow(digits));
        String ds = mag.toString();
        ds = "0".repeat(digits - ds.length()) + ds;
        byte[] b = r.bytes();
        for (int i = 0; i < bytes; i++) {
            int hi, lo;
            if (i < bytes - 1) {
                hi = ds.charAt(i * 2) - '0';
                lo = ds.charAt(i * 2 + 1) - '0';
            } else {
                hi = ds.charAt(digits - 1) - '0';
                lo = neg && mag.signum() != 0 || (neg) ? 0x0D : 0x0C;
            }
            b[off + i] = (byte) ((hi << 4) | lo);
        }
    }

    private static int getBinary(CobRecord r, int off, int bytes) {
        byte[] b = r.bytes();
        int v = (short) (((b[off] & 0xFF) << 8) | (b[off + 1] & 0xFF));
        return v;
    }

    private static void putBinary(CobRecord r, int off, int bytes, int v) {
        int t = v % 10000; // S9(4) COMP truncation
        byte[] b = r.bytes();
        b[off] = (byte) ((t >> 8) & 0xFF);
        b[off + 1] = (byte) (t & 0xFF);
    }
}
