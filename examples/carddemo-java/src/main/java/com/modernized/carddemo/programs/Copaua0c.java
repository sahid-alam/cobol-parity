package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class Copaua0c implements CobolProgram {

    // ---- constants -------------------------------------------------------
    private static final String WS_PGM_AUTH = "COPAUA0C";
    private static final String WS_CICS_TRANID = "CP00";
    private static final String WS_ACCTFILENAME = "ACCTDAT";
    private static final String WS_CUSTFILENAME = "CUSTDAT";
    private static final String WS_CCXREF_FILE = "CCXREF";
    private static final int WS_REQSTS_PROCESS_LIMIT = 500;
    private static final int MQCC_OK = 0;
    private static final int MQRC_NO_MSG_AVAILABLE = 2033;

    /** Used to unwind for EXEC CICS RETURN issued from deep inside a paragraph. */
    private static final class TaskReturn extends RuntimeException {
        private static final long serialVersionUID = 1L;
        TaskReturn() { super(null, null, false, false); }
    }

    private CicsContext cics;

    // ---- WORKING-STORAGE -------------------------------------------------
    private int wsMsgProcessed = 0;
    private byte[] wsRequestQname = spaces(48);
    private byte[] wsReplyQname = spaces(48);
    private byte[] wsSaveCorrelid = spaces(24);
    private byte[] wsTriggerData = spaces(64);
    private int wsRespLength = 1;
    private int wsRespCd = 0;
    private int wsReasCd = 0;
    private int wsWaitInterval = 0;
    private int wsCompcode = 0;
    private int wsReason = 0;
    private BigDecimal wsAvailableAmt = BigDecimal.ZERO.setScale(2);
    private byte[] wsTransactionAmtAn = spaces(13);
    private BigDecimal wsTransactionAmt = BigDecimal.ZERO.setScale(2);
    private BigDecimal wsApprovedAmt = BigDecimal.ZERO.setScale(2);
    private String wsApprovedAmtDis = "";

    // IMS
    private String imsReturnCode = "  ";
    private char wsImsPsbSchdFlg = ' ';

    // MQ buffers
    private int w01Hconn = 0;
    private int w01Hobj = 0;
    private int w01Datalen = 0;
    private final byte[] w01GetBuffer = spaces(500);
    private final byte[] w02PutBuffer = spaces(200);
    private byte[] mdCorrelId = spaces(24);
    private byte[] mdReplyToQ = spaces(48);

    // switches
    private char wsAuthRespFlg = ' ';
    private char wsMsgLoopFlg = 'N';
    private char wsMsgAvailableFlg = 'M';
    private char wsRequestMqFlg = 'C';
    private char wsXrefReadFlg = ' ';
    private char wsAcctMasterReadFlg = ' ';
    private char wsCustMasterReadFlg = ' ';
    private char wsPautSmrySegFlg = ' ';
    private char wsDeclineFlg = ' ';
    private char wsDeclineReasonFlg = ' ';

    // records
    private final CobRecord req = new CobRecord(153);   // PENDING-AUTH-REQUEST
    private final CobRecord rsp = new CobRecord(57);    // PENDING-AUTH-RESPONSE
    private final CobRecord err = new CobRecord(122);   // ERROR-LOG-RECORD
    private final CobRecord xref = new CobRecord(50);   // CARD-XREF-RECORD
    private final CobRecord acct = new CobRecord(300);  // ACCOUNT-RECORD
    private final CobRecord cust = new CobRecord(500);  // CUSTOMER-RECORD

    // request offsets
    private static final int RQ_AUTH_DATE = 0, RQ_AUTH_TIME = 6, RQ_CARD_NUM = 12, RQ_AUTH_TYPE = 28,
            RQ_EXPIRY = 32, RQ_MSG_TYPE = 36, RQ_MSG_SRC = 42, RQ_PROC_CODE = 48, RQ_AMT = 54,
            RQ_MCC = 68, RQ_COUNTRY = 72, RQ_POS = 75, RQ_MERCH_ID = 77, RQ_MERCH_NAME = 92,
            RQ_MERCH_CITY = 114, RQ_MERCH_STATE = 127, RQ_MERCH_ZIP = 129, RQ_TXN_ID = 138;
    // response offsets
    private static final int RL_CARD = 0, RL_TXN = 16, RL_AUTHID = 31, RL_CODE = 37, RL_REASON = 39, RL_AMT = 43;
    // error offsets
    private static final int E_DATE = 0, E_TIME = 6, E_APP = 12, E_PGM = 20, E_LOC = 28, E_LEVEL = 32,
            E_SUBSYS = 33, E_CODE1 = 34, E_CODE2 = 43, E_MSG = 52, E_KEY = 102;

    // IMS summary segment
    private BigDecimal paAcctId = BigDecimal.ZERO;
    private BigDecimal paCustId = BigDecimal.ZERO;
    private String paAuthStatus = " ";
    private final String[] paAccountStatus = {"  ", "  ", "  ", "  ", "  "};
    private BigDecimal paCreditLimit = bd2();
    private BigDecimal paCashLimit = bd2();
    private BigDecimal paCreditBalance = bd2();
    private BigDecimal paCashBalance = bd2();
    private int paApprovedAuthCnt = 0;
    private int paDeclinedAuthCnt = 0;
    private BigDecimal paApprovedAuthAmt = bd2();
    private BigDecimal paDeclinedAuthAmt = bd2();

    // IMS details segment
    private long paAuthDate9c = 0;
    private long paAuthTime9c = 0;
    private String paAuthOrigDate = sp(6), paAuthOrigTime = sp(6), paCardNum = sp(16), paAuthType = sp(4),
            paCardExpiryDate = sp(4), paMessageType = sp(6), paMessageSource = sp(6), paAuthIdCode = sp(6),
            paAuthRespCode = sp(2), paAuthRespReason = sp(4), paProcessingCode = "000000",
            paMerchantCatagoryCode = sp(4), paAcqrCountryCode = sp(3), paPosEntryMode = "00",
            paMerchantId = sp(15), paMerchantName = sp(22), paMerchantCity = sp(13), paMerchantState = sp(2),
            paMerchantZip = sp(9), paTransactionId = sp(15), paMatchStatus = " ", paAuthFraud = " ",
            paFraudRptDate = sp(8);
    private BigDecimal paTransactionAmt = bd2();
    private BigDecimal paApprovedAmt = bd2();

    public Copaua0c() {
        acct.fill((byte) '0');
        cust.fill((byte) '0');
        xref.fill((byte) ' ');
        req.fill((byte) ' ');
        rsp.fill((byte) ' ');
        err.fill((byte) ' ');
    }

    // ---- 88-levels -------------------------------------------------------
    private boolean statusOk() { return imsReturnCode.equals("  ") || imsReturnCode.equals("FW"); }
    private boolean segmentNotFound() { return imsReturnCode.equals("GE"); }
    private boolean psbScheduledMoreThanOnce() { return imsReturnCode.equals("TC"); }
    private boolean imsPsbSchd() { return wsImsPsbSchdFlg == 'Y'; }
    private boolean noMoreMsgAvailable() { return wsMsgAvailableFlg == 'N'; }
    private boolean wsLoopEnd() { return wsMsgLoopFlg == 'E'; }
    private boolean wsRequestMqOpen() { return wsRequestMqFlg == 'O'; }
    private boolean cardFoundXref() { return wsXrefReadFlg == 'Y'; }
    private boolean cardNfoundXref() { return wsXrefReadFlg == 'N'; }
    private boolean foundAcctInMstr() { return wsAcctMasterReadFlg == 'Y'; }
    private boolean nfoundAcctInMstr() { return wsAcctMasterReadFlg == 'N'; }
    private boolean nfoundCustInMstr() { return wsCustMasterReadFlg == 'N'; }
    private boolean foundPautSmrySeg() { return wsPautSmrySegFlg == 'Y'; }
    private boolean nfoundPautSmrySeg() { return wsPautSmrySegFlg == 'N'; }
    private boolean declineAuth() { return wsDeclineFlg == 'D'; }
    private boolean authRespApproved() { return wsAuthRespFlg == 'A'; }
    private boolean authRespDeclined() { return wsAuthRespFlg == 'D'; }
    private boolean errCritical() { return err.getAlpha(E_LEVEL, 1).equals("C"); }

    // ---- entry -----------------------------------------------------------
    // COBOL: MAIN-PARA
    @Override
    public void handle(CicsContext cics) {
        this.cics = cics;
        try {
            p1000Initialize();
            p2000MainProcess();
            p9000Terminate();
        } catch (TaskReturn r) {
            // EXEC CICS RETURN issued from 9990-END-ROUTINE
        }
    }

    // COBOL: 1000-INITIALIZE
    private void p1000Initialize() {
        // EXEC CICS RETRIEVE INTO(MQTM) NOHANDLE: no start data available on this
        // platform, so EIBRESP is not NORMAL; request queue name stays as initialised.
        wsWaitInterval = 5000;
        p1100OpenRequestQueue();
        p3100ReadRequestMq();
    }

    // COBOL: 1100-OPEN-REQUEST-QUEUE
    private void p1100OpenRequestQueue() {
        mqOpen();
        if (wsCompcode == MQCC_OK) {
            wsRequestMqFlg = 'O';
        } else {
            err("M001", 'C', 'M', codeDisplay(wsCompcode), codeDisplay(wsReason), "REQ MQ OPEN ERROR", null);
            p9500LogError();
        }
    }

    // COBOL: 1200-SCHEDULE-PSB
    private void p1200SchedulePsb() {
        imsReturnCode = dliSchd();
        if (psbScheduledMoreThanOnce()) {
            dliTerm();
            imsReturnCode = dliSchd();
        }
        if (statusOk()) {
            wsImsPsbSchdFlg = 'Y';
        } else {
            err("I001", 'C', 'I', imsReturnCode, null, "IMS SCHD FAILED", null);
            p9500LogError();
        }
    }

    // COBOL: 2000-MAIN-PROCESS
    private void p2000MainProcess() {
        while (!(noMoreMsgAvailable() || wsLoopEnd())) {
            p2100ExtractRequestMsg();
            p5000ProcessAuth();
            wsMsgProcessed = (wsMsgProcessed + 1) % 10000;
            cics.syncpoint(false);
            wsImsPsbSchdFlg = 'N';
            if (wsMsgProcessed > WS_REQSTS_PROCESS_LIMIT) {
                wsMsgLoopFlg = 'E';
            } else {
                p3100ReadRequestMq();
            }
        }
    }

    // COBOL: 2100-EXTRACT-REQUEST-MSG
    private void p2100ExtractRequestMsg() {
        int len = Math.max(0, Math.min(w01Datalen, w01GetBuffer.length));
        String data = new String(w01GetBuffer, 0, len, StandardCharsets.ISO_8859_1);
        // UNSTRING ... DELIMITED BY ',' : receiving fields filled in order
        String[] parts = data.split(",", -1);
        int[][] alpha = {
            {RQ_AUTH_DATE, 6}, {RQ_AUTH_TIME, 6}, {RQ_CARD_NUM, 16}, {RQ_AUTH_TYPE, 4}, {RQ_EXPIRY, 4},
            {RQ_MSG_TYPE, 6}, {RQ_MSG_SRC, 6}, {RQ_PROC_CODE, 6}, {-1, 13}, {RQ_MCC, 4},
            {RQ_COUNTRY, 3}, {RQ_POS, 2}, {RQ_MERCH_ID, 15}, {RQ_MERCH_NAME, 22}, {RQ_MERCH_CITY, 13},
            {RQ_MERCH_STATE, 2}, {RQ_MERCH_ZIP, 9}, {RQ_TXN_ID, 15}};
        for (int i = 0; i < alpha.length && i < parts.length; i++) {
            int off = alpha[i][0];
            int flen = alpha[i][1];
            String p = parts[i];
            if (off == -1) {
                wsTransactionAmtAn = fixed(p, 13);
            } else if (off == RQ_PROC_CODE || off == RQ_POS) {
                req.putAlpha(off, flen, numericDigits(p, flen));
            } else {
                req.putAlpha(off, flen, fixedStr(p, flen));
            }
        }
        BigDecimal amt = trunc(numval(new String(wsTransactionAmtAn, StandardCharsets.ISO_8859_1)), 10, 2);
        req.putAlpha(RQ_AMT, 14, edPlus(amt));
        wsTransactionAmt = parseEdited(req.getAlpha(RQ_AMT, 14));
    }

    // COBOL: 3100-READ-REQUEST-MQ
    private void p3100ReadRequestMq() {
        mqGet();
        if (wsCompcode == MQCC_OK) {
            wsSaveCorrelid = fixed(new String(mdCorrelId, StandardCharsets.ISO_8859_1), 24);
            wsReplyQname = fixed(new String(mdReplyToQ, StandardCharsets.ISO_8859_1), 48);
        } else {
            if (wsReason == MQRC_NO_MSG_AVAILABLE) {
                wsMsgAvailableFlg = 'N';
            } else {
                err("M003", 'C', 'C', codeDisplay(wsCompcode), codeDisplay(wsReason),
                        "FAILED TO READ REQUEST MQ", paCardNum);
                p9500LogError();
            }
        }
    }

    // COBOL: 5000-PROCESS-AUTH
    private void p5000ProcessAuth() {
        wsDeclineFlg = 'A';
        p1200SchedulePsb();
        wsXrefReadFlg = 'Y';
        wsAcctMasterReadFlg = 'Y';
        p5100ReadXrefRecord();
        if (cardFoundXref()) {
            p5200ReadAcctRecord();
            p5300ReadCustRecord();
            p5500ReadAuthSummry();
            p5600ReadProfileData();
        }
        p6000MakeDecision();
        p7100SendResponse();
        if (cardFoundXref()) {
            p8000WriteAuthToDb();
        }
    }

    // COBOL: 5100-READ-XREF-RECORD
    private void p5100ReadXrefRecord() {
        xref.putAlpha(0, 16, req.getAlpha(RQ_CARD_NUM, 16));
        byte[] key = xref.get(0, 16);
        wsRespCd = cics.read(WS_CCXREF_FILE, key, xref.bytes(), false);
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            wsXrefReadFlg = 'Y';
        } else if (wsRespCd == CicsContext.NOTFND) {
            wsXrefReadFlg = 'N';
            wsAcctMasterReadFlg = 'N';
            err("A001", 'W', 'A', null, null, "CARD NOT FOUND IN XREF", xref.getAlpha(0, 16));
            p9500LogError();
        } else {
            err("C001", 'C', 'C', codeDisplay(wsRespCd), codeDisplay(wsReasCd),
                    "FAILED TO READ XREF FILE", xref.getAlpha(0, 16));
            p9500LogError();
        }
    }

    // COBOL: 5200-READ-ACCT-RECORD
    private void p5200ReadAcctRecord() {
        byte[] key = xref.get(25, 11);
        String keyX = new String(key, StandardCharsets.ISO_8859_1);
        wsRespCd = cics.read(WS_ACCTFILENAME, key, acct.bytes(), false);
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            wsAcctMasterReadFlg = 'Y';
        } else if (wsRespCd == CicsContext.NOTFND) {
            wsAcctMasterReadFlg = 'N';
            err("A002", 'W', 'A', null, null, "ACCT NOT FOUND IN XREF", keyX);
            p9500LogError();
        } else {
            err("C002", 'C', 'C', codeDisplay(wsRespCd), codeDisplay(wsReasCd),
                    "FAILED TO READ ACCT FILE", keyX);
            p9500LogError();
        }
    }

    // COBOL: 5300-READ-CUST-RECORD
    private void p5300ReadCustRecord() {
        byte[] key = xref.get(16, 9);
        String keyX = new String(key, StandardCharsets.ISO_8859_1);
        wsRespCd = cics.read(WS_CUSTFILENAME, key, cust.bytes(), false);
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            wsCustMasterReadFlg = 'Y';
        } else if (wsRespCd == CicsContext.NOTFND) {
            wsCustMasterReadFlg = 'N';
            err("A003", 'W', 'A', null, null, "CUST NOT FOUND IN XREF", keyX);
            p9500LogError();
        } else {
            err("C003", 'C', 'C', codeDisplay(wsRespCd), codeDisplay(wsReasCd),
                    "FAILED TO READ CUST FILE", keyX);
            p9500LogError();
        }
    }

    // COBOL: 5500-READ-AUTH-SUMMRY
    private void p5500ReadAuthSummry() {
        paAcctId = new BigDecimal(new BigInteger(digitsOr0(xref.getAlpha(25, 11))));
        imsReturnCode = dliGuSummary();
        if (statusOk()) {
            wsPautSmrySegFlg = 'Y';
        } else if (segmentNotFound()) {
            wsPautSmrySegFlg = 'N';
        } else {
            err("I002", 'C', 'I', imsReturnCode, null, "IMS GET SUMMARY FAILED", paCardNum);
            p9500LogError();
        }
    }

    // COBOL: 5600-READ-PROFILE-DATA
    private void p5600ReadProfileData() {
        // CONTINUE
    }

    // COBOL: 6000-MAKE-DECISION
    private void p6000MakeDecision() {
        rsp.putAlpha(RL_CARD, 16, req.getAlpha(RQ_CARD_NUM, 16));
        rsp.putAlpha(RL_TXN, 15, req.getAlpha(RQ_TXN_ID, 15));
        rsp.putAlpha(RL_AUTHID, 6, req.getAlpha(RQ_AUTH_TIME, 6));

        if (foundPautSmrySeg()) {
            wsAvailableAmt = trunc(paCreditLimit.subtract(paCreditBalance), 9, 2);
            if (wsTransactionAmt.compareTo(wsAvailableAmt) > 0) {
                wsDeclineFlg = 'D';
                wsDeclineReasonFlg = 'I';
            }
        } else {
            if (foundAcctInMstr()) {
                BigDecimal limit = acct.getZoned(24, 12, 2, true);
                BigDecimal bal = acct.getZoned(12, 12, 2, true);
                wsAvailableAmt = trunc(limit.subtract(bal), 9, 2);
                if (wsTransactionAmt.compareTo(wsAvailableAmt) > 0) {
                    wsDeclineFlg = 'D';
                    wsDeclineReasonFlg = 'I';
                }
            } else {
                wsDeclineFlg = 'D';
            }
        }

        if (declineAuth()) {
            wsAuthRespFlg = 'D';
            rsp.putAlpha(RL_CODE, 2, "05");
            rsp.putAlpha(RL_AMT, 14, edPlus(BigDecimal.ZERO));
            wsApprovedAmt = bd2();
        } else {
            wsAuthRespFlg = 'A';
            rsp.putAlpha(RL_CODE, 2, "00");
            BigDecimal a = parseEdited(req.getAlpha(RQ_AMT, 14));
            rsp.putAlpha(RL_AMT, 14, edPlus(a));
            wsApprovedAmt = a;
        }

        rsp.putAlpha(RL_REASON, 4, "0000");
        if (authRespDeclined()) {
            String reason;
            if (cardNfoundXref() || nfoundAcctInMstr() || nfoundCustInMstr()) {
                reason = "3100";
            } else if (wsDeclineReasonFlg == 'I') {
                reason = "4100";
            } else if (wsDeclineReasonFlg == 'A') {
                reason = "4200";
            } else if (wsDeclineReasonFlg == 'C') {
                reason = "4300";
            } else if (wsDeclineReasonFlg == 'F') {
                reason = "5100";
            } else if (wsDeclineReasonFlg == 'M') {
                reason = "5200";
            } else {
                reason = "9000";
            }
            rsp.putAlpha(RL_REASON, 4, reason);
        }

        wsApprovedAmtDis = edFloatMinus(wsApprovedAmt);

        // STRING ... DELIMITED BY SIZE INTO W02-PUT-BUFFER WITH POINTER WS-RESP-LENGTH
        String[] parts = {
            rsp.getAlpha(RL_CARD, 16), ",",
            rsp.getAlpha(RL_TXN, 15), ",",
            rsp.getAlpha(RL_AUTHID, 6), ",",
            rsp.getAlpha(RL_CODE, 2), ",",
            rsp.getAlpha(RL_REASON, 4), ",",
            wsApprovedAmtDis, ","};
        int ptr = wsRespLength;
        boolean overflow = ptr < 1 || ptr > w02PutBuffer.length;
        for (String part : parts) {
            if (overflow) break;
            byte[] b = part.getBytes(StandardCharsets.ISO_8859_1);
            for (byte x : b) {
                if (ptr > w02PutBuffer.length) { overflow = true; break; }
                w02PutBuffer[ptr - 1] = x;
                ptr++;
            }
        }
        if (!(wsRespLength < 1 || wsRespLength > w02PutBuffer.length)) {
            wsRespLength = ptr;
        }
    }

    // COBOL: 7100-SEND-RESPONSE
    private void p7100SendResponse() {
        int w02Bufflen = wsRespLength;
        mqPut1(w02Bufflen);
        if (wsCompcode != MQCC_OK) {
            err("M004", 'C', 'M', codeDisplay(wsCompcode), codeDisplay(wsReason),
                    "FAILED TO PUT ON REPLY MQ", paCardNum);
            p9500LogError();
        }
    }

    // COBOL: 8000-WRITE-AUTH-TO-DB
    private void p8000WriteAuthToDb() {
        p8400UpdateSummary();
        p8500InsertAuth();
    }

    // COBOL: 8400-UPDATE-SUMMARY
    private void p8400UpdateSummary() {
        if (nfoundPautSmrySeg()) {
            // INITIALIZE PENDING-AUTH-SUMMARY REPLACING NUMERIC DATA BY ZERO
            paAcctId = BigDecimal.ZERO;
            paCustId = BigDecimal.ZERO;
            paAuthStatus = " ";
            for (int i = 0; i < 5; i++) paAccountStatus[i] = "  ";
            paCreditLimit = bd2();
            paCashLimit = bd2();
            paCreditBalance = bd2();
            paCashBalance = bd2();
            paApprovedAuthCnt = 0;
            paDeclinedAuthCnt = 0;
            paApprovedAuthAmt = bd2();
            paDeclinedAuthAmt = bd2();

            paAcctId = new BigDecimal(new BigInteger(digitsOr0(xref.getAlpha(25, 11))));
            paCustId = new BigDecimal(new BigInteger(digitsOr0(xref.getAlpha(16, 9))));
        }

        paCreditLimit = trunc(acct.getZoned(24, 12, 2, true), 9, 2);
        paCashLimit = trunc(acct.getZoned(36, 12, 2, true), 9, 2);

        if (authRespApproved()) {
            paApprovedAuthCnt = (paApprovedAuthCnt + 1) % 10000;
            paApprovedAuthAmt = trunc(paApprovedAuthAmt.add(wsApprovedAmt), 9, 2);
            paCreditBalance = trunc(paCreditBalance.add(wsApprovedAmt), 9, 2);
            paCashBalance = bd2();
        } else {
            paDeclinedAuthCnt = (paDeclinedAuthCnt + 1) % 10000;
            paDeclinedAuthAmt = trunc(paDeclinedAuthAmt.add(paTransactionAmt), 9, 2);
        }

        if (foundPautSmrySeg()) {
            imsReturnCode = dliReplSummary();
        } else {
            imsReturnCode = dliIsrtSummary();
        }

        if (statusOk()) {
            // CONTINUE
        } else {
            err("I003", 'C', 'I', imsReturnCode, null, "IMS UPDATE SUMRY FAILED", paCardNum);
            p9500LogError();
        }
    }

    // COBOL: 8500-INSERT-AUTH
    private void p8500InsertAuth() {
        String stamp = stamp();   // yyyyMMddHHmmssSSS
        LocalDate d = LocalDate.of(Integer.parseInt(stamp.substring(0, 4)),
                Integer.parseInt(stamp.substring(4, 6)), Integer.parseInt(stamp.substring(6, 8)));
        String wsCurDateX6 = String.format("%02d%03d", d.getYear() % 100, d.getDayOfYear()) + " ";
        String wsCurTimeX6 = stamp.substring(8, 14);
        int wsCurTimeMs = Integer.parseInt(stamp.substring(14, 17));

        long wsYyddd = Long.parseLong(wsCurDateX6.substring(0, 5));
        long wsCurTimeN6 = Long.parseLong(wsCurTimeX6);
        long wsTimeWithMs = (wsCurTimeN6 * 1000L + wsCurTimeMs) % 1_000_000_000L;

        paAuthDate9c = (99999L - wsYyddd) % 100000L;
        paAuthTime9c = (999999999L - wsTimeWithMs) % 1_000_000_000L;

        paAuthOrigDate = req.getAlpha(RQ_AUTH_DATE, 6);
        paAuthOrigTime = req.getAlpha(RQ_AUTH_TIME, 6);
        paCardNum = req.getAlpha(RQ_CARD_NUM, 16);
        paAuthType = req.getAlpha(RQ_AUTH_TYPE, 4);
        paCardExpiryDate = req.getAlpha(RQ_EXPIRY, 4);
        paMessageType = req.getAlpha(RQ_MSG_TYPE, 6);
        paMessageSource = req.getAlpha(RQ_MSG_SRC, 6);
        paProcessingCode = req.getAlpha(RQ_PROC_CODE, 6);
        paTransactionAmt = parseEdited(req.getAlpha(RQ_AMT, 14));
        paMerchantCatagoryCode = req.getAlpha(RQ_MCC, 4);
        paAcqrCountryCode = req.getAlpha(RQ_COUNTRY, 3);
        paPosEntryMode = req.getAlpha(RQ_POS, 2);
        paMerchantId = req.getAlpha(RQ_MERCH_ID, 15);
        paMerchantName = req.getAlpha(RQ_MERCH_NAME, 22);
        paMerchantCity = req.getAlpha(RQ_MERCH_CITY, 13);
        paMerchantState = req.getAlpha(RQ_MERCH_STATE, 2);
        paMerchantZip = req.getAlpha(RQ_MERCH_ZIP, 9);
        paTransactionId = req.getAlpha(RQ_TXN_ID, 15);

        paAuthIdCode = rsp.getAlpha(RL_AUTHID, 6);
        paAuthRespCode = rsp.getAlpha(RL_CODE, 2);
        paAuthRespReason = rsp.getAlpha(RL_REASON, 4);
        paApprovedAmt = trunc(parseEdited(rsp.getAlpha(RL_AMT, 14)), 10, 2);

        if (authRespApproved()) {
            paMatchStatus = "P";
        } else {
            paMatchStatus = "D";
        }

        paAuthFraud = " ";
        paFraudRptDate = sp(8);

        paAcctId = new BigDecimal(new BigInteger(digitsOr0(xref.getAlpha(25, 11))));

        imsReturnCode = dliIsrtDetail();

        if (statusOk()) {
            // CONTINUE
        } else {
            err("I004", 'C', 'I', imsReturnCode, null, "IMS INSERT DETL FAILED", paCardNum);
            p9500LogError();
        }
    }

    // COBOL: 9000-TERMINATE
    private void p9000Terminate() {
        if (imsPsbSchd()) {
            dliTerm();
        }
        p9100CloseRequestQueue();
    }

    // COBOL: 9100-CLOSE-REQUEST-QUEUE
    private void p9100CloseRequestQueue() {
        if (wsRequestMqOpen()) {
            mqClose();
            if (wsCompcode == MQCC_OK) {
                wsRequestMqFlg = 'C';
            } else {
                err("M005", 'W', 'M', codeDisplay(wsCompcode), codeDisplay(wsReason),
                        "FAILED TO CLOSE REQUEST MQ", null);
                p9500LogError();
            }
        }
    }

    // COBOL: 9500-LOG-ERROR
    private void p9500LogError() {
        String stamp = stamp();
        String dateX6 = stamp.substring(2, 8);
        String timeX6 = stamp.substring(8, 14);
        err.putAlpha(E_APP, 8, WS_CICS_TRANID);
        err.putAlpha(E_PGM, 8, WS_PGM_AUTH);
        err.putAlpha(E_DATE, 6, dateX6);
        err.putAlpha(E_TIME, 6, timeX6);
        // EXEC CICS WRITEQ TD QUEUE('CSSL') FROM(ERROR-LOG-RECORD) NOHANDLE
        Display.line("CSSL ", err.getAlpha(0, 122));
        if (errCritical()) {
            p9990EndRoutine();
        }
    }

    // COBOL: 9990-END-ROUTINE
    private void p9990EndRoutine() {
        p9000Terminate();
        throw new TaskReturn(); // EXEC CICS RETURN
    }

    // ---- MQ / IMS middleware (not available) -----------------------------
    private void mqOpen() {
        throw new UnsupportedOperationException("MQOPEN is not supported");
    }

    private void mqGet() {
        throw new UnsupportedOperationException("MQGET is not supported");
    }

    private void mqPut1(int bufLen) {
        throw new UnsupportedOperationException("MQPUT1 is not supported");
    }

    private void mqClose() {
        throw new UnsupportedOperationException("MQCLOSE is not supported");
    }

    private String dliSchd() {
        throw new UnsupportedOperationException("EXEC DLI SCHD is not supported");
    }

    private void dliTerm() {
        throw new UnsupportedOperationException("EXEC DLI TERM is not supported");
    }

    private String dliGuSummary() {
        throw new UnsupportedOperationException("EXEC DLI GU PAUTSUM0 is not supported");
    }

    private String dliReplSummary() {
        throw new UnsupportedOperationException("EXEC DLI REPL PAUTSUM0 is not supported");
    }

    private String dliIsrtSummary() {
        throw new UnsupportedOperationException("EXEC DLI ISRT PAUTSUM0 is not supported");
    }

    private String dliIsrtDetail() {
        throw new UnsupportedOperationException("EXEC DLI ISRT PAUTDTL1 is not supported");
    }

    // ---- helpers ---------------------------------------------------------
    /** Populate fields of ERROR-LOG-RECORD; null leaves the field unchanged. */
    private void err(String loc, char level, char subsystem, String code1, String code2, String msg, String key) {
        err.putAlpha(E_LOC, 4, loc);
        err.putAlpha(E_LEVEL, 1, String.valueOf(level));
        err.putAlpha(E_SUBSYS, 1, String.valueOf(subsystem));
        if (code1 != null) err.putAlpha(E_CODE1, 9, code1);
        if (code2 != null) err.putAlpha(E_CODE2, 9, code2);
        if (msg != null) err.putAlpha(E_MSG, 50, msg);
        if (key != null) err.putAlpha(E_KEY, 20, key);
    }

    private static String codeDisplay(int v) {
        return String.format("%09d", Math.abs((long) v) % 1_000_000_000L);
    }

    private String stamp() {
        String digits = cics.now() == null ? "" : cics.now().replaceAll("\\D", "");
        if (digits.length() >= 17) return digits.substring(0, 17);
        if (digits.length() >= 14) return digits.substring(0, 14) + "000";
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS"));
    }

    private static byte[] spaces(int n) {
        byte[] b = new byte[n];
        java.util.Arrays.fill(b, (byte) ' ');
        return b;
    }

    private static String sp(int n) {
        return " ".repeat(n);
    }

    private static BigDecimal bd2() {
        return BigDecimal.ZERO.setScale(2);
    }

    private static byte[] fixed(String s, int n) {
        return fixedStr(s, n).getBytes(StandardCharsets.ISO_8859_1);
    }

    private static String fixedStr(String s, int n) {
        if (s.length() >= n) return s.substring(0, n);
        return s + " ".repeat(n - s.length());
    }

    /** Alphanumeric UNSTRING into an unsigned integer field of len digits. */
    private static String numericDigits(String s, int len) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (c >= '0' && c <= '9') sb.append(c);
        }
        String d = sb.toString();
        if (d.length() > len) d = d.substring(d.length() - len);
        return "0".repeat(len - d.length()) + d;
    }

    private static String digitsOr0(String s) {
        String d = s.trim();
        if (d.isEmpty()) return "0";
        for (int i = 0; i < d.length(); i++) {
            if (d.charAt(i) < '0' || d.charAt(i) > '9') return "0";
        }
        return d;
    }

    /** Truncating fit of v into S9(intDigits)V9(scale). */
    private static BigDecimal trunc(BigDecimal v, int intDigits, int scale) {
        BigDecimal s = v.setScale(scale, RoundingMode.DOWN);
        BigInteger mag = s.unscaledValue().abs().mod(BigInteger.TEN.pow(intDigits + scale));
        if (s.signum() < 0) mag = mag.negate();
        return new BigDecimal(mag, scale);
    }

    /** FUNCTION NUMVAL. */
    private static BigDecimal numval(String in) {
        String s = in.trim().toUpperCase();
        boolean neg = false;
        if (s.endsWith("CR") || s.endsWith("DB")) {
            neg = true;
            s = s.substring(0, s.length() - 2).trim();
        }
        if (s.endsWith("-")) {
            neg = true;
            s = s.substring(0, s.length() - 1).trim();
        } else if (s.endsWith("+")) {
            s = s.substring(0, s.length() - 1).trim();
        }
        if (s.startsWith("-")) {
            neg = true;
            s = s.substring(1).trim();
        } else if (s.startsWith("+")) {
            s = s.substring(1).trim();
        }
        s = s.replace(" ", "");
        try {
            BigDecimal v = s.isEmpty() ? BigDecimal.ZERO : new BigDecimal(s);
            return neg ? v.negate() : v;
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    /** PIC +9(10).99 edit (14 characters). */
    private static String edPlus(BigDecimal v) {
        BigDecimal t = trunc(v, 10, 2);
        String digits = t.unscaledValue().abs().toString();
        digits = "0".repeat(Math.max(0, 12 - digits.length())) + digits;
        return (t.signum() < 0 ? "-" : "+") + digits.substring(0, 10) + "." + digits.substring(10);
    }

    /** MOVE of a +9(10).99 edited item to a numeric item. */
    private static BigDecimal parseEdited(String s) {
        String t = s.trim();
        boolean neg = t.startsWith("-");
        if (t.startsWith("+") || t.startsWith("-")) t = t.substring(1);
        try {
            BigDecimal v = new BigDecimal(t).setScale(2, RoundingMode.DOWN);
            return neg ? v.negate() : v;
        } catch (NumberFormatException e) {
            return bd2();
        }
    }

    /** PIC -zzzzzzzzz9.99 edit (14 characters). */
    private static String edFloatMinus(BigDecimal v) {
        BigDecimal t = trunc(v, 10, 2);
        String digits = t.unscaledValue().abs().toString();
        digits = "0".repeat(Math.max(0, 12 - digits.length())) + digits;
        String ip = digits.substring(0, 10);
        int i = 0;
        while (i < 9 && ip.charAt(i) == '0') i++;
        String intPart = " ".repeat(i) + ip.substring(i);
        return (t.signum() < 0 ? "-" : " ") + intPart + "." + digits.substring(10);
    }
}
