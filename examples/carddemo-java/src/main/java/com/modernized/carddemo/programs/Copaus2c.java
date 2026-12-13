package com.modernized.carddemo.programs;

import com.cobolparity.platform.CicsContext;
import com.cobolparity.platform.CobolProgram;
import com.cobolparity.platform.Db;
import com.cobolparity.runtime.Alpha;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

public final class Copaus2c implements CobolProgram {

    // DFHCOMMAREA layout
    private static final int COMM_LEN = 272;
    private static final int O_ACCT_ID = 0;      // 9(11)
    private static final int O_CUST_ID = 11;     // 9(9)
    private static final int O_PA = 20;          // CIPAUDTY, 200 bytes

    // offsets inside CIPAUDTY (relative to O_PA)
    private static final int P_TIME_9C = 3;      // S9(9) COMP-3, 5 bytes
    private static final int P_ORIG_DATE = 8;    // X(6)
    private static final int P_CARD_NUM = 20;    // X(16)
    private static final int P_AUTH_TYPE = 36;   // X(4)
    private static final int P_EXPIRY = 40;      // X(4)
    private static final int P_MSG_TYPE = 44;    // X(6)
    private static final int P_MSG_SOURCE = 50;  // X(6)
    private static final int P_AUTH_ID = 56;     // X(6)
    private static final int P_RESP_CODE = 62;   // X(2)
    private static final int P_RESP_REASON = 64; // X(4)
    private static final int P_PROC_CODE = 68;   // 9(6)
    private static final int P_TRAN_AMT = 74;    // S9(10)V99 COMP-3, 7 bytes
    private static final int P_APPR_AMT = 81;    // S9(10)V99 COMP-3, 7 bytes
    private static final int P_MCC = 88;         // X(4)
    private static final int P_ACQR = 92;        // X(3)
    private static final int P_POS = 95;         // 9(2)
    private static final int P_MERCH_ID = 97;    // X(15)
    private static final int P_MERCH_NAME = 112; // X(22)
    private static final int P_MERCH_CITY = 134; // X(13)
    private static final int P_MERCH_STATE = 147;// X(2)
    private static final int P_MERCH_ZIP = 149;  // X(9)
    private static final int P_TRAN_ID = 158;    // X(15)
    private static final int P_MATCH = 173;      // X(1)
    private static final int P_FRAUD_RPT_DATE = 175; // X(8)

    private static final int O_FRD_ACTION = 220;
    private static final int O_FRD_STATUS = 221;
    private static final int O_FRD_MSG = 222;    // X(50)
    private static final int L_FRD_MSG = 50;

    // working storage / host variables
    private byte[] comm;
    private String wsCurDate = "        ";
    private String wsAuthTs = "";
    private int sqlcode;
    private String sqlstate = "00000";

    private String cardNum, authType, cardExpiry, messageType, messageSource, authIdCode,
            authRespCode, authRespReason, merchantCatCode, acqrCountry, merchantId,
            merchantName, merchantCity, merchantState, merchantZip, transactionId,
            matchStatus, authFraud;
    private int processingCode, posEntryMode;
    private BigDecimal transactionAmt, approvedAmt;
    private long acctId, custId;

    public Copaus2c() {
    }

    @Override
    public void handle(CicsContext cics) {
        byte[] orig = cics.commarea();
        boolean copied = false;
        if (orig == null || orig.length < COMM_LEN) {
            comm = new byte[COMM_LEN];
            java.util.Arrays.fill(comm, (byte) ' ');
            if (orig != null) {
                System.arraycopy(orig, 0, comm, 0, orig.length);
            }
            copied = true;
        } else {
            comm = orig;
        }

        mainPara();

        if (copied && orig != null) {
            System.arraycopy(comm, 0, orig, 0, orig.length);
        }
        // EXEC CICS RETURN (no transid): just end the task
    }

