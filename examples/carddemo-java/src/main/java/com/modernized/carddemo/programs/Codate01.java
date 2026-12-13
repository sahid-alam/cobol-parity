package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public final class Codate01 implements CobolProgram {

    // MQ constants (CMQV)
    private static final int MQCC_OK = 0;
    private static final int MQRC_NO_MSG_AVAILABLE = 2033;
    private static final int MQOO_INPUT_SHARED = 2;
    private static final int MQOO_OUTPUT = 16;
    private static final int MQOO_SAVE_ALL_CONTEXT = 128;
    private static final int MQOO_PASS_ALL_CONTEXT = 512;
    private static final int MQOO_FAIL_IF_QUIESCING = 8192;
    private static final int MQGMO_WAIT = 1;
    private static final int MQGMO_SYNCPOINT = 2;
    private static final int MQGMO_CONVERT = 16384;
    private static final int MQGMO_FAIL_IF_QUIESCING = 8192;
    private static final int MQPMO_SYNCPOINT = 2;
    private static final int MQPMO_DEFAULT_CONTEXT = 32;
    private static final int MQPMO_FAIL_IF_QUIESCING = 8192;
    private static final int MQCO_NONE = 0;

    /** Ends the CICS task (EXEC CICS RETURN / GOBACK). */
    private static final class TaskEnd extends RuntimeException {
        private static final long serialVersionUID = 1L;
        TaskEnd() { super(null, null, false, false); }
    }

    // flags
    private boolean noMoreMsgs = false;
    private boolean respQueueOpen = false;
    private boolean errQueueOpen = false;
    private boolean replyQueueOpen = false;

    // CICS resp codes
    private int cicsResp1 = 0;
    private int cicsResp2 = 0;
    private int cicsResp1D = 0;
    private int cicsResp2D = 0;

    // date fields
    private String wsMmddyyyy = pad("", 10);
    private String wsTime = pad("", 8);

    // MQ fields
    private String mqQueue = pad("", 48);
    private String mqQueueReply = pad("", 48);
    private int mqConditionCode = 0;
    private int mqReasonCode = 0;
    private int mqHobj = 0;
    private int mqOptions = 0;
    private int mqBufferLength;
    private String mqBuffer = pad("", 1000);
    private int mqMsgCount = 0;
    private String saveCorelid = pad("", 24);
    private String saveMsgid = pad("", 24);
    private String saveReply2q = pad("", 48);
    private int mqGmoWaitInterval;
    private int mqGmoOptions;
    private int mqPmoOptions;

    // MQ-ERR-DISPLAY (113 bytes)
    private final CobRecord mqErr = new CobRecord(113);

    private String inputQueueName = pad("", 48);
    private String replyQueueName = pad("", 48);
    private String errorQueueName = pad("", 48);
    private String qmgrName = pad("", 48);
    private int inputQueueHandle = 0;
    private int outputQueueHandle = 0;
    private int errorQueueHandle = 0;
    private String queueMessage = pad("", 1000);
    private String requestMessage = pad("", 1000);
    private String replyMessage = pad("", 1000);
    private String errorMessage = pad("", 1000);

    // REQUEST-MSG-COPY
    private String wsFunc = pad("", 4);
    private String wsKey = "00000000000";
    private String wsFiller = pad("", 985);

    private CicsContext cics;

    public Codate01() {
        mqErr.fill((byte) ' ');
    }

    private static String pad(String s, int n) {
        if (s == null) s = "";
        if (s.length() >= n) return s.substring(0, n);
        StringBuilder sb = new StringBuilder(s);
        while (sb.length() < n) sb.append(' ');
        return sb.toString();
    }

    private static String num(long v, int digits) {
        String s = Long.toString(Math.abs(v));
        if (s.length() > digits) s = s.substring(s.length() - digits);
        return "0".repeat(digits - s.length()) + s;
    }

    // MQ-ERR-DISPLAY accessors
    private void setErrPara(String s) { mqErr.putAlpha(0, 25, pad(s, 25)); }
    private void setErrMsg(String s) { mqErr.putAlpha(27, 25, pad(s, 25)); }
    private void setErrCond(int v) { mqErr.putAlpha(54, 2, num(v, 2)); }
    private void setErrReason(int v) { mqErr.putAlpha(58, 5, num(v, 5)); }
    private void setErrQueue(String s) { mqErr.putAlpha(65, 48, pad(s, 48)); }

    private void fillErrOk() {
        setErrCond(mqConditionCode);
        setErrReason(mqReasonCode);
    }

    // ---- MQ middleware (not available) ----
    private void mqOpen() {
        throw new UnsupportedOperationException("MQOPEN: MQ middleware not supported");
    }

    private void mqGet() {
        throw new UnsupportedOperationException("MQGET: MQ middleware not supported");
    }

    private void mqPut(int handle) {
        throw new UnsupportedOperationException("MQPUT: MQ middleware not supported");
    }

    private void mqClose() {
        throw new UnsupportedOperationException("MQCLOSE: MQ middleware not supported");
    }

    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        try {
            p1000Control();
        } catch (TaskEnd e) {
            // task ended via EXEC CICS RETURN
        }
    }

    // COBOL: 1000-CONTROL
    private void p1000Control() {
        inputQueueName = pad("", 48);
        qmgrName = pad("", 48);
        queueMessage = pad("", 1000);

        // INITIALIZE MQ-ERR-DISPLAY
        setErrPara("");
        setErrMsg("");
        setErrCond(0);
        setErrReason(0);
        setErrQueue("");

        p2100OpenErrorQueue();

        // EXEC CICS RETRIEVE INTO(MQTM)
        byte[] retrieved = cics.commarea();
        String mqtmQname = null;
        if (retrieved != null && retrieved.length >= 56) {
            cicsResp1 = CicsContext.NORMAL;
            mqtmQname = Alpha.get(retrieved, 8, 48);
        } else {
            cicsResp1 = CicsContext.INVREQ;
        }
        cicsResp2 = 0;

        if (cicsResp1 == CicsContext.NORMAL) {
            inputQueueName = pad(mqtmQname, 48);
            replyQueueName = pad("CARD.DEMO.REPLY.DATE", 48);
        } else {
            setErrPara("CICS RETRIEVE");
            cicsResp1D = (int) Math.abs((long) cicsResp1);
            // MOVE WS-CICS-RESP2-CD TO WS-CICS-RESP2-CD (no-op)
            Str.delimitedBySize(mqErr, 27, 25,
                    "RESP: ", num(cicsResp1D, 8), num(cicsResp2D, 8), "END");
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
        mqOptions = MQOO_INPUT_SHARED + MQOO_SAVE_ALL_CONTEXT + MQOO_FAIL_IF_QUIESCING;
        mqOpen();
        if (mqConditionCode == MQCC_OK) {
            fillErrOk();
            inputQueueHandle = mqHobj;
            replyQueueOpen = true;
        } else {
            fillErrOk();
            setErrQueue(inputQueueName);
            setErrMsg("INP MQOPEN ERR");
            p9000Error();
            p8000Termination();
        }
    }

    // COBOL: 2400-OPEN-OUTPUT-QUEUE
    private void p2400OpenOutputQueue() {
        mqOptions = MQOO_OUTPUT + MQOO_PASS_ALL_CONTEXT + MQOO_FAIL_IF_QUIESCING;
        mqOpen();
        if (mqConditionCode == MQCC_OK) {
            fillErrOk();
            outputQueueHandle = mqHobj;
            respQueueOpen = true;
        } else {
            fillErrOk();
            setErrQueue(replyQueueName);
            setErrMsg("OUT MQOPEN ERR");
            p9000Error();
            p8000Termination();
        }
    }

    // COBOL: 2100-OPEN-ERROR-QUEUE
    private void p2100OpenErrorQueue() {
        errorQueueName = pad("CARD.DEMO.ERROR", 48);
        mqOptions = MQOO_OUTPUT + MQOO_PASS_ALL_CONTEXT + MQOO_FAIL_IF_QUIESCING;
        mqOpen();
        if (mqConditionCode == MQCC_OK) {
            fillErrOk();
            errorQueueHandle = mqHobj;
            errQueueOpen = true;
        } else {
            fillErrOk();
            setErrQueue(errorQueueName);
            setErrMsg("ERR MQOPEN ERR");
            Display.line(Alpha.get(mqErr.bytes(), 0, 113));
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
        mqGmoWaitInterval = 5000;
        String mqCorrelid = pad("", 24);
        String mqMsgId = pad("", 24);
        mqQueue = inputQueueName;
        mqHobj = inputQueueHandle;
        mqBufferLength = 1000;
        // MQMD-MSGID = MQMI-NONE, MQMD-CORRELID = MQCI-NONE
        wsFunc = pad("", 4);
        wsKey = "00000000000";
        wsFiller = pad("", 985);

        mqGmoOptions = MQGMO_SYNCPOINT + MQGMO_FAIL_IF_QUIESCING + MQGMO_CONVERT + MQGMO_WAIT;

        mqGet();

        if (mqConditionCode == MQCC_OK) {
            // MQMD fields come from the MQGET descriptor
            mqMsgId = pad("", 24);
            mqCorrelid = pad("", 24);
            mqQueueReply = pad("", 48);
            fillErrOk();
            requestMessage = mqBuffer;
            saveCorelid = mqCorrelid;
            saveReply2q = mqQueueReply;
            saveMsgid = mqMsgId;
            wsFunc = requestMessage.substring(0, 4);
            wsKey = requestMessage.substring(4, 15);
            wsFiller = requestMessage.substring(15, 1000);
            p4000ProcessRequestReply();
            mqMsgCount = (int) ((mqMsgCount + 1L) % 1_000_000_000L);
        } else {
            if (mqReasonCode == MQRC_NO_MSG_AVAILABLE) {
                noMoreMsgs = true;
            } else {
                fillErrOk();
                setErrQueue(inputQueueName);
                setErrMsg("INP MQGET ERR:");
                p9000Error();
                p8000Termination();
            }
        }
    }

    // COBOL: 4000-PROCESS-REQUEST-REPLY
    private void p4000ProcessRequestReply() {
        replyMessage = pad("", 1000);
        wsMmddyyyy = pad("", 10);
        wsTime = pad("", 8);

        // EXEC CICS ASKTIME / FORMATTIME
        LocalDateTime now = LocalDateTime.now();
        wsMmddyyyy = pad(now.format(DateTimeFormatter.ofPattern("MM-dd-yyyy")), 10);
        wsTime = pad(now.format(DateTimeFormatter.ofPattern("HH:mm:ss")), 8);

        replyMessage = pad("SYSTEM DATE : " + wsMmddyyyy + "SYSTEM TIME : " + wsTime, 1000);
        p4100PutReply();
    }

    // COBOL: 4100-PUT-REPLY
    private void p4100PutReply() {
        mqBuffer = replyMessage;
        mqBufferLength = 1000;
        // MQMD-MSGID = SAVE-MSGID, MQMD-CORRELID = SAVE-CORELID,
        // MQMD-FORMAT = MQFMT-STRING, MQMD-CODEDCHARSETID = MQCCSI-Q-MGR
        mqPmoOptions = MQPMO_SYNCPOINT + MQPMO_DEFAULT_CONTEXT + MQPMO_FAIL_IF_QUIESCING;

        mqPut(outputQueueHandle);

        if (mqConditionCode == MQCC_OK) {
            fillErrOk();
        } else {
            fillErrOk();
            setErrQueue(replyQueueName);
            setErrMsg("MQPUT ERR");
            p9000Error();
            p8000Termination();
        }
    }

    // COBOL: 9000-ERROR
    private void p9000Error() {
        errorMessage = pad(Alpha.get(mqErr.bytes(), 0, 113), 1000);
        mqBuffer = errorMessage;
        mqBufferLength = 1000;
        mqPmoOptions = MQPMO_SYNCPOINT + MQPMO_DEFAULT_CONTEXT + MQPMO_FAIL_IF_QUIESCING;

        mqPut(errorQueueHandle);

        if (mqConditionCode == MQCC_OK) {
            fillErrOk();
        } else {
            fillErrOk();
            setErrQueue(errorQueueName);
            setErrMsg("MQPUT ERR");
            Display.line(Alpha.get(mqErr.bytes(), 0, 113));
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
        // EXEC CICS RETURN END-EXEC / GOBACK
        throw new TaskEnd();
    }

    // COBOL: 5000-CLOSE-INPUT-QUEUE
    private void p5000CloseInputQueue() {
        mqQueue = inputQueueName;
        mqHobj = inputQueueHandle;
        mqOptions = MQCO_NONE;
        mqClose();
        if (mqConditionCode == MQCC_OK) {
            fillErrOk();
        } else {
            fillErrOk();
            setErrQueue(inputQueueName);
            setErrMsg("MQCLOSE ERR");
            p8000Termination();
        }
    }

    // COBOL: 5100-CLOSE-OUTPUT-QUEUE
    private void p5100CloseOutputQueue() {
        mqQueue = replyQueueName;
        mqHobj = outputQueueHandle;
        mqOptions = MQCO_NONE;
        mqClose();
        if (mqConditionCode == MQCC_OK) {
            fillErrOk();
        } else {
            fillErrOk();
            setErrQueue(inputQueueName);
            setErrMsg("MQCLOSE ERR");
            p8000Termination();
        }
    }

    // COBOL: 5200-CLOSE-ERROR-QUEUE
    private void p5200CloseErrorQueue() {
        mqQueue = errorQueueName;
        mqHobj = errorQueueHandle;
        mqOptions = MQCO_NONE;
        mqClose();
        if (mqConditionCode == MQCC_OK) {
            fillErrOk();
        } else {
            fillErrOk();
            setErrQueue(errorQueueName);
            setErrMsg("MQCLOSE ERR");
            p9000Error();
            p8000Termination();
        }
    }
}
