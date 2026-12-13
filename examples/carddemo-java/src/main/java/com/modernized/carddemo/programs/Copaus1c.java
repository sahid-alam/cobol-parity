package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Copaus1c implements CobolProgram {

    // ---- constants (WORKING-STORAGE literals) ----
    private static final String WS_PGM_AUTH_DTL = "COPAUS1C";
    private static final String WS_PGM_AUTH_SMRY = "COPAUS0C";
    private static final String WS_PGM_AUTH_FRAUD = "COPAUS2C";
    private static final String WS_CICS_TRANID = "CPVD";
    private static final String MAP_NAME = "COPAU1A";
    private static final String MAPSET_NAME = "COPAU01";
    private static final String PSB_NAME = "PSBPAUTB";

    private static final String[] DECLINE_TABLE = {
        "0000APPROVED", "3100INVALID CARD", "4100INSUFFICNT FUND", "4200CARD NOT ACTIVE",
        "4300ACCOUNT CLOSED", "4400EXCED DAILY LMT", "5100CARD FRAUD", "5200MERCHANT FRAUD",
        "5300LOST CARD", "9000UNKNOWN"
    };

    // CARDDEMO-COMMAREA offsets
    private static final int CM_FROM_TRANID = 0;
    private static final int CM_FROM_PROGRAM = 4;
    private static final int CM_TO_PROGRAM = 16;
    private static final int CM_PGM_CONTEXT = 33;
    private static final int CM_CUST_ID = 34;
    private static final int CM_ACCT_ID = 118;
    private static final int CM_PAU_SELECTED = 161;
    private static final int CM_FRAUD_DATA = 380;
    private static final int CM_LEN = 480;

    // PENDING-AUTH-DETAILS offsets
    private static final int D_KEY = 0;
    private static final int D_ORIG_DATE = 8;
    private static final int D_ORIG_TIME = 14;
    private static final int D_CARD_NUM = 20;
    private static final int D_AUTH_TYPE = 36;
    private static final int D_EXPIRY = 40;
    private static final int D_MSG_SOURCE = 50;
    private static final int D_RESP_CODE = 62;
    private static final int D_RESP_REASON = 64;
    private static final int D_PROC_CODE = 68;
    private static final int D_APPROVED_AMT = 81;
    private static final int D_MCC = 88;
    private static final int D_POS_ENTRY = 95;
    private static final int D_MERCH_ID = 97;
    private static final int D_MERCH_NAME = 112;
    private static final int D_MERCH_CITY = 134;
    private static final int D_MERCH_STATE = 147;
    private static final int D_MERCH_ZIP = 149;
    private static final int D_TRAN_ID = 158;
    private static final int D_MATCH = 173;
    private static final int D_FRAUD = 174;
    private static final int D_FRAUD_DATE = 175;
    private static final int D_LEN = 200;

    // WS-FRAUD-DATA offsets
    private static final int F_ACCT = 0;
    private static final int F_CUST = 11;
    private static final int F_AUTH_REC = 20;
    private static final int F_ACTION = 220;
    private static final int F_STATUS = 221;
    private static final int F_MSG = 222;
    private static final int F_LEN = 272;

    private static final byte DFHRED = (byte) '2';
    private static final byte DFHGREEN = (byte) '4';

    // ---- working storage ----
    private final CobRecord commarea = new CobRecord(CM_LEN);
    private final CobRecord details = new CobRecord(D_LEN);
    private final CobRecord summary = new CobRecord(100);
    private final CobRecord fraud = new CobRecord(F_LEN);
    private final byte[] wsMessage = new byte[80];
    private final byte[] wsAcctId = new byte[11];
    private final byte[] wsAuthKey = new byte[8];
    private boolean errFlg;
    private boolean authsEof;
    private boolean sendErase;
    private boolean imsPsbSchd;
    private String imsReturnCode = "  ";
    private Map<String, String> out = new LinkedHashMap<>();
    private CicsContext cics;

    public Copaus1c() {
    }

    // COBOL: MAIN-PARA
    @Override
    public void handle(CicsContext cics) {
        this.cics = cics;
        errFlg = false;
        sendErase = true;
        java.util.Arrays.fill(wsMessage, (byte) ' ');
        out = new LinkedHashMap<>();
        out.put("ERRMSG", " ".repeat(78));
        imsPsbSchd = false;
        authsEof = false;

        int eibcalen = cics.eibcalen();
        if (eibcalen == 0) {
            initializeCommarea();
            commarea.putAlpha(CM_TO_PROGRAM, 8, WS_PGM_AUTH_SMRY);
            returnToPrevScreen();
            return;
        } else {
            byte[] ca = cics.commarea();
            byte[] src = new byte[Math.min(eibcalen, ca.length)];
            System.arraycopy(ca, 0, src, 0, src.length);
            Alpha.move(commarea.bytes(), 0, CM_LEN, src);
            commarea.putAlpha(CM_FRAUD_DATA, 100, " ".repeat(100));
            if (!pgmReenter()) {
                commarea.bytes()[CM_PGM_CONTEXT] = (byte) '1';
                processEnterKey();
                sendAuthviewScreen();
            } else {
                receiveAuthviewScreen();
                String aid = cics.eibaid();
                switch (aid == null ? "" : aid) {
                    case "ENTER":
                        processEnterKey();
                        sendAuthviewScreen();
                        break;
                    case "PF3":
                        commarea.putAlpha(CM_TO_PROGRAM, 8, WS_PGM_AUTH_SMRY);
                        returnToPrevScreen();
                        return;
                    case "PF5":
                        markAuthFraud();
                        sendAuthviewScreen();
                        break;
                    case "PF8":
                        processPf8Key();
                        sendAuthviewScreen();
                        break;
                    default:
                        processEnterKey();
                        setMessage("Invalid key pressed. Please see below...");
                        sendAuthviewScreen();
                        break;
                }
            }
        }
        cics.returnTo(WS_CICS_TRANID, commarea.copyOut());
    }

    // COBOL: PROCESS-ENTER-KEY
    private void processEnterKey() {
        out = new LinkedHashMap<>(); // MOVE LOW-VALUES TO COPAU1AO
        if (acctIdNumeric() && selectedNotBlank()) {
            System.arraycopy(commarea.bytes(), CM_ACCT_ID, wsAcctId, 0, 11);
            System.arraycopy(commarea.bytes(), CM_PAU_SELECTED, wsAuthKey, 0, 8);
            readAuthRecord();
            if (imsPsbSchd) {
                imsPsbSchd = false;
                takeSyncpoint();
            }
        } else {
            errFlg = true;
        }
        populateAuthDetails();
    }

    // COBOL: MARK-AUTH-FRAUD
    private void markAuthFraud() {
        System.arraycopy(commarea.bytes(), CM_ACCT_ID, wsAcctId, 0, 11);
        System.arraycopy(commarea.bytes(), CM_PAU_SELECTED, wsAuthKey, 0, 8);
        readAuthRecord();

        if (details.bytes()[D_FRAUD] == (byte) 'F') {
            details.bytes()[D_FRAUD] = (byte) 'R';
            fraud.bytes()[F_ACTION] = (byte) 'R';
        } else {
            details.bytes()[D_FRAUD] = (byte) 'F';
            fraud.bytes()[F_ACTION] = (byte) 'F';
        }
        fraud.putAlpha(F_AUTH_REC, 200, details.copyOut());
        fraud.putAlpha(F_ACCT, 11, commarea.get(CM_ACCT_ID, 11));
        fraud.putAlpha(F_CUST, 9, commarea.get(CM_CUST_ID, 9));

        int resp = cics.link(WS_PGM_AUTH_FRAUD, fraud.bytes());
        if (resp == CicsContext.NORMAL) {
            if (fraud.bytes()[F_STATUS] == (byte) 'S') {
                updateAuthDetails();
            } else {
                Alpha.move(wsMessage, 0, 80, fraud.get(F_MSG, 50));
                rollBack();
            }
        } else {
            rollBack();
        }

        System.arraycopy(details.bytes(), D_KEY, commarea.bytes(), CM_PAU_SELECTED, 8);
        populateAuthDetails();
    }

    // COBOL: PROCESS-PF8-KEY
    private void processPf8Key() {
        System.arraycopy(commarea.bytes(), CM_ACCT_ID, wsAcctId, 0, 11);
        System.arraycopy(commarea.bytes(), CM_PAU_SELECTED, wsAuthKey, 0, 8);
        readAuthRecord();
        readNextAuthRecord();

        if (imsPsbSchd) {
            imsPsbSchd = false;
            takeSyncpoint();
        }

        if (authsEof) {
            sendErase = false;
            setMessage("Already at the last Authorization...");
        } else {
            System.arraycopy(details.bytes(), D_KEY, commarea.bytes(), CM_PAU_SELECTED, 8);
            populateAuthDetails();
        }
    }

    // COBOL: POPULATE-AUTH-DETAILS
    private void populateAuthDetails() {
        if (errFlg) {
            return;
        }
        byte[] d = details.bytes();
        fld("CARDNUM", 16, Alpha.get(d, D_CARD_NUM, 16));

        String yy = Alpha.get(d, D_ORIG_DATE, 2);
        String mm = Alpha.get(d, D_ORIG_DATE + 2, 2);
        String dd = Alpha.get(d, D_ORIG_DATE + 4, 2);
        String wsAuthDate = mm + "/" + dd + "/" + yy;
        fld("AUTHDT", 10, wsAuthDate);

        String wsAuthTime = Alpha.get(d, D_ORIG_TIME, 2) + ":" + Alpha.get(d, D_ORIG_TIME + 2, 2)
                + ":" + Alpha.get(d, D_ORIG_TIME + 4, 2);
        fld("AUTHTM", 10, wsAuthTime);

        BigDecimal amt = unpack(d, D_APPROVED_AMT, 7, 2);
        fld("AUTHAMT", 12, editAmount(amt));

        if ("00".equals(Alpha.get(d, D_RESP_CODE, 2))) {
            fld("AUTHRSP", 1, "A");
            out.put("AUTHRSPC", String.valueOf((char) (DFHGREEN & 0xFF)));
        } else {
            fld("AUTHRSP", 1, "D");
            out.put("AUTHRSPC", String.valueOf((char) (DFHRED & 0xFF)));
        }

        String reason = Alpha.get(d, D_RESP_REASON, 4);
        String rsn = null;
        for (String e : DECLINE_TABLE) {
            String code = padTo(e, 20).substring(0, 4);
            if (code.equals(reason)) {
                rsn = reason + "-" + padTo(e, 20).substring(4, 19);
                break;
            }
        }
        if (rsn == null) {
            rsn = "9999-ERROR";
        }
        fld("AUTHRSN", 20, rsn);

        fld("AUTHCD", 6, Alpha.get(d, D_PROC_CODE, 6));
        fld("POSEMD", 4, Alpha.get(d, D_POS_ENTRY, 2));
        fld("AUTHSRC", 10, Alpha.get(d, D_MSG_SOURCE, 6));
        fld("MCCCD", 4, Alpha.get(d, D_MCC, 4));

        fld("CRDEXP", 5, Alpha.get(d, D_EXPIRY, 2) + "/" + Alpha.get(d, D_EXPIRY + 2, 2));

        fld("AUTHTYP", 14, Alpha.get(d, D_AUTH_TYPE, 4));
        fld("TRNID", 15, Alpha.get(d, D_TRAN_ID, 15));
        fld("AUTHMTC", 1, Alpha.get(d, D_MATCH, 1));

        if (d[D_FRAUD] == (byte) 'F' || d[D_FRAUD] == (byte) 'R') {
            fld("AUTHFRD", 10, Alpha.get(d, D_FRAUD, 1) + "-" + Alpha.get(d, D_FRAUD_DATE, 8));
        } else {
            fld("AUTHFRD", 10, "-");
        }

        fld("MERNAME", 25, Alpha.get(d, D_MERCH_NAME, 22));
        fld("MERID", 15, Alpha.get(d, D_MERCH_ID, 15));
        fld("MERCITY", 25, Alpha.get(d, D_MERCH_CITY, 13));
        fld("MERST", 2, Alpha.get(d, D_MERCH_STATE, 2));
        fld("MERZIP", 10, Alpha.get(d, D_MERCH_ZIP, 9));
    }

    // COBOL: RETURN-TO-PREV-SCREEN
    private void returnToPrevScreen() {
        commarea.putAlpha(CM_FROM_TRANID, 4, WS_CICS_TRANID);
        commarea.putAlpha(CM_FROM_PROGRAM, 8, WS_PGM_AUTH_DTL);
        commarea.bytes()[CM_PGM_CONTEXT] = (byte) '0';
        String to = commarea.getAlpha(CM_TO_PROGRAM, 8).trim();
        cics.xctl(to, commarea.copyOut());
    }

    // COBOL: SEND-AUTHVIEW-SCREEN
    private void sendAuthviewScreen() {
        populateHeaderInfo();
        fld("ERRMSG", 78, Alpha.get(wsMessage, 0, 80));
        out.put("CARDNUML", "-1");
        cics.sendMap(MAP_NAME, MAPSET_NAME, new LinkedHashMap<>(out), sendErase);
    }

    // COBOL: RECEIVE-AUTHVIEW-SCREEN
    private void receiveAuthviewScreen() {
        cics.receiveMap(MAP_NAME, MAPSET_NAME);
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo() {
        LocalDateTime now = LocalDateTime.now();
        String year = String.format("%04d", now.getYear());
        String month = String.format("%02d", now.getMonthValue());
        String day = String.format("%02d", now.getDayOfMonth());
        String hh = String.format("%02d", now.getHour());
        String mi = String.format("%02d", now.getMinute());
        String ss = String.format("%02d", now.getSecond());

        fld("TITLE01", 40, "      AWS Mainframe Modernization");
        fld("TITLE02", 40, "              CardDemo");
        fld("TRNNAME", 4, WS_CICS_TRANID);
        fld("PGMNAME", 8, WS_PGM_AUTH_DTL);
        fld("CURDATE", 8, month + "/" + day + "/" + year.substring(2, 4));
        fld("CURTIME", 8, hh + ":" + mi + ":" + ss);
    }

    // COBOL: READ-AUTH-RECORD
    private void readAuthRecord() {
        scheduleLPsb();

        packUnsigned(summary.bytes(), 0, 6, digitsOf(wsAcctId));
        System.arraycopy(wsAuthKey, 0, details.bytes(), D_KEY, 8);

        imsReturnCode = dli("GU PAUTSUM0 WHERE ACCNTID = PA-ACCT-ID");
        if (statusOk()) {
            authsEof = false;
        } else if (imsReturnCode.equals("GE") || imsReturnCode.equals("GB")) {
            authsEof = true;
        } else {
            errFlg = true;
            strMsg(" System error while reading Auth Summary: Code:", imsReturnCode);
            sendAuthviewScreen();
        }

        if (!authsEof) {
            imsReturnCode = dli("GNP PAUTDTL1 WHERE PAUT9CTS = PA-AUTHORIZATION-KEY");
            if (statusOk()) {
                authsEof = false;
            } else if (imsReturnCode.equals("GE") || imsReturnCode.equals("GB")) {
                authsEof = true;
            } else {
                errFlg = true;
                strMsg(" System error while reading Auth Details: Code:", imsReturnCode);
                sendAuthviewScreen();
            }
        }
    }

    // COBOL: READ-NEXT-AUTH-RECORD
    private void readNextAuthRecord() {
        imsReturnCode = dli("GNP PAUTDTL1");
        if (statusOk()) {
            authsEof = false;
        } else if (imsReturnCode.equals("GE") || imsReturnCode.equals("GB")) {
            authsEof = true;
        } else {
            errFlg = true;
            strMsg(" System error while reading next Auth: Code:", imsReturnCode);
            sendAuthviewScreen();
        }
    }

    // COBOL: UPDATE-AUTH-DETAILS
    private void updateAuthDetails() {
        details.copyFrom(fraud.get(F_AUTH_REC, 200));
        Display.line("RPT DT: ", details.getAlpha(D_FRAUD_DATE, 8));

        imsReturnCode = dli("REPL PAUTDTL1");
        if (statusOk()) {
            takeSyncpoint();
            if (details.bytes()[D_FRAUD] == (byte) 'R') {
                setMessage("AUTH FRAUD REMOVED...");
            } else {
                setMessage("AUTH MARKED FRAUD...");
            }
        } else {
            rollBack();
            errFlg = true;
            strMsg(" System error while FRAUD Tagging, ROLLBACK||", imsReturnCode);
            sendAuthviewScreen();
        }
    }

    // COBOL: TAKE-SYNCPOINT
    private void takeSyncpoint() {
        cics.syncpoint(false);
    }

    // COBOL: ROLL-BACK
    private void rollBack() {
        cics.syncpoint(true);
    }

    // COBOL: SCHEDULE-PSB
    private void scheduleLPsb() {
        imsReturnCode = dli("SCHD PSB " + PSB_NAME + " NODHABEND");
        if (imsReturnCode.equals("TC")) {
            dli("TERM");
            imsReturnCode = dli("SCHD PSB " + PSB_NAME + " NODHABEND");
        }
        if (statusOk()) {
            imsPsbSchd = true;
        } else {
            errFlg = true;
            strMsg(" System error while scheduling PSB: Code:", imsReturnCode);
            sendAuthviewScreen();
        }
    }

    // ---- helpers ----

    /** IMS DL/I middleware call: not available on this platform. Returns DIBSTAT. */
    private String dli(String call) {
        throw new UnsupportedOperationException("IMS DL/I call not supported: " + call);
    }

    private boolean statusOk() {
        return imsReturnCode.equals("  ") || imsReturnCode.equals("FW");
    }

    private boolean pgmReenter() {
        return commarea.bytes()[CM_PGM_CONTEXT] == (byte) '1';
    }

    private void initializeCommarea() {
        byte[] b = commarea.bytes();
        java.util.Arrays.fill(b, (byte) ' ');
        java.util.Arrays.fill(b, CM_PGM_CONTEXT, CM_PGM_CONTEXT + 1, (byte) '0');
        java.util.Arrays.fill(b, CM_CUST_ID, CM_CUST_ID + 9, (byte) '0');
        java.util.Arrays.fill(b, CM_ACCT_ID, CM_ACCT_ID + 11, (byte) '0');
        java.util.Arrays.fill(b, 130, 146, (byte) '0');
        b[337] = 0;
        b[338] = 0;
    }

    private boolean acctIdNumeric() {
        byte[] b = commarea.bytes();
        for (int i = 0; i < 11; i++) {
            byte c = b[CM_ACCT_ID + i];
            if (c < (byte) '0' || c > (byte) '9') {
                return false;
            }
        }
        return true;
    }

    private boolean selectedNotBlank() {
        byte[] b = commarea.bytes();
        boolean allSpaces = true;
        boolean allLow = true;
        for (int i = 0; i < 8; i++) {
            byte c = b[CM_PAU_SELECTED + i];
            if (c != (byte) ' ') {
                allSpaces = false;
            }
            if (c != 0) {
                allLow = false;
            }
        }
        return !allSpaces && !allLow;
    }

    private void setMessage(String s) {
        Alpha.move(wsMessage, 0, 80, s);
    }

    private void strMsg(String a, String b) {
        Str.delimitedBySize(wsMessage, 0, 80, a, b);
    }

    private void fld(String name, int len, String v) {
        out.put(name, padTo(v, len));
    }

    private static String padTo(String v, int len) {
        if (v.length() >= len) {
            return v.substring(0, len);
        }
        return v + " ".repeat(len - v.length());
    }

    /** Edit PIC -zzzzzzz9.99 */
    private static String editAmount(BigDecimal v) {
        boolean neg = v.signum() < 0;
        BigDecimal abs = v.abs();
        BigInteger scaled = abs.movePointRight(2).toBigInteger();
        scaled = scaled.mod(BigInteger.TEN.pow(10));
        String digits = String.format("%010d", scaled);
        String ip = digits.substring(0, 8);
        String fp = digits.substring(8);
        StringBuilder sb = new StringBuilder();
        sb.append(neg ? '-' : ' ');
        boolean leading = true;
        for (int i = 0; i < 8; i++) {
            char c = ip.charAt(i);
            if (i < 7 && leading && c == '0') {
                sb.append(' ');
            } else {
                leading = false;
                sb.append(c);
            }
        }
        sb.append('.').append(fp);
        return sb.toString();
    }

    private static String digitsOf(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) {
            sb.append((char) ('0' + (x & 0x0F)));
        }
        return sb.toString();
    }

    /** Pack digits into COMP-3 with positive sign (S9(n) COMP-3, nbytes bytes). */
    private static void packUnsigned(byte[] buf, int off, int nbytes, String digits) {
        int nd = nbytes * 2 - 1;
        String d = digits.length() > nd ? digits.substring(digits.length() - nd)
                : "0".repeat(nd - digits.length()) + digits;
        for (int i = 0; i < nbytes; i++) {
            int hi = d.length() > i * 2 ? d.charAt(i * 2) - '0' : 0;
            int lo;
            if (i == nbytes - 1) {
                lo = 0x0C;
            } else {
                lo = d.charAt(i * 2 + 1) - '0';
            }
            buf[off + i] = (byte) ((hi << 4) | lo);
        }
    }

    private static BigDecimal unpack(byte[] buf, int off, int nbytes, int scale) {
        BigInteger v = BigInteger.ZERO;
        for (int i = 0; i < nbytes; i++) {
            int b = buf[off + i] & 0xFF;
            int hi = b >> 4;
            int lo = b & 0x0F;
            v = v.multiply(BigInteger.TEN).add(BigInteger.valueOf(hi));
            if (i < nbytes - 1) {
                v = v.multiply(BigInteger.TEN).add(BigInteger.valueOf(lo));
            } else if (lo == 0x0D) {
                v = v.negate();
            }
        }
        return new BigDecimal(v, scale);
    }
}