    // COBOL: MAIN-PARA
    private void mainPara() {
        // ASKTIME / FORMATTIME MMDDYY DATESEP -> MM/DD/YY
        wsCurDate = LocalDate.now().format(DateTimeFormatter.ofPattern("MM/dd/yy"));
        Alpha.move(comm, O_PA + P_FRAUD_RPT_DATE, 8, wsCurDate);

        String origDate = Alpha.get(comm, O_PA + P_ORIG_DATE, 6);
        String yy = origDate.substring(0, 2);
        String mm = origDate.substring(2, 4);
        String dd = origDate.substring(4, 6);

        long time9c = unpack(comm, O_PA + P_TIME_9C, 5);
        long diff = Math.abs(999999999L - time9c) % 1000000000L;
        String authTimeAn = String.format("%09d", diff);
        String hh = authTimeAn.substring(0, 2);
        String mi = authTimeAn.substring(2, 4);
        String ss = authTimeAn.substring(4, 6);
        String sss = authTimeAn.substring(6, 9);

        wsAuthTs = yy + "-" + mm + "-" + dd + " " + hh + "." + mi + "." + ss + sss + "000";

        cardNum = Alpha.get(comm, O_PA + P_CARD_NUM, 16);
        authType = Alpha.get(comm, O_PA + P_AUTH_TYPE, 4);
        cardExpiry = Alpha.get(comm, O_PA + P_EXPIRY, 4);
        messageType = Alpha.get(comm, O_PA + P_MSG_TYPE, 6);
        messageSource = Alpha.get(comm, O_PA + P_MSG_SOURCE, 6);
        authIdCode = Alpha.get(comm, O_PA + P_AUTH_ID, 6);
        authRespCode = Alpha.get(comm, O_PA + P_RESP_CODE, 2);
        authRespReason = Alpha.get(comm, O_PA + P_RESP_REASON, 4);
        processingCode = (int) digitsToLong(comm, O_PA + P_PROC_CODE, 6);
        transactionAmt = BigDecimal.valueOf(unpack(comm, O_PA + P_TRAN_AMT, 7), 2);
        approvedAmt = BigDecimal.valueOf(unpack(comm, O_PA + P_APPR_AMT, 7), 2);
        merchantCatCode = Alpha.get(comm, O_PA + P_MCC, 4);
        acqrCountry = Alpha.get(comm, O_PA + P_ACQR, 3);
        posEntryMode = (int) digitsToLong(comm, O_PA + P_POS, 2);
        merchantId = Alpha.get(comm, O_PA + P_MERCH_ID, 15);
        merchantName = Alpha.get(comm, O_PA + P_MERCH_NAME, 22); // length 22
        merchantCity = Alpha.get(comm, O_PA + P_MERCH_CITY, 13);
        merchantState = Alpha.get(comm, O_PA + P_MERCH_STATE, 2);
        merchantZip = Alpha.get(comm, O_PA + P_MERCH_ZIP, 9);
        transactionId = Alpha.get(comm, O_PA + P_TRAN_ID, 15);
        matchStatus = Alpha.get(comm, O_PA + P_MATCH, 1);
        authFraud = Alpha.get(comm, O_FRD_ACTION, 1);
        acctId = digitsToLong(comm, O_ACCT_ID, 11);
        custId = digitsToLong(comm, O_CUST_ID, 9);

        doInsert();

        if (sqlcode == 0) {
            setStatus('S');
            Alpha.move(comm, O_FRD_MSG, L_FRD_MSG, "ADD SUCCESS");
        } else {
            if (sqlcode == -803) {
                fraudUpdate();
            } else {
                setStatus('F');
                stringMsg(" SYSTEM ERROR DB2: CODE:" + fmtSqlcode(sqlcode)
                        + ", STATE: " + fmtSqlstate(sqlstate));
            }
        }
    }

    // COBOL: FRAUD-UPDATE
    private void fraudUpdate() {
        doUpdate();
        if (sqlcode == 0) {
            setStatus('S');
            Alpha.move(comm, O_FRD_MSG, L_FRD_MSG, "UPDT SUCCESS");
        } else {
            setStatus('F');
            stringMsg(" UPDT ERROR DB2: CODE:" + fmtSqlcode(sqlcode)
                    + ", STATE: " + fmtSqlstate(sqlstate));
        }
    }

