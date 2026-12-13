package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;

/**
 * COACCT01 - CICS/MQ account inquiry listener.
 *
 * CICS RETRIEVE and all MQ API calls (MQOPEN, MQGET, MQPUT, MQCLOSE) have no counterpart in the
 * platform API; each one is isolated in a small helper that throws UnsupportedOperationException.
 * The surrounding control flow, record layouts and the CICS READ of the account file are translated in full.
 */
public final class Coacct01 implements CobolProgram {

    // ---- MQ constants (CMQV) ----
    private static final int MQCC_OK = 0;
    private static final int MQRC_NO_MSG_AVAILABLE = 2033;

    // ---- WS-ACCT-RESPONSE layout offsets ----
    private static final int R_ACCT_LBL = 0;            // X(13)
    private static final int R_ACCT_ID = 13;            // 9(11)
    private static final int R_STATUS_LBL = 24;         // X(17)
    private static final int R_STATUS = 41;             // X(1)
    private static final int R_BAL_LBL = 42;            // X(10)
    private static final int R_BAL = 52;                // S9(10)V99
    private static final int R_CRLMT_LBL = 64;          // X(15)
    private static final int R_CRLMT = 79;              // S9(10)V99
    private static final int R_CASH_LBL = 91;           // X(13)
    private static final int R_CASH = 104;              // S9(10)V99
    private static final int R_OPEN_LBL = 116;          // X(12)
    private static final int R_OPEN = 128;              // X(10)
    private static final int R_EXPR_LBL = 138;          // X(12)
    private static final int R_EXPR = 150;              // X(10)
    private static final int R_REIS_LBL = 160;          // X(12)
    private static final int R_REIS = 172;              // X(10)
    private static final int R_CYCCR_LBL = 182;         // X(13)
    private static final int R_CYCCR = 195;             // S9(10)V99
    private static final int R_CYCDB_LBL = 207;         // X(12)
    private static final int R_CYCDB = 219;             // S9(10)V99
    private static final int R_GRP_LBL = 231;           // X(11)
    private static final int R_GRP = 242;               // X(10)
    private static final int R_LEN = 252;

    // ---- MQ-ERR-DISPLAY layout offsets ----
    private static final int E_PARA = 0;                // X(25)
    private static final int E_MSG = 27;                // X(25)
    private static final int E_COND = 54;               // 9(02)
    private static final int E_REASON = 58;             // 9(05)
    private static final int E_QUEUE = 65;              // X(48)
    private static final int E_LEN = 113;

    private static final String LIT_ACCTFILENAME = "ACCTDAT ";

    /** Ends the task (EXEC CICS RETURN / GOBACK). */
    private static final class TaskEnd extends RuntimeException {
        private static final long serialVersionUID = 1L;
        TaskEnd() { super(null, null, false, false); }
    }

    // ---- working storage ----
    private CicsContext cics;

    private boolean noMoreMsgs;
    private boolean respQueueOpen;
    private boolean errQueueOpen;
    private boolean replyQueueOpen;

    private int cicsResp1Cd;
    private int cicsResp2Cd;

    private int mqConditionCode;
    private int mqReasonCode;
    private int mqHobj;
    private int mqOptions;
    private int mqBufferLength;
    private long mqMsgCount;

    private CobRecord mqBuffer;
    private String mqCorrelId;
    private String mqMsgId;
    private String mqQueueReply;
    private String mqQueue;
    private String saveCorelid;
    private String saveMsgid;
    private String saveReply2q;

    private String mqodObjectQmgrName;
    private String mqodObjectName;
    private String mqmdMsgId;
    private String mqmdCorrelId;
    private String mqmdReplyToQ;

    private CobRecord errDisplay;

    private String qmgrName;
    private String inputQueueName;
    private String replyQueueName;
    private String errorQueueName;
    private int inputQueueHandle;
    private int outputQueueHandle;
    private int errorQueueHandle;
    private int qmgrHandleConn;

    private CobRecord queueMessage;
    private CobRecord requestMessage;
    private CobRecord replyMessage;
    private CobRecord errorMessage;
    private CobRecord requestMsgCopy;   // FUNC X(4), KEY 9(11), FILLER X(985)

