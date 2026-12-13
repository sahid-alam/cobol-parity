package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;

public final class Csutldtc implements CobolProgram {

    // WS-MESSAGE layout offsets
    private static final int MSG_LEN = 80;
    private static final int O_SEVERITY = 0;      // X(4) / 9(4)
    private static final int O_MSG_NO = 15;       // X(4) / 9(4)
    private static final int O_RESULT = 20;       // X(15)
    private static final int O_DATE = 45;         // X(10)
    private static final int O_DATE_FMT = 66;     // X(10)

    // FEEDBACK-TOKEN-VALUE constants (first 8 bytes of FEEDBACK-CODE)
    private static final byte[] FC_INVALID_DATE = hex(0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00);
    private static final byte[] FC_INSUFFICIENT_DATA = hex(0x00, 0x03, 0x09, 0xCB, 0x59, 0xC3, 0xC5, 0xC5);
    private static final byte[] FC_BAD_DATE_VALUE = hex(0x00, 0x03, 0x09, 0xCC, 0x59, 0xC3, 0xC5, 0xC5);
    private static final byte[] FC_INVALID_ERA = hex(0x00, 0x03, 0x09, 0xCD, 0x59, 0xC3, 0xC5, 0xC5);
    private static final byte[] FC_UNSUPP_RANGE = hex(0x00, 0x03, 0x09, 0xD1, 0x59, 0xC3, 0xC5, 0xC5);
    private static final byte[] FC_INVALID_MONTH = hex(0x00, 0x03, 0x09, 0xD5, 0x59, 0xC3, 0xC5, 0xC5);
    private static final byte[] FC_BAD_PIC_STRING = hex(0x00, 0x03, 0x09, 0xD6, 0x59, 0xC3, 0xC5, 0xC5);
    private static final byte[] FC_NON_NUMERIC_DATA = hex(0x00, 0x03, 0x09, 0xD8, 0x59, 0xC3, 0xC5, 0xC5);
    private static final byte[] FC_YEAR_IN_ERA_ZERO = hex(0x00, 0x03, 0x09, 0xD9, 0x59, 0xC3, 0xC5, 0xC5);

    // WORKING-STORAGE
    private CobRecord wsDateToTest;   // 2-byte length + text (max 256)
    private CobRecord wsDateFormat;
    private int outputLillian;
    private CobRecord wsMessage;
    private CobRecord feedbackCode;   // 8-byte token + 4 byte I-S-INFO
    private int returnCode;

    public Csutldtc() {
    }