    // COBOL: EXEC SQL INSERT INTO CARDDEMO.AUTHFRDS
    private void doInsert() {
        String sql = "INSERT INTO CARDDEMO.AUTHFRDS "
                + "(CARD_NUM,AUTH_TS,AUTH_TYPE,CARD_EXPIRY_DATE,MESSAGE_TYPE,MESSAGE_SOURCE,"
                + "AUTH_ID_CODE,AUTH_RESP_CODE,AUTH_RESP_REASON,PROCESSING_CODE,TRANSACTION_AMT,"
                + "APPROVED_AMT,MERCHANT_CATAGORY_CODE,ACQR_COUNTRY_CODE,POS_ENTRY_MODE,MERCHANT_ID,"
                + "MERCHANT_NAME,MERCHANT_CITY,MERCHANT_STATE,MERCHANT_ZIP,TRANSACTION_ID,"
                + "MATCH_STATUS,AUTH_FRAUD,FRAUD_RPT_DATE,ACCT_ID,CUST_ID) VALUES "
                + "(?,TIMESTAMP_FORMAT(?,'YY-MM-DD HH24.MI.SSNNNNNN'),?,?,?,?,?,?,?,?,?,?,?,?,?,?,"
                + "?,?,?,?,?,?,?,CURRENT DATE,?,?)";
        try {
            Connection c = Db.connection();
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                int i = 1;
                ps.setString(i++, cardNum);
                ps.setString(i++, wsAuthTs);
                ps.setString(i++, authType);
                ps.setString(i++, cardExpiry);
                ps.setString(i++, messageType);
                ps.setString(i++, messageSource);
                ps.setString(i++, authIdCode);
                ps.setString(i++, authRespCode);
                ps.setString(i++, authRespReason);
                ps.setInt(i++, processingCode);
                ps.setBigDecimal(i++, transactionAmt);
                ps.setBigDecimal(i++, approvedAmt);
                ps.setString(i++, merchantCatCode);
                ps.setString(i++, acqrCountry);
                ps.setInt(i++, posEntryMode);
                ps.setString(i++, merchantId);
                ps.setString(i++, merchantName);
                ps.setString(i++, merchantCity);
                ps.setString(i++, merchantState);
                ps.setString(i++, merchantZip);
                ps.setString(i++, transactionId);
                ps.setString(i++, matchStatus);
                ps.setString(i++, authFraud);
                ps.setLong(i++, acctId);
                ps.setLong(i++, custId);
                ps.executeUpdate();
            }
            sqlcode = 0;
            sqlstate = "00000";
        } catch (SQLException e) {
            captureError(e);
        }
    }

    // COBOL: EXEC SQL UPDATE CARDDEMO.AUTHFRDS
    private void doUpdate() {
        String sql = "UPDATE CARDDEMO.AUTHFRDS SET AUTH_FRAUD = ?, FRAUD_RPT_DATE = CURRENT DATE "
                + "WHERE CARD_NUM = ? AND AUTH_TS = TIMESTAMP_FORMAT(?,'YY-MM-DD HH24.MI.SSNNNNNN')";
        try {
            Connection c = Db.connection();
            int n;
            try (PreparedStatement ps = c.prepareStatement(sql)) {
                ps.setString(1, authFraud);
                ps.setString(2, cardNum);
                ps.setString(3, wsAuthTs);
                n = ps.executeUpdate();
            }
            if (n == 0) {
                sqlcode = 100;
                sqlstate = "02000";
            } else {
                sqlcode = 0;
                sqlstate = "00000";
            }
        } catch (SQLException e) {
            captureError(e);
        }
    }

    private void captureError(SQLException e) {
        int code = e.getErrorCode();
        String st = e.getSQLState() == null ? "00000" : e.getSQLState();
        // normalize duplicate-key errors from various engines to DB2 -803
        if (code == -803 || code == 23505 || code == 1062 || code == 1
                || "23505".equals(st)) {
            code = -803;
        } else if (code == 0) {
            code = -1;
        } else if (code > 0) {
            code = -code;
        }
        sqlcode = code;
        sqlstate = st;
    }

    private void setStatus(char c) {
        comm[O_FRD_STATUS] = (byte) c;
    }

    // STRING ... DELIMITED BY SIZE INTO WS-FRD-ACT-MSG (no padding of remainder)
    private void stringMsg(String s) {
        byte[] b = s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        int n = Math.min(b.length, L_FRD_MSG);
        System.arraycopy(b, 0, comm, O_FRD_MSG, n);
    }

    // WS-SQLCODE PIC +9(06)
    private static String fmtSqlcode(int code) {
        long mag = Math.abs((long) code) % 1000000L;
        return (code < 0 ? "-" : "+") + String.format("%06d", mag);
    }

    // WS-SQLSTATE PIC +9(09): alphanumeric source moved as numeric digits
    private static String fmtSqlstate(String st) {
        BigInteger v = BigInteger.ZERO;
        StringBuilder digits = new StringBuilder();
        for (char ch : st.toCharArray()) {
            if (ch >= '0' && ch <= '9') {
                digits.append(ch);
            }
        }
        if (digits.length() > 0) {
            v = new BigInteger(digits.toString());
        }
        long mag = v.mod(BigInteger.TEN.pow(9)).longValue();
        return "+" + String.format("%09d", mag);
    }

    // unsigned zoned display digits
    private static long digitsToLong(byte[] buf, int off, int len) {
        long v = 0;
        for (int i = 0; i < len; i++) {
            int d = buf[off + i] & 0x0F;
            if (d > 9) {
                d = 0;
            }
            v = v * 10 + d;
        }
        return v;
    }

    // COMP-3 decode (signed), returns integer value of digits with sign
    private static long unpack(byte[] buf, int off, int len) {
        long v = 0;
        for (int i = 0; i < len; i++) {
            int b = buf[off + i] & 0xFF;
            int hi = b >> 4;
            int lo = b & 0x0F;
            if (hi > 9) {
                hi = 0;
            }
            v = v * 10 + hi;
            if (i < len - 1) {
                if (lo > 9) {
                    lo = 0;
                }
                v = v * 10 + lo;
            } else {
                if (lo == 0x0D || lo == 0x0B) {
                    v = -v;
                }
            }
        }
        return v;
    }
}