    private int wsRespCd;
    private int wsReasCd;
    private CobRecord xrefRid;          // CARDNUM X(16), CUST-ID 9(9), ACCT-ID 9(11)
    private CobRecord acctResponse;
    private CobRecord accountRecord;

    public Coacct01() {
    }

    // COBOL: (program entry, IS INITIAL - fresh working storage per invocation)
    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        initWorkingStorage();
        try {
            p1000Control();
        } catch (TaskEnd e) {
            // EXEC CICS RETURN / GOBACK
        }
    }

    private void initWorkingStorage() {
        noMoreMsgs = false;
        respQueueOpen = false;
        errQueueOpen = false;
        replyQueueOpen = false;
        cicsResp1Cd = 0;
        cicsResp2Cd = 0;
        mqConditionCode = 0;
        mqReasonCode = 0;
        mqHobj = 0;
        mqOptions = 0;
        mqBufferLength = 0;
        mqMsgCount = 0;
        mqBuffer = spaces(1000);
        mqCorrelId = pad("", 24);
        mqMsgId = pad("", 24);
        mqQueueReply = pad("", 48);
        mqQueue = pad("", 48);
        saveCorelid = pad("", 24);
        saveMsgid = pad("", 24);
        saveReply2q = pad("", 48);
        mqodObjectQmgrName = pad("", 48);
        mqodObjectName = pad("", 48);
        mqmdMsgId = pad("", 24);
        mqmdCorrelId = pad("", 24);
        mqmdReplyToQ = pad("", 48);

        errDisplay = spaces(E_LEN);
        errDisplay.putUnsigned(E_COND, 2, 0);
        errDisplay.putUnsigned(E_REASON, 5, 0);

        qmgrName = pad("", 48);
        inputQueueName = pad("", 48);
        replyQueueName = pad("", 48);
        errorQueueName = pad("", 48);
        inputQueueHandle = 0;
        outputQueueHandle = 0;
        errorQueueHandle = 0;
        qmgrHandleConn = 0;
        queueMessage = spaces(1000);
        requestMessage = spaces(1000);
        replyMessage = spaces(1000);
        errorMessage = spaces(1000);

        requestMsgCopy = spaces(1000);
        requestMsgCopy.putUnsigned(4, 11, 0);

        wsRespCd = 0;
        wsReasCd = 0;
        xrefRid = spaces(36);
        xrefRid.putUnsigned(16, 9, 0);
        xrefRid.putUnsigned(25, 11, 0);

        acctResponse = new CobRecord(R_LEN);
        acctResponse.fill((byte) ' ');
        acctResponse.putAlpha(R_ACCT_LBL, 13, "ACCOUNT ID : ");
        acctResponse.putUnsigned(R_ACCT_ID, 11, 0);
        acctResponse.putAlpha(R_STATUS_LBL, 17, "ACCOUNT STATUS : ");
        acctResponse.putAlpha(R_BAL_LBL, 10, "BALANCE : ");
        acctResponse.putZoned(R_BAL, 12, 2, true, BigDecimal.ZERO);
        acctResponse.putAlpha(R_CRLMT_LBL, 15, "CREDIT LIMIT : ");
        acctResponse.putZoned(R_CRLMT, 12, 2, true, BigDecimal.ZERO);
        acctResponse.putAlpha(R_CASH_LBL, 13, "CASH LIMIT : ");
        acctResponse.putZoned(R_CASH, 12, 2, true, BigDecimal.ZERO);
        acctResponse.putAlpha(R_OPEN_LBL, 12, "OPEN DATE : ");
        acctResponse.putAlpha(R_EXPR_LBL, 12, "EXPR DATE : ");
        acctResponse.putAlpha(R_REIS_LBL, 12, "REIS DATE : ");
        acctResponse.putAlpha(R_CYCCR_LBL, 13, "CREDIT BAL : ");
        acctResponse.putZoned(R_CYCCR, 12, 2, true, BigDecimal.ZERO);
        acctResponse.putAlpha(R_CYCDB_LBL, 12, "DEBIT BAL : ");
        acctResponse.putZoned(R_CYCDB, 12, 2, true, BigDecimal.ZERO);
        acctResponse.putAlpha(R_GRP_LBL, 11, "GROUP ID : ");

        accountRecord = new CobRecord(300);
        accountRecord.fill((byte) ' ');
    }

    // COBOL: 1000-CONTROL
    private void p1000Control() {
        inputQueueName = pad("", 48);
        qmgrName = pad("", 48);
        queueMessage.fill((byte) ' ');

        // INITIALIZE MQ-ERR-DISPLAY
        errDisplay.putAlpha(E_PARA, 25, "");
        errDisplay.putAlpha(E_MSG, 25, "");
        errDisplay.putUnsigned(E_COND, 2, 0);
        errDisplay.putUnsigned(E_REASON, 5, 0);
        errDisplay.putAlpha(E_QUEUE, 48, "");

        p2100OpenErrorQueue();

        // EXEC CICS RETRIEVE INTO(MQTM)
        String mqtmQname = cicsRetrieveMqtm();
        if (cicsResp1Cd == CicsContext.NORMAL) {
            inputQueueName = pad(mqtmQname, 48);
            replyQueueName = pad("CARD.DEMO.REPLY.ACCT", 48);
        } else {
            errDisplay.putAlpha(E_PARA, 25, "CICS RETREIVE");
            long resp1D = Math.abs((long) cicsResp1Cd) % 100000000L;
            long resp2D = 0L; // WS-CICS-RESP2-CD-D never receives a value (MOVE targets WS-CICS-RESP2-CD itself)
            String d1 = String.format("%08d", resp1D);
            String d2 = String.format("%08d", resp2D);
            Str.delimitedBySize(errDisplay, E_MSG, 25, "RESP: ", d1, d2, "END");
            p9000Error();
            p8000Termination();
        }

        p2300OpenInputQueue();
        p2400OpenOutputQueue();
        p3000GetRequest();
        while (!noMoreMsgs) {
            p4000MainProcess();
        }
        p8000Termination();
    }

    // COBOL: 2300-OPEN-INPUT-QUEUE
    private void p2300OpenInputQueue() {
        mqodObjectQmgrName = pad("", 48);
        mqodObjectName = inputQueueName;

        mqOptions = 2 + 4096 + 8192; // MQOO-INPUT-SHARED + MQOO-SAVE-ALL-CONTEXT + MQOO-FAIL-IF-QUIESCING

        mqOpen();

        if (mqConditionCode == MQCC_OK) {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
            inputQueueHandle = mqHobj;
            replyQueueOpen = true;
        } else {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
            errDisplay.putAlpha(E_QUEUE, 48, inputQueueName);
            errDisplay.putAlpha(E_MSG, 25, "INP MQOPEN ERR");
            p9000Error();
            p8000Termination();
        }
    }

    // COBOL: 2400-OPEN-OUTPUT-QUEUE
    private void p2400OpenOutputQueue() {
        mqodObjectQmgrName = pad("", 48);
        mqodObjectName = replyQueueName;

        mqOptions = 16 + 32 + 8192; // MQOO-OUTPUT + MQOO-PASS-ALL-CONTEXT + MQOO-FAIL-IF-QUIESCING

        mqOpen();

        if (mqConditionCode == MQCC_OK) {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
            outputQueueHandle = mqHobj;
            respQueueOpen = true;
        } else {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
            errDisplay.putAlpha(E_QUEUE, 48, replyQueueName);
            errDisplay.putAlpha(E_MSG, 25, "OUT MQOPEN ERR");
            p9000Error();
            p8000Termination();
        }
    }

    // COBOL: 2100-OPEN-ERROR-QUEUE
    private void p2100OpenErrorQueue() {
        errorQueueName = pad("CARD.DEMO.ERROR", 48);
        mqodObjectQmgrName = pad("", 48);
        mqodObjectName = errorQueueName;

        mqOptions = 16 + 32 + 8192; // MQOO-OUTPUT + MQOO-PASS-ALL-CONTEXT + MQOO-FAIL-IF-QUIESCING

        mqOpen();

        if (mqConditionCode == MQCC_OK) {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
            errorQueueHandle = mqHobj;
            errQueueOpen = true;
        } else {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
            errDisplay.putAlpha(E_QUEUE, 48, errorQueueName);
            errDisplay.putAlpha(E_MSG, 25, "ERR MQOPEN ERR");
            Display.line(errDisplay.getAlpha(0, E_LEN));
            p8000Termination();
        }
    }

    // COBOL: 4000-MAIN-PROCESS
    private void p4000MainProcess() {
        cics.syncpoint(false);
        p3000GetRequest();
    }

    // COBOL: 3000-GET-REQUEST
    private void p3000GetRequest() {
        int mqgmoWaitInterval = 5000;
        mqCorrelId = pad("", 24);
        mqMsgId = pad("", 24);
        mqQueue = inputQueueName;
        mqHobj = inputQueueHandle;
        mqBufferLength = 1000;
        mqmdMsgId = pad("", 24);      // MQMI-NONE
        mqmdCorrelId = pad("", 24);   // MQCI-NONE
        // INITIALIZE REQUEST-MSG-COPY REPLACING NUMERIC BY ZEROES
        requestMsgCopy.putUnsigned(4, 11, 0);

        int mqgmoOptions = 1 + 8192 + 16384 + 1; // SYNCPOINT + FAIL-IF-QUIESCING + CONVERT + WAIT (vendor values)

        mqGet(mqgmoWaitInterval, mqgmoOptions);

        if (mqConditionCode == MQCC_OK) {
            mqMsgId = mqmdMsgId;
            mqCorrelId = mqmdCorrelId;
            mqQueueReply = mqmdReplyToQ;
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
            Alpha.move(requestMessage.bytes(), 0, 1000, mqBuffer.bytes());
            saveCorelid = mqCorrelId;
            saveReply2q = mqQueueReply;
            saveMsgid = mqMsgId;
            Alpha.move(requestMsgCopy.bytes(), 0, 1000, requestMessage.bytes());
            p4000ProcessRequestReply();
            mqMsgCount = (mqMsgCount + 1) % 1000000000L;
        } else {
            if (mqReasonCode == MQRC_NO_MSG_AVAILABLE) {
                noMoreMsgs = true;
            } else {
                moveNum(errDisplay, E_COND, 2, mqConditionCode);
                moveNum(errDisplay, E_REASON, 5, mqReasonCode);
                errDisplay.putAlpha(E_QUEUE, 48, inputQueueName);
                errDisplay.putAlpha(E_MSG, 25, "INP MQGET ERR:");
                p9000Error();
                p8000Termination();
            }
        }
    }

    // COBOL: 4000-PROCESS-REQUEST-REPLY
    private void p4000ProcessRequestReply() {
        replyMessage.fill((byte) ' ');
        // INITIALIZE WS-DATE-TIME REPLACING NUMERIC BY ZEROES (WS-ABS-TIME only; not otherwise used)

        String wsFunc = requestMsgCopy.getAlpha(0, 4);
        BigDecimal wsKey = Zoned.decode(requestMsgCopy.bytes(), 4, 11, 0, false);

        if (wsFunc.equals("INQA") && wsKey.signum() > 0) {
            // MOVE WS-KEY TO WS-CARD-RID-ACCT-ID
            System.arraycopy(requestMsgCopy.bytes(), 4, xrefRid.bytes(), 25, 11);

            byte[] ridKey = xrefRid.get(25, 11);
            byte[] into = new byte[300];
            wsRespCd = cics.read(LIT_ACCTFILENAME.trim(), ridKey, into, false);
            wsReasCd = 0;
            if (wsRespCd == CicsContext.NORMAL) {
                accountRecord.copyFrom(into);
            }

            if (wsRespCd == CicsContext.NORMAL) {
                // ACCT-ID (0,11) -> WS-ACCT-ID
                System.arraycopy(accountRecord.bytes(), 0, acctResponse.bytes(), R_ACCT_ID, 11);
                // ACCT-ACTIVE-STATUS
                acctResponse.putAlpha(R_STATUS, 1, accountRecord.getAlpha(11, 1));
                copyZoned(accountRecord, 12, acctResponse, R_BAL);
                copyZoned(accountRecord, 24, acctResponse, R_CRLMT);
                copyZoned(accountRecord, 36, acctResponse, R_CASH);
                acctResponse.putAlpha(R_OPEN, 10, accountRecord.getAlpha(48, 10));
                acctResponse.putAlpha(R_EXPR, 10, accountRecord.getAlpha(58, 10));
                acctResponse.putAlpha(R_REIS, 10, accountRecord.getAlpha(68, 10));
                copyZoned(accountRecord, 78, acctResponse, R_CYCCR);
                copyZoned(accountRecord, 90, acctResponse, R_CYCDB);
                acctResponse.putAlpha(R_GRP, 10, accountRecord.getAlpha(112, 10));
                replyMessage.fill((byte) ' ');
                Alpha.move(replyMessage.bytes(), 0, 1000, acctResponse.bytes());
                p4100PutReply();
            } else if (wsRespCd == CicsContext.NOTFND) {
                String keyText = requestMsgCopy.getAlpha(4, 11);
                Str.delimitedBySize(replyMessage, 0, 1000,
                        "INVALID REQUEST PARAMETERS ", "ACCT ID : ", keyText);
                p4100PutReply();
            } else {
                moveNum(errDisplay, E_COND, 2, wsRespCd);
                moveNum(errDisplay, E_REASON, 5, wsReasCd);
                errDisplay.putAlpha(E_QUEUE, 48, inputQueueName);
                errDisplay.putAlpha(E_MSG, 25, "ERROR WHILE READING ACCTFILE");
                p9000Error();
                p8000Termination();
            }
        } else {
            String keyText = requestMsgCopy.getAlpha(4, 11);
            Str.delimitedBySize(replyMessage, 0, 1000,
                    "INVALID REQUEST PARAMETERS ", "ACCT ID : ", keyText,
                    "FUNCTION : ", wsFunc);
            p4100PutReply();
        }
    }

    // COBOL: 4100-PUT-REPLY
    private void p4100PutReply() {
        Alpha.move(mqBuffer.bytes(), 0, 1000, replyMessage.bytes());
        mqBufferLength = 1000;
        mqmdMsgId = saveMsgid;
        mqmdCorrelId = saveCorelid;
        // MQMD-FORMAT = MQFMT-STRING ; MQMD-CODEDCHARSETID = MQCCSI-Q-MGR
        int mqpmoOptions = 2 + 4096 + 8192; // SYNCPOINT + DEFAULT-CONTEXT + FAIL-IF-QUIESCING (vendor values)

        mqPut(outputQueueHandle, mqpmoOptions);

        if (mqConditionCode == MQCC_OK) {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
        } else {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
            errDisplay.putAlpha(E_QUEUE, 48, replyQueueName);
            errDisplay.putAlpha(E_MSG, 25, "MQPUT ERR");
            p9000Error();
            p8000Termination();
        }
    }

    // COBOL: 9000-ERROR
    private void p9000Error() {
        errorMessage.fill((byte) ' ');
        Alpha.move(errorMessage.bytes(), 0, 1000, errDisplay.bytes());
        Alpha.move(mqBuffer.bytes(), 0, 1000, errorMessage.bytes());
        mqBufferLength = 1000;
        // MQMD-FORMAT = MQFMT-STRING ; MQMD-CODEDCHARSETID = MQCCSI-Q-MGR
        int mqpmoOptions = 2 + 4096 + 8192;

        mqPut(errorQueueHandle, mqpmoOptions);

        if (mqConditionCode == MQCC_OK) {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
        } else {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
            errDisplay.putAlpha(E_QUEUE, 48, errorQueueName);
            errDisplay.putAlpha(E_MSG, 25, "MQPUT ERR");
            Display.line(errDisplay.getAlpha(0, E_LEN));
            p8000Termination();
        }
    }

    // COBOL: 8000-TERMINATION
    private void p8000Termination() {
        if (replyQueueOpen) {
            p5000CloseInputQueue();
        }
        if (respQueueOpen) {
            p5100CloseOutputQueue();
        }
        if (errQueueOpen) {
            p5200CloseErrorQueue();
        }
        // EXEC CICS RETURN END-EXEC ; GOBACK
        throw new TaskEnd();
    }

    // COBOL: 5000-CLOSE-INPUT-QUEUE
    private void p5000CloseInputQueue() {
        mqQueue = inputQueueName;
        mqHobj = inputQueueHandle;
        mqOptions = 0; // MQCO-NONE

        mqClose();

        if (mqConditionCode == MQCC_OK) {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
        } else {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
            errDisplay.putAlpha(E_QUEUE, 48, inputQueueName);
            errDisplay.putAlpha(E_MSG, 25, "MQCLOSE ERR");
            p8000Termination();
        }
    }

    // COBOL: 5100-CLOSE-OUTPUT-QUEUE
    private void p5100CloseOutputQueue() {
        mqQueue = replyQueueName;
        mqHobj = outputQueueHandle;
        mqOptions = 0; // MQCO-NONE

        mqClose();

        if (mqConditionCode == MQCC_OK) {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
        } else {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
            errDisplay.putAlpha(E_QUEUE, 48, inputQueueName);
            errDisplay.putAlpha(E_MSG, 25, "MQCLOSE ERR");
            p8000Termination();
        }
    }

    // COBOL: 5200-CLOSE-ERROR-QUEUE
    private void p5200CloseErrorQueue() {
        mqQueue = errorQueueName;
        mqHobj = errorQueueHandle;
        mqOptions = 0; // MQCO-NONE

        mqClose();

        if (mqConditionCode == MQCC_OK) {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
        } else {
            moveNum(errDisplay, E_COND, 2, mqConditionCode);
            moveNum(errDisplay, E_REASON, 5, mqReasonCode);
            errDisplay.putAlpha(E_QUEUE, 48, errorQueueName);
            errDisplay.putAlpha(E_MSG, 25, "MQCLOSE ERR");
            p9000Error();
            p8000Termination();
        }
    }

    // ---- MQ / CICS middleware calls with no platform counterpart ----

    // COBOL: EXEC CICS RETRIEVE INTO(MQTM)
    private String cicsRetrieveMqtm() {
        throw new UnsupportedOperationException("EXEC CICS RETRIEVE INTO(MQTM) is not supported by the platform");
    }

    // COBOL: CALL 'MQOPEN'
    private void mqOpen() {
        throw new UnsupportedOperationException("MQ middleware call MQOPEN is not supported");
    }

    // COBOL: CALL 'MQGET'
    private void mqGet(int waitInterval, int options) {
        throw new UnsupportedOperationException("MQ middleware call MQGET is not supported");
    }

    // COBOL: CALL 'MQPUT'
    private void mqPut(int handle, int options) {
        throw new UnsupportedOperationException("MQ middleware call MQPUT is not supported");
    }

    // COBOL: CALL 'MQCLOSE'
    private void mqClose() {
        throw new UnsupportedOperationException("MQ middleware call MQCLOSE is not supported");
    }

    // ---- helpers ----

    private static CobRecord spaces(int len) {
        CobRecord r = new CobRecord(len);
        r.fill((byte) ' ');
        return r;
    }

    private static String pad(String s, int len) {
        if (s.length() >= len) {
            return s.substring(0, len);
        }
        StringBuilder sb = new StringBuilder(s);
        while (sb.length() < len) {
            sb.append(' ');
        }
        return sb.toString();
    }

    /** MOVE of a signed binary value to an unsigned PIC 9(len) item: absolute value, high-order truncation. */
    private static void moveNum(CobRecord dst, int off, int len, long v) {
        long mod = 1;
        for (int i = 0; i < len; i++) {
            mod *= 10;
        }
        dst.putUnsigned(off, len, Math.abs(v) % mod);
    }

    /** MOVE S9(10)V99 to S9(10)V99. */
    private static void copyZoned(CobRecord src, int srcOff, CobRecord dst, int dstOff) {
        BigDecimal v = src.getZoned(srcOff, 12, 2, true);
        dst.putZoned(dstOff, 12, 2, true, v);
    }
}