    private static byte[] hex(int... v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) {
            b[i] = (byte) v[i];
        }
        return b;
    }

    @Override
    public int call(CobRecord... using) {
        CobRecord lsDate = using[0];
        CobRecord lsDateFormat = using[1];
        CobRecord lsResult = using[2];

        wsDateToTest = new CobRecord(2 + 256);
        wsDateFormat = new CobRecord(2 + 256);
        feedbackCode = new CobRecord(12);
        returnCode = 0;

        // Initial VALUEs for WS-MESSAGE
        wsMessage = new CobRecord(MSG_LEN);
        wsMessage.fill((byte) ' ');
        wsMessage.putAlpha(4, 11, "Mesg Code:");
        wsMessage.putAlpha(36, 9, "TstDate:");
        wsMessage.putAlpha(56, 10, "Mask used:");

        // INITIALIZE WS-MESSAGE (FILLER items untouched; alphanumerics to spaces)
        wsMessage.putAlpha(O_SEVERITY, 4, "");
        wsMessage.putAlpha(O_MSG_NO, 4, "");
        wsMessage.putAlpha(O_RESULT, 15, "");
        wsMessage.putAlpha(O_DATE, 10, "");
        wsMessage.putAlpha(O_DATE_FMT, 10, "");
        // MOVE SPACES TO WS-DATE
        wsMessage.putAlpha(O_DATE, 10, "");

        a000Main(lsDate, lsDateFormat);

        // MOVE WS-MESSAGE TO LS-RESULT
        lsResult.putAlpha(0, 80, wsMessage.getAlpha(0, MSG_LEN));
        // MOVE WS-SEVERITY-N TO RETURN-CODE
        returnCode = (int) wsMessage.getUnsigned(O_SEVERITY, 4);
        return returnCode;
    }

    // COBOL: A000-MAIN
    private void a000Main(CobRecord lsDate, CobRecord lsDateFormat) {
        String date = lsDate.getAlpha(0, 10);
        String fmt = lsDateFormat.getAlpha(0, 10);

        // MOVE LENGTH OF LS-DATE TO VSTRING-LENGTH OF WS-DATE-TO-TEST
        wsDateToTest.putUnsigned(0, 2, 10);
        // MOVE LS-DATE TO VSTRING-TEXT OF WS-DATE-TO-TEST, WS-DATE
        wsDateToTest.putAlpha(2, 10, date);
        wsMessage.putAlpha(O_DATE, 10, date);
        // MOVE LENGTH OF LS-DATE-FORMAT TO VSTRING-LENGTH OF WS-DATE-FORMAT
        wsDateFormat.putUnsigned(0, 2, 10);
        // MOVE LS-DATE-FORMAT TO VSTRING-TEXT OF WS-DATE-FORMAT, WS-DATE-FMT
        wsDateFormat.putAlpha(2, 10, fmt);
        wsMessage.putAlpha(O_DATE_FMT, 10, fmt);
        // MOVE 0 TO OUTPUT-LILLIAN
        outputLillian = 0;

        // CALL "CEEDAYS"
        ceedays(wsDateToTest, wsDateFormat);

        // MOVE WS-DATE-TO-TEST TO WS-DATE (group move: current size 12, truncated to 10)
        int curLen = (int) wsDateToTest.getUnsigned(0, 2);
        byte[] grp = wsDateToTest.get(0, 2 + curLen);
        wsMessage.putAlpha(O_DATE, 10, grp);

        // MOVE SEVERITY OF FEEDBACK-CODE TO WS-SEVERITY-N
        int severity = signedBinary(feedbackCode, 0);
        wsMessage.putZoned(O_SEVERITY, 4, 0, false, BigDecimal.valueOf(Math.abs(severity) % 10000));
        // MOVE MSG-NO OF FEEDBACK-CODE TO WS-MSG-NO-N
        int msgNo = signedBinary(feedbackCode, 2);
        wsMessage.putZoned(O_MSG_NO, 4, 0, false, BigDecimal.valueOf(Math.abs(msgNo) % 10000));

        byte[] token = feedbackCode.get(0, 8);
        String result;
        if (Arrays.equals(token, FC_INVALID_DATE)) {
            result = "Date is valid";
        } else if (Arrays.equals(token, FC_INSUFFICIENT_DATA)) {
            result = "Insufficient";
        } else if (Arrays.equals(token, FC_BAD_DATE_VALUE)) {
            result = "Datevalue error";
        } else if (Arrays.equals(token, FC_INVALID_ERA)) {
            result = "Invalid Era    ";
        } else if (Arrays.equals(token, FC_UNSUPP_RANGE)) {
            result = "Unsupp. Range  ";
        } else if (Arrays.equals(token, FC_INVALID_MONTH)) {
            result = "Invalid month  ";
        } else if (Arrays.equals(token, FC_BAD_PIC_STRING)) {
            result = "Bad Pic String ";
        } else if (Arrays.equals(token, FC_NON_NUMERIC_DATA)) {
            result = "Nonnumeric data";
        } else if (Arrays.equals(token, FC_YEAR_IN_ERA_ZERO)) {
            result = "YearInEra is 0 ";
        } else {
            result = "Date is invalid";
        }
        wsMessage.putAlpha(O_RESULT, 15, result);
    }

    // COBOL: A000-MAIN-EXIT
    private void a000MainExit() {
        // EXIT
    }

    private static int signedBinary(CobRecord r, int off) {
        return (short) ((((r.bytes()[off]) & 0xFF) << 8) | (r.bytes()[off + 1] & 0xFF));
    }

    private void setFeedback(byte[] token) {
        feedbackCode.fill((byte) 0);
        System.arraycopy(token, 0, feedbackCode.bytes(), 0, 8);
    }

    // Inline emulation of CEEDAYS (system routine): sets OUTPUT-LILLIAN and FEEDBACK-CODE
    private void ceedays(CobRecord dateVs, CobRecord fmtVs) {
        int dl = (int) dateVs.getUnsigned(0, 2);
        int fl = (int) fmtVs.getUnsigned(0, 2);
        String date = rtrim(dateVs.getAlpha(2, dl));
        String mask = rtrim(fmtVs.getAlpha(2, fl)).toUpperCase();

        if (mask.isEmpty()) {
            setFeedback(FC_BAD_PIC_STRING);
            return;
        }
        if (date.isEmpty()) {
            setFeedback(FC_INSUFFICIENT_DATA);
            return;
        }

        int year = -1;
        int month = -1;
        int day = -1;
        int julian = -1;
        boolean hasYear = false;
        int pos = 0;
        int i = 0;
        boolean nonNumeric = false;
        boolean insufficient = false;
        boolean badValue = false;

        while (i < mask.length()) {
            int w;
            char kind;
            if (mask.startsWith("YYYY", i)) {
                w = 4;
                kind = 'Y';
                i += 4;
            } else if (mask.startsWith("YY", i)) {
                w = 2;
                kind = 'y';
                i += 2;
            } else if (mask.startsWith("MM", i) && !mask.startsWith("MMM", i)) {
                w = 2;
                kind = 'M';
                i += 2;
            } else if (mask.startsWith("DDD", i)) {
                w = 3;
                kind = 'J';
                i += 3;
            } else if (mask.startsWith("DD", i)) {
                w = 2;
                kind = 'D';
                i += 2;
            } else if (Character.isLetter(mask.charAt(i))) {
                setFeedback(FC_BAD_PIC_STRING);
                return;
            } else {
                char lit = mask.charAt(i);
                i++;
                if (pos >= date.length()) {
                    insufficient = true;
                } else {
                    if (date.charAt(pos) != lit) {
                        badValue = true;
                    }
                    pos++;
                }
                continue;
            }
            if (pos + w > date.length()) {
                insufficient = true;
                pos = date.length();
                continue;
            }
            String part = date.substring(pos, pos + w);
            pos += w;
            boolean digits = true;
            for (int k = 0; k < part.length(); k++) {
                if (part.charAt(k) < '0' || part.charAt(k) > '9') {
                    digits = false;
                }
            }
            if (!digits) {
                nonNumeric = true;
                continue;
            }
            int v = Integer.parseInt(part);
            switch (kind) {
                case 'Y' -> {
                    year = v;
                    hasYear = true;
                }
                case 'y' -> {
                    year = v < 50 ? 2000 + v : 1900 + v;
                    hasYear = true;
                }
                case 'M' -> month = v;
                case 'D' -> day = v;
                case 'J' -> julian = v;
                default -> { }
            }
        }

        if (insufficient) {
            setFeedback(FC_INSUFFICIENT_DATA);
            return;
        }
        if (nonNumeric) {
            setFeedback(FC_NON_NUMERIC_DATA);
            return;
        }
        if (pos < date.length() || badValue) {
            setFeedback(FC_BAD_DATE_VALUE);
            return;
        }
        if (!hasYear) {
            setFeedback(FC_BAD_PIC_STRING);
            return;
        }
        if (year == 0) {
            setFeedback(FC_YEAR_IN_ERA_ZERO);
            return;
        }
        if (year < 1582 || year > 9999) {
            setFeedback(FC_UNSUPP_RANGE);
            return;
        }

        LocalDate ld;
        if (julian >= 0) {
            int len = YearMonth.of(year, 1).isLeapYear() ? 366 : 365;
            if (julian < 1 || julian > len) {
                setFeedback(FC_BAD_DATE_VALUE);
                return;
            }
            ld = LocalDate.ofYearDay(year, julian);
        } else {
            if (month < 0 || day < 0) {
                setFeedback(FC_BAD_PIC_STRING);
                return;
            }
            if (month < 1 || month > 12) {
                setFeedback(FC_INVALID_MONTH);
                return;
            }
            if (day < 1 || day > YearMonth.of(year, month).lengthOfMonth()) {
                setFeedback(FC_BAD_DATE_VALUE);
                return;
            }
            ld = LocalDate.of(year, month, day);
        }
        LocalDate base = LocalDate.of(1582, 10, 15);
        if (ld.isBefore(base)) {
            setFeedback(FC_UNSUPP_RANGE);
            return;
        }
        outputLillian = (int) (ChronoUnit.DAYS.between(base, ld) + 1);
        setFeedback(FC_INVALID_DATE);
    }

    private static String rtrim(String s) {
        int e = s.length();
        while (e > 0 && s.charAt(e - 1) == ' ') {
            e--;
        }
        return s.substring(0, e);
    }
}
