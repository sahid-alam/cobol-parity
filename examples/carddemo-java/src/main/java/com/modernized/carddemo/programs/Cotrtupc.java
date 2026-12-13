package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class Cotrtupc implements CobolProgram {

    // ---------------------------------------------------------------- literals
    private static final String LIT_THISPGM = "COTRTUPC";
    private static final String LIT_THISTRANID = "CTTU";
    private static final String LIT_THISMAPSET = "COTRTUP";   // X(8) 'COTRTUP ' ; used in X(7) targets
    private static final String LIT_THISMAP = "CTRTUPA";
    private static final String LIT_ADMINPGM = "COADM01C";
    private static final String LIT_ADMINTRANID = "CA00";
    private static final String LIT_LISTTPGM = "COTRTLIC";

    private static final String TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String TITLE02 = "              CardDemo                  ";

    private static final char DFHBMFSE = 'A';
    private static final char DFHBMPRF = '/';
    private static final char DFHBMASB = '8';
    private static final char DFHBMDAR = '<';
    private static final char DFHRED = '2';

    // info messages (X(40))
    private static final String M_FOUND_DATA = "Selected transaction type shown above";
    private static final String M_PROMPT_SEARCH = "Enter transaction type to be maintained";
    private static final String M_PROMPT_CREATE = "Press F05 to add. F12 to cancel";
    private static final String M_PROMPT_DELETE = "Delete this record ? Press F4 to confirm";
    private static final String M_DELETE_OK = "Delete successful.";
    private static final String M_PROMPT_CHANGES = "Update transaction type details shown.";
    private static final String M_PROMPT_NEWDATA = "Enter new transaction type details.";
    private static final String M_PROMPT_CONFIRM = "Changes validated.Press F5 to save";
    private static final String M_UPDATE_OK = "Changes committed to database";
    private static final String M_FAILURE = "Changes unsuccessful";

    // return messages (X(75))
    private static final String R_INVALID_KEY = "Invalid Key pressed. ";
    private static final String R_RECORD_NOT_FOUND = "No record found for this key in database";
    private static final String R_NO_SEARCH = "No input received";
    private static final String R_NO_CHANGES = "No change detected with respect to values fetched.";
    private static final String R_COULD_NOT_LOCK = "Could not lock record for update";
    private static final String R_DATA_CHANGED = "Record changed by some one else. Please review";
    private static final String R_UPDATE_CANCELLED = "Update was cancelled";
    private static final String R_UPDATE_FAILED = "Update of record failed";
    private static final String R_DELETE_FAILED = "Delete of record failed";
    private static final String R_DELETE_CANCELLED = "Delete was cancelled";
    private static final String R_INVALID_KEY_PRESSED = "Invalid key pressed";

    // commarea offsets (CARDDEMO-COMMAREA, 160 bytes)
    private static final int CD_LEN = 160;
    private static final int PG_LEN = 105;

    private static final class TaskEnd extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }

    // ---------------------------------------------------------------- state
    private CicsContext cics;

    private CobRecord cd;               // CARDDEMO-COMMAREA
    private char action;                // TTUP-CHANGE-ACTION
    private String oldType, oldDesc, newType, newDesc;

    private String ccAid;               // CCARD-AID
    private String ccNextProg, ccNextMapset, ccNextMap, ccErrorMsg;

    private String returnMsg;           // X(75)
    private String infoMsg;             // X(40)
    private String stringOut;           // X(40)
    private char inputFlag;
    private char pfkFlag;
    private char dataChangedFlag;
    private char tranFlag;              // WS-EDIT-TTYP-FLAG
    private char descFlags;             // WS-EDIT-DESC-FLAGS
    private char alnumFlag;             // WS-EDIT-ALPHANUM-ONLY-FLAGS
    private char foundFlag;             // WS-TRANTYPE-MASTER-READ-FLAG
    private String editVarName;
    private String alphanumOnly;        // X(256)
    private int alphanumLen;
    private String dispSqlcode;

    private String trtypcdi, trtydsci;  // received map input

    private String dclTrType;
    private String dclDescText;
    private int dclDescLen;
    private int sqlcode;
    private String sqlerrm;

    private String abendCode, abendCulprit, abendReason, abendMsg;

    // output map
    private final Map<String, String> o = new LinkedHashMap<>();
    private final Map<String, Character> attrA = new LinkedHashMap<>();
    private final Map<String, Character> attrC = new LinkedHashMap<>();
    private final Map<String, Integer> curL = new LinkedHashMap<>();

    public Cotrtupc() {
    }

    // ---------------------------------------------------------------- helpers
    private static String pad(String s, int n) {
        if (s == null) s = "";
        if (s.length() >= n) return s.substring(0, n);
        return s + " ".repeat(n - s.length());
    }

    private static String low(int n) {
        return "\0".repeat(n);
    }

    private static boolean isLow(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) != '\0') return false;
        return true;
    }

    private static boolean isSpaces(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) != ' ') return false;
        return true;
    }

    /** FUNCTION TRIM: strips leading and trailing spaces only. */
    private static String trim(String s) {
        int b = 0, e = s.length();
        while (b < e && s.charAt(b) == ' ') b++;
        while (e > b && s.charAt(e - 1) == ' ') e--;
        return s.substring(b, e);
    }

    private static int trimLen(String s) {
        return trim(s).length();
    }

    /** COBOL alphanumeric comparison: shorter operand padded with spaces. */
    private static boolean eq(String a, String b) {
        int n = Math.max(a.length(), b.length());
        return pad(a, n).equals(pad(b, n));
    }

    private static String upper(String s) {
        return s.toUpperCase(Locale.ROOT);
    }

    private static String stringInto(String target, String... parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) sb.append(p);
        int n = Math.min(target.length(), sb.length());
        return sb.substring(0, n) + target.substring(n);
    }

    private static BigDecimal numvalOrNull(String s) {
        String t = trim(s);
        boolean neg = false;
        boolean sign = false;
        if (t.startsWith("+") || t.startsWith("-")) {
            neg = t.charAt(0) == '-';
            t = trim(t.substring(1));
            sign = true;
        }
        if (!sign) {
            String u = upper(t);
            if (u.endsWith("CR") || u.endsWith("DB")) {
                neg = true;
                t = trim(t.substring(0, t.length() - 2));
            } else if (u.endsWith("+") || u.endsWith("-")) {
                neg = u.endsWith("-");
                t = trim(t.substring(0, t.length() - 1));
            }
        }
        if (t.isEmpty()) return null;
        int dots = 0, digits = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c >= '0' && c <= '9') digits++;
            else if (c == '.') dots++;
            else return null;
        }
        if (dots > 1 || digits == 0) return null;
        BigDecimal v = new BigDecimal(t);
        return neg ? v.negate() : v;
    }

    private static int testNumval(String s) {
        return numvalOrNull(s) == null ? 1 : 0;
    }

    private static BigDecimal numval(String s) {
        BigDecimal v = numvalOrNull(s);
        return v == null ? BigDecimal.ZERO : v;
    }

    private static String fmtSqlcode(int code) {
        int digits = Math.abs(code) % 10000;
        String s = (code < 0 ? "-" : "") + digits;
        return " ".repeat(Math.max(0, 5 - s.length())) + s;
    }

    private String sqlerrmField() {
        String m = sqlerrm == null ? "" : sqlerrm;
        if (m.length() > 70) m = m.substring(0, 70);
        int l = m.length();
        return "" + (char) ((l >> 8) & 0xff) + (char) (l & 0xff) + pad(m, 70);
    }

    private void setSqlError(SQLException e) {
        int c = e.getErrorCode();
        if (c == 0) c = -1;
        if (c > 0) c = -c;
        sqlcode = c;
        sqlerrm = e.getMessage() == null ? "" : e.getMessage();
    }

    // 88-levels on TTUP-CHANGE-ACTION
    private boolean ttupNotFetched() { return action == '\0' || action == ' '; }
    private boolean ttupInvalidKeys() { return action == 'K'; }
    private boolean ttupNotFound() { return action == 'X'; }
    private boolean ttupShow() { return action == 'S'; }
    private boolean ttupCreateNew() { return action == 'R'; }
    private boolean ttupDeleteInProgress() { return action == '9' || action == '8' || action == '7' || action == '6'; }
    private boolean ttupConfirmDelete() { return action == '9'; }
    private boolean ttupDeleteDone() { return action == '7'; }
    private boolean ttupDeleteFailed() { return action == '6'; }
    private boolean ttupChangesMade() { return action == 'E' || action == 'N' || action == 'L' || action == 'F'; }
    private boolean ttupChangesNotOk() { return action == 'E'; }
    private boolean ttupOkNotConfirmed() { return action == 'N'; }
    private boolean ttupChangesFailed() { return action == 'L' || action == 'F'; }
    private boolean ttupLockError() { return action == 'L'; }
    private boolean ttupButFailed() { return action == 'F'; }
    private boolean ttupOkayedDone() { return action == 'C'; }
    private boolean ttupBackedOut() { return action == 'B'; }

    // CDEMO 88 / fields
    private boolean pgmEnter() { return cd.bytes()[33] == (byte) '0'; }
    private boolean pgmReenter() { return cd.bytes()[33] == (byte) '1'; }
    private String fromTranid() { return cd.getAlpha(0, 4); }
    private String fromProgram() { return cd.getAlpha(4, 8); }

    // CCARD-AID
    private boolean aidEnter() { return ccAid.equals("ENTER"); }
    private boolean aidPf(int n) { return ccAid.equals(String.format("PFK%02d", n)); }

    // return-msg 88s
    private boolean retMsgOff() { return isSpaces(returnMsg); }
    private boolean retIs(String lit) { return returnMsg.equals(pad(lit, 75)); }
    private void setRet(String lit) { returnMsg = pad(lit, 75); }
    private void setInfo(String lit) { infoMsg = pad(lit, 40); }
    private boolean noInfoMessage() { return isSpaces(infoMsg) || isLow(infoMsg); }

    private boolean inputError() { return inputFlag == '1'; }

    private boolean tranValid() { return tranFlag == '\0'; }
    private boolean tranNotOk() { return tranFlag == '0'; }
    private boolean tranBlank() { return tranFlag == 'B'; }
    private boolean descNotOk() { return descFlags == '0'; }
    private boolean descBlank() { return descFlags == 'B'; }
    private boolean oldTypeBlank() { return isLow(oldType) || isSpaces(oldType); }

    private void put(String name, String v) { o.put(name, v); }

    // ---------------------------------------------------------------- entry
    @Override
    public void handle(CicsContext cics) {
        this.cics = cics;
        try {
            mainLine();
        } catch (TaskEnd e) {
            // task abended
        }
    }

    // COBOL: 0000-MAIN
    private void mainLine() {
        cd = new CobRecord(CD_LEN);
        action = '\0';
        oldType = low(2);
        oldDesc = low(50);
        newType = low(2);
        newDesc = low(50);
        abendCode = pad("", 4);
        abendCulprit = pad("", 8);
        abendReason = pad("", 50);
        abendMsg = pad("", 72);
        dispSqlcode = pad("", 5);
        trtypcdi = pad("", 2);
        trtydsci = pad("", 50);
        dclTrType = pad("", 2);
        dclDescText = pad("", 50);
        dclDescLen = 0;
        sqlcode = 0;
        sqlerrm = "";

        // INITIALIZE CC-WORK-AREA WS-MISC-STORAGE WS-COMMAREA
        ccAid = pad("", 5);
        ccNextProg = pad("", 8);
        ccNextMapset = pad("", 7);
        ccNextMap = pad("", 7);
        ccErrorMsg = pad("", 75);
        initMiscStorage();

        returnMsg = pad("", 75);

        int eibcalen = cics.eibcalen();
        if (eibcalen == 0
                || (pad(fromProgram(), 8).equals(LIT_ADMINPGM) && !pgmReenter())
                || (pad(fromProgram(), 8).equals(LIT_LISTTPGM) && !pgmReenter())) {
            initCardDemoCommarea();
            action = ' ';
            oldType = pad("", 2);
            oldDesc = pad("", 50);
            newType = pad("", 2);
            newDesc = pad("", 50);
            cd.bytes()[33] = (byte) '0';           // CDEMO-PGM-ENTER
            action = '\0';                          // TTUP-DETAILS-NOT-FETCHED
        } else {
            byte[] ca = cics.commarea();
            if (ca == null) ca = new byte[0];
            byte[] cdb = cd.bytes();
            int n1 = Math.min(CD_LEN, ca.length);
            System.arraycopy(ca, 0, cdb, 0, n1);
            byte[] pg = new byte[PG_LEN];
            if (ca.length > CD_LEN) {
                System.arraycopy(ca, CD_LEN, pg, 0, Math.min(PG_LEN, ca.length - CD_LEN));
            }
            action = (char) (pg[0] & 0xff);
            oldType = new String(pg, 1, 2, StandardCharsets.ISO_8859_1);
            oldDesc = new String(pg, 3, 50, StandardCharsets.ISO_8859_1);
            newType = new String(pg, 53, 2, StandardCharsets.ISO_8859_1);
            newDesc = new String(pg, 55, 50, StandardCharsets.ISO_8859_1);
        }

        yyyyStorePfkey();

        pfkFlag = '1';
        p0001CheckPfkeys();

        // simulate initial entry
        if ((aidPf(12) && (ttupShow() || ttupCreateNew() || ttupNotFound()))
                || ttupOkayedDone()
                || ttupChangesFailed()
                || (ttupBackedOut() && (isLow(oldType + oldDesc) || isSpaces(oldType + oldDesc)))
                || ttupDeleteDone()
                || ttupDeleteFailed()) {
            cd.bytes()[33] = (byte) '0';
            action = '\0';
        }

        if (aidPf(3)) {
            if (isLow(fromTranid()) || isSpaces(fromTranid())) {
                cd.putAlpha(12, 4, LIT_ADMINTRANID);
            } else {
                cd.putAlpha(12, 4, fromTranid());
            }
            if (isLow(fromProgram()) || isSpaces(fromProgram())) {
                cd.putAlpha(16, 8, LIT_ADMINPGM);
            } else {
                cd.putAlpha(16, 8, fromProgram());
            }
            cd.putAlpha(0, 4, LIT_THISTRANID);
            cd.putAlpha(4, 8, LIT_THISPGM);
            cd.putAlpha(32, 1, "A");
            cd.bytes()[33] = (byte) '0';
            cd.putAlpha(153, 7, LIT_THISMAPSET);
            cd.putAlpha(146, 7, LIT_THISMAP);

            syncpoint();
            cics.xctl(trim(cd.getAlpha(16, 8)), cd.copyOut());
            return;
        } else if ((!pgmReenter() && pad(fromProgram(), 8).equals(LIT_ADMINPGM))
                || (!pgmReenter() && pad(fromProgram(), 8).equals(LIT_LISTTPGM))
                || (pgmEnter() && ttupNotFetched())) {
            action = ' ';
            oldType = pad("", 2);
            oldDesc = pad("", 50);
            newType = pad("", 2);
            newDesc = pad("", 50);
            initMiscStorage();
            cd.putAlpha(118, 11, "00000000000");
            p3000SendMap();
            cd.bytes()[33] = (byte) '1';
            action = '\0';
            commonReturn();
        } else if (aidPf(4) && ttupConfirmDelete()) {
            action = '8';
            p9800DeleteProcessing();
            p3000SendMap();
            commonReturn();
        } else if (aidPf(4) && ttupShow()) {
            action = '9';
            p3000SendMap();
            commonReturn();
        } else if (aidPf(5) && ttupNotFound()) {
            action = 'R';
            p3000SendMap();
            commonReturn();
        } else if (aidPf(5) && ttupOkNotConfirmed()) {
            p9600WriteProcessing();
            p3000SendMap();
            commonReturn();
        } else if (aidPf(12) && (ttupOkNotConfirmed() || ttupConfirmDelete() || ttupShow())) {
            foundFlag = '1';
            p2000DecideAction();
            p3000SendMap();
            commonReturn();
        } else if (retIs(R_INVALID_KEY_PRESSED)) {
            p3000SendMap();
            commonReturn();
        } else {
            p1000ProcessInputs();
            p2000DecideAction();
            p3000SendMap();
            commonReturn();
        }
    }

    private void initMiscStorage() {
        returnMsg = pad("", 75);
        infoMsg = pad("", 40);
        stringOut = pad("", 40);
        inputFlag = ' ';
        pfkFlag = ' ';
        dataChangedFlag = ' ';
        tranFlag = ' ';
        descFlags = ' ';
        alnumFlag = ' ';
        foundFlag = ' ';
        editVarName = pad("", 25);
        alphanumOnly = pad("", 256);
        alphanumLen = 0;
        dispSqlcode = pad("", 5);
    }

    private void initCardDemoCommarea() {
        cd.fill((byte) ' ');
        cd.putAlpha(33, 1, "0");
        cd.putAlpha(34, 9, "000000000");
        cd.putAlpha(118, 11, "00000000000");
        cd.putAlpha(130, 16, "0000000000000000");
    }

    // COBOL: COMMON-RETURN
    private void commonReturn() {
        ccErrorMsg = returnMsg;
        byte[] wc = new byte[2000];
        java.util.Arrays.fill(wc, (byte) ' ');
        System.arraycopy(cd.copyOut(), 0, wc, 0, CD_LEN);
        byte[] pg = new byte[PG_LEN];
        pg[0] = (byte) action;
        byte[] t;
        t = pad(oldType, 2).getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(t, 0, pg, 1, 2);
        t = pad(oldDesc, 50).getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(t, 0, pg, 3, 50);
        t = pad(newType, 2).getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(t, 0, pg, 53, 2);
        t = pad(newDesc, 50).getBytes(StandardCharsets.ISO_8859_1);
        System.arraycopy(t, 0, pg, 55, 50);
        System.arraycopy(pg, 0, wc, CD_LEN, PG_LEN);
        cics.returnTo(LIT_THISTRANID, wc);
    }

    private void syncpoint() {
        cics.syncpoint(false);
        try {
            java.sql.Connection c = Db.connection();
            if (c != null && !c.getAutoCommit()) c.commit();
        } catch (SQLException e) {
            // ignore
        }
    }

    // COBOL: 0001-CHECK-PFKEYS
    private void p0001CheckPfkeys() {
        if (aidPf(3)
                || (aidEnter() && !ttupConfirmDelete())
                || (aidPf(4) && (ttupShow() || ttupConfirmDelete()))
                || (aidPf(5) && (ttupOkNotConfirmed() || ttupNotFound() || ttupDeleteInProgress()))
                || (aidPf(12) && (ttupOkNotConfirmed() || ttupShow() || ttupNotFound()
                        || ttupConfirmDelete() || ttupCreateNew()))) {
            pfkFlag = '0';
        } else {
            pfkFlag = '1';
            if (retMsgOff()) {
                setRet(R_INVALID_KEY_PRESSED);
            }
        }
    }

    // COBOL: 1000-PROCESS-INPUTS
    private void p1000ProcessInputs() {
        p1100ReceiveMap();
        p1150StoreMapInNew();
        p1200EditMapInputs();
        ccErrorMsg = returnMsg;
        ccNextProg = pad(LIT_THISPGM, 8);
        ccNextMapset = pad(LIT_THISMAPSET, 7);
        ccNextMap = pad(LIT_THISMAP, 7);
    }

    // COBOL: 1100-RECEIVE-MAP
    private void p1100ReceiveMap() {
        Map<String, String> m = null;
        try {
            m = cics.receiveMap(LIT_THISMAP, LIT_THISMAPSET);
        } catch (RuntimeException e) {
            m = null;
        }
        if (m == null) m = new LinkedHashMap<>();
        String a = m.get("TRTYPCD");
        String b = m.get("TRTYDSC");
        trtypcdi = pad(a, 2);
        trtydsci = pad(b, 50);
    }

    // COBOL: 1150-STORE-MAP-IN-NEW
    private void p1150StoreMapInNew() {
        if (ttupNotFound() && !aidPf(5) && eq(trim(trtypcdi), newType)) {
            return;
        }
        newType = pad("", 2);
        newDesc = pad("", 50);
        if (eq(trtypcdi, "*") || isSpaces(trtypcdi)) {
            newType = low(2);
        } else {
            newType = pad(trim(trtypcdi), 2);
        }
        if (eq(trtydsci, "*") || isSpaces(trtydsci)) {
            newDesc = low(50);
        } else {
            newDesc = pad(trim(trtydsci), 50);
        }
    }

    // COBOL: 1200-EDIT-MAP-INPUTS
    private void p1200EditMapInputs() {
        inputFlag = '0';

        if (ttupNotFound() && eq(trim(trtypcdi), newType)) {
            if (aidPf(5)) {
                // CONTINUE
            } else {
                action = '\0';
            }
            tranFlag = '\0';
            return;
        }

        if (ttupCreateNew() || ttupOkNotConfirmed()) {
            // CONTINUE
        } else {
            p1210EditTrantype();

            if (tranBlank()) {
                if (retMsgOff()) {
                    setRet(R_NO_SEARCH);
                }
                action = '\0';
                return;
            }
            if (tranNotOk()) {
                action = 'K';
                action = '\0';
                return;
            }
            if (ttupNotFetched()) {
                return;
            }
        }

        tranFlag = '\0';

        p1205CompareOldNew();

        if (dataChangedFlag == '0' || ttupOkNotConfirmed() || ttupOkayedDone()) {
            descFlags = '\0';
            return;
        }

        action = 'E';

        editVarName = pad("Transaction Desc", 25);
        alphanumOnly = pad(newDesc, 256);
        alphanumLen = 50;
        p1230EditAlphanumReqd();
        descFlags = alnumFlag;

        if (inputError()) {
            // CONTINUE
        } else {
            action = 'N';
        }
    }

    // COBOL: 1205-COMPARE-OLD-NEW
    private void p1205CompareOldNew() {
        dataChangedFlag = '0';

        if (eq(upper(newType), upper(oldType))
                && eq(upper(trim(newDesc)), upper(trim(oldDesc)))
                && trimLen(newDesc) == trimLen(oldDesc)) {
            if (retMsgOff()) {
                setRet(R_NO_CHANGES);
            }
        } else {
            if (retMsgOff()) {
                dataChangedFlag = '1';
            }
        }
    }

    // COBOL: 1210-EDIT-TRANTYPE
    private void p1210EditTrantype() {
        tranFlag = '0';

        editVarName = pad("Tran Type code", 25);
        alphanumOnly = pad(newType, 256);
        alphanumLen = 2;
        p1245EditNumReqd();
        tranFlag = alnumFlag;

        if (tranValid()) {
            BigDecimal v = numval(newType);
            long n = v.abs().toBigInteger().mod(java.math.BigInteger.valueOf(100)).longValue();
            String a2 = String.format("%02d", n);
            a2 = a2.replace(' ', '0');
            newType = pad(a2, 2);
        }
    }

    // COBOL: 1230-EDIT-ALPHANUM-REQD
    private void p1230EditAlphanumReqd() {
        alnumFlag = '0';

        String t = alphanumOnly.substring(0, alphanumLen);
        if (isLow(t) || isSpaces(t) || trimLen(t) == 0) {
            inputFlag = '1';
            alnumFlag = 'B';
            if (retMsgOff()) {
                returnMsg = stringInto(returnMsg, trim(editVarName), " must be supplied.");
            }
            return;
        }

        StringBuilder sb = new StringBuilder(t);
        for (int i = 0; i < sb.length(); i++) {
            char c = sb.charAt(i);
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')) {
                sb.setCharAt(i, ' ');
            }
        }
        alphanumOnly = sb + alphanumOnly.substring(alphanumLen);

        if (trimLen(sb.toString()) == 0) {
            // CONTINUE
        } else {
            inputFlag = '1';
            alnumFlag = '0';
            if (retMsgOff()) {
                returnMsg = stringInto(returnMsg, trim(editVarName), " can have numbers or alphabets only.");
            }
            return;
        }

        alnumFlag = '\0';
    }

    // COBOL: 1245-EDIT-NUM-REQD
    private void p1245EditNumReqd() {
        alnumFlag = '0';

        String t = alphanumOnly.substring(0, alphanumLen);
        if (isLow(t) || isSpaces(t) || trimLen(t) == 0) {
            inputFlag = '1';
            alnumFlag = 'B';
            if (retMsgOff()) {
                returnMsg = stringInto(returnMsg, trim(editVarName), " must be supplied.");
            }
            return;
        }

        if (testNumval(t) == 0) {
            // CONTINUE
        } else {
            inputFlag = '1';
            alnumFlag = '0';
            if (retMsgOff()) {
                returnMsg = stringInto(returnMsg, trim(editVarName), " must be numeric.");
            }
            return;
        }

        if (numval(t).signum() == 0) {
            inputFlag = '1';
            alnumFlag = '0';
            if (retMsgOff()) {
                returnMsg = stringInto(returnMsg, trim(editVarName), " must not be zero.");
            }
            return;
        }

        alnumFlag = '\0';
    }

    // COBOL: 2000-DECIDE-ACTION
    private void p2000DecideAction() {
        if (ttupNotFetched() || aidPf(12)) {
            if (tranValid()) {
                returnMsg = pad("", 75);
                p9000ReadTrantype();
                if (foundFlag == '1') {
                    action = 'S';
                } else {
                    action = 'X';
                }
            } else {
                if (ttupConfirmDelete()) {
                    setRet(R_DELETE_CANCELLED);
                    action = '\0';
                } else if (ttupOkNotConfirmed()) {
                    setRet(R_UPDATE_CANCELLED);
                    action = 'B';
                } else {
                    action = '\0';
                }
            }
        } else if (ttupConfirmDelete() && aidPf(12)) {
            action = '9';
        } else if (ttupShow()) {
            if (inputError() || retIs(R_NO_CHANGES) || retIs(R_INVALID_KEY)) {
                // CONTINUE
            } else {
                action = 'N';
            }
        } else if (ttupChangesNotOk()) {
            // CONTINUE
        } else if (ttupBackedOut()) {
            action = 'E';
        } else if (ttupInvalidKeys()) {
            // CONTINUE
        } else if (aidPf(5) && ttupNotFound()) {
            action = 'R';
        } else if (ttupOkNotConfirmed()) {
            // CONTINUE
        } else if (ttupOkayedDone()) {
            action = 'S';
            if (isLow(fromTranid()) || isSpaces(fromTranid())) {
                cd.putAlpha(118, 11, "00000000000");
                cd.putAlpha(130, 16, "0000000000000000");
                cd.putAlpha(129, 1, "\0");
            }
        } else {
            abendCulprit = pad(LIT_THISPGM, 8);
            abendCode = pad("0001", 4);
            abendReason = pad("", 50);
            abendMsg = pad("UNEXPECTED DATA SCENARIO", 72);
            abendRoutine();
        }
    }

    // COBOL: 3000-SEND-MAP
    private void p3000SendMap() {
        p3100ScreenInit();
        p3200SetupScreenVars();
        p3250SetupInfomsg();
        p3300SetupScreenAttrs();
        p3390SetupInfomsgAttrs();
        p3391SetupPfkeyAttrs();
        p3400SendScreen();
    }

    // COBOL: 3100-SCREEN-INIT
    private void p3100ScreenInit() {
        o.clear();
        attrA.clear();
        attrC.clear();
        curL.clear();

        LocalDateTime now = LocalDateTime.now();

        put("TITLE01", TITLE01);
        put("TITLE02", TITLE02);
        put("TRNNAME", pad(LIT_THISTRANID, 4));
        put("PGMNAME", pad(LIT_THISPGM, 8));

        put("CURDATE", String.format("%02d/%02d/%02d", now.getMonthValue(), now.getDayOfMonth(), now.getYear() % 100));
        put("CURTIME", String.format("%02d:%02d:%02d", now.getHour(), now.getMinute(), now.getSecond()));
    }

    // COBOL: 3200-SETUP-SCREEN-VARS
    private void p3200SetupScreenVars() {
        if (pgmEnter()) {
            return;
        }
        if (ttupNotFetched()) {
            p3201ShowInitialValues();
        } else if (ttupShow() || ttupConfirmDelete() || ttupDeleteFailed() || ttupDeleteDone() || ttupBackedOut()) {
            newType = pad("", 2);
            newDesc = pad("", 50);
            p3202ShowOriginalValues();
        } else if (ttupChangesMade() || ttupChangesNotOk() || ttupNotFound() || ttupInvalidKeys()
                || ttupCreateNew() || ttupOkayedDone()) {
            p3203ShowUpdatedValues();
        } else {
            newType = pad("", 2);
            newDesc = pad("", 50);
            p3202ShowOriginalValues();
        }
    }

    // COBOL: 3201-SHOW-INITIAL-VALUES
    private void p3201ShowInitialValues() {
        o.remove("TRTYPCD");
    }

    // COBOL: 3202-SHOW-ORIGINAL-VALUES
    private void p3202ShowOriginalValues() {
        descFlags = '\0';
        put("TRTYPCD", pad(oldType, 2));
        put("TRTYDSC", pad(oldDesc, 50));
    }

    // COBOL: 3203-SHOW-UPDATED-VALUES
    private void p3203ShowUpdatedValues() {
        put("TRTYPCD", pad(newType, 2));
        put("TRTYDSC", pad(newDesc, 50));
    }

    // COBOL: 3250-SETUP-INFOMSG
    private void p3250SetupInfomsg() {
        if (pgmEnter()) {
            setInfo(M_PROMPT_SEARCH);
        } else if (ttupNotFetched() || ttupInvalidKeys()) {
            setInfo(M_PROMPT_SEARCH);
        } else if (ttupNotFound()) {
            setInfo(M_PROMPT_CREATE);
        } else if (ttupShow() || (ttupBackedOut() && (isLow(oldType) || isSpaces(oldType)))) {
            setInfo(M_PROMPT_SEARCH);
        } else if (ttupBackedOut() || ttupChangesNotOk()) {
            setInfo(M_PROMPT_CHANGES);
        } else if (ttupConfirmDelete()) {
            setInfo(M_PROMPT_DELETE);
        } else if (ttupDeleteFailed()) {
            setInfo(M_FAILURE);
        } else if (ttupDeleteDone()) {
            setInfo(M_DELETE_OK);
        } else if (ttupCreateNew()) {
            setInfo(M_PROMPT_NEWDATA);
        } else if (ttupOkNotConfirmed()) {
            setInfo(M_PROMPT_CONFIRM);
        } else if (ttupOkayedDone()) {
            setInfo(M_UPDATE_OK);
        } else if (ttupLockError()) {
            setInfo(M_FAILURE);
        } else if (ttupButFailed()) {
            setInfo(M_FAILURE);
        } else if (noInfoMessage()) {
            setInfo(M_PROMPT_SEARCH);
        }

        int len = trimLen(infoMsg);
        int mid = (40 - len) / 2 + 1;
        if (len > 0) {
            stringOut = stringOut.substring(0, mid - 1) + infoMsg.substring(0, len)
                    + stringOut.substring(mid - 1 + len);
        }

        put("INFOMSG", pad(stringOut, 45));
        put("ERRMSG", pad(returnMsg, 78));
    }

    // COBOL: 3300-SETUP-SCREEN-ATTRS
    private void p3300SetupScreenAttrs() {
        p3310ProtectAllAttrs();

        if (ttupNotFetched() || ttupInvalidKeys() || ttupNotFound()
                || (ttupBackedOut() && oldTypeBlank())) {
            attrA.put("TRTYPCD", DFHBMFSE);
        } else if (ttupShow() || ttupChangesNotOk() || ttupCreateNew() || ttupBackedOut()) {
            p3320UnprotectFewAttrs();
        } else if (ttupOkNotConfirmed() || ttupOkayedDone() || ttupDeleteInProgress()) {
            // CONTINUE
        } else {
            attrA.put("TRTYPCD", DFHBMFSE);
        }

        if (ttupNotFetched() || ttupNotFound() || ttupInvalidKeys() || tranNotOk() || tranBlank()
                || ttupOkayedDone() || (ttupBackedOut() && oldTypeBlank())) {
            curL.put("TRTYPCD", -1);
        } else if (ttupCreateNew() || retIs(R_NO_CHANGES) || descNotOk() || descBlank()
                || ttupChangesMade() || ttupBackedOut() || ttupShow()) {
            curL.put("TRTYDSC", -1);
        } else {
            curL.put("TRTYPCD", -1);
        }

        if (tranNotOk() || ttupDeleteFailed()) {
            attrC.put("TRTYPCD", DFHRED);
        }

        if (tranBlank() && pgmReenter()) {
            put("TRTYPCD", pad("*", 2));
            attrC.put("TRTYPCD", DFHRED);
        }

        if (ttupNotFetched() || ttupNotFound() || ttupInvalidKeys() || tranBlank() || tranNotOk()) {
            return;
        }

        // COPY CSSETATY (DESCRIPTION / TRTYDSC)
        if ((descNotOk() || descBlank()) && pgmReenter()) {
            attrC.put("TRTYDSC", DFHRED);
            if (descBlank()) {
                put("TRTYDSC", pad("*", 50));
            }
        }
    }

    // COBOL: 3310-PROTECT-ALL-ATTRS
    private void p3310ProtectAllAttrs() {
        attrA.put("TRTYPCD", DFHBMPRF);
        attrA.put("TRTYDSC", DFHBMPRF);
        attrA.put("INFOMSG", DFHBMPRF);
    }

    // COBOL: 3320-UNPROTECT-FEW-ATTRS
    private void p3320UnprotectFewAttrs() {
        attrA.put("TRTYDSC", DFHBMFSE);
        attrA.put("INFOMSG", DFHBMPRF);
    }

    // COBOL: 3390-SETUP-INFOMSG-ATTRS
    private void p3390SetupInfomsgAttrs() {
        if (noInfoMessage()) {
            attrA.put("INFOMSG", DFHBMDAR);
        } else {
            attrA.put("INFOMSG", DFHBMASB);
        }
    }

    // COBOL: 3391-SETUP-PFKEY-ATTRS
    private void p3391SetupPfkeyAttrs() {
        if (ttupConfirmDelete()) {
            attrA.put("FKEYS", DFHBMDAR);
        } else {
            attrA.put("FKEYS", DFHBMASB);
        }
        if (ttupShow() || ttupConfirmDelete()) {
            attrA.put("FKEY04", DFHBMASB);
        }
        if (ttupOkNotConfirmed() || ttupNotFound()) {
            attrA.put("FKEY05", DFHBMASB);
        }
        if (ttupOkNotConfirmed() || ttupShow() || ttupNotFound() || ttupConfirmDelete() || ttupCreateNew()) {
            attrA.put("FKEY12", DFHBMASB);
        }
    }

    // COBOL: 3400-SEND-SCREEN
    private void p3400SendScreen() {
        ccNextMapset = pad(LIT_THISMAPSET, 7);
        ccNextMap = pad(LIT_THISMAP, 7);

        Map<String, String> fields = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : o.entrySet()) {
            String v = e.getValue();
            fields.put(e.getKey(), isLow(v) ? "" : v);
        }
        for (Map.Entry<String, Character> e : attrA.entrySet()) {
            fields.put(e.getKey() + ".A", String.valueOf(e.getValue()));
        }
        for (Map.Entry<String, Character> e : attrC.entrySet()) {
            fields.put(e.getKey() + ".C", String.valueOf(e.getValue()));
        }
        for (Map.Entry<String, Integer> e : curL.entrySet()) {
            fields.put(e.getKey() + ".L", String.valueOf(e.getValue()));
        }
        cics.sendMap(ccNextMap.trim(), ccNextMapset.trim(), fields, true);
    }

    // COBOL: 9000-READ-TRANTYPE
    private void p9000ReadTrantype() {
        oldType = pad("", 2);
        oldDesc = pad("", 50);

        infoMsg = pad("", 40);

        p9100GetTransactionType();

        if (tranNotOk()) {
            return;
        }

        p9500StoreFetchedData();
    }

    // COBOL: 9100-GET-TRANSACTION-TYPE
    private void p9100GetTransactionType() {
        dclTrType = pad(newType, 2);

        sqlcode = 0;
        sqlerrm = "";
        try (PreparedStatement ps = Db.connection().prepareStatement(
                "SELECT TR_TYPE, TR_DESCRIPTION FROM CARDDEMO.TRANSACTION_TYPE WHERE TR_TYPE = ?")) {
            ps.setString(1, dclTrType);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String t = rs.getString(1);
                    dclTrType = pad(t, 2);
                    String d = rs.getString(2);
                    if (d == null) d = "";
                    if (d.length() > 50) d = d.substring(0, 50);
                    dclDescText = pad(d, 50);
                    dclDescLen = d.length();
                    sqlcode = 0;
                } else {
                    sqlcode = 100;
                }
            }
        } catch (SQLException e) {
            setSqlError(e);
        }

        dispSqlcode = fmtSqlcode(sqlcode);

        if (sqlcode == 0) {
            foundFlag = '1';
        } else if (sqlcode == 100) {
            inputFlag = '1';
            tranFlag = '0';
            if (retMsgOff()) {
                setRet(R_RECORD_NOT_FOUND);
            }
        } else if (sqlcode < 0) {
            inputFlag = '1';
            tranFlag = '0';
            if (retMsgOff()) {
                returnMsg = stringInto(returnMsg,
                        "Error accessing:", " TRANSACTION_TYPE table. SQLCODE:", dispSqlcode, ":", sqlerrmField());
            }
        }
    }

    // COBOL: 9500-STORE-FETCHED-DATA
    private void p9500StoreFetchedData() {
        oldType = pad("", 2);
        oldDesc = pad("", 50);
        oldType = pad(dclTrType, 2);
        if (dclDescLen > 0) {
            oldDesc = pad(dclDescText.substring(0, Math.min(dclDescLen, 50)), 50);
        } else {
            oldDesc = pad("", 50);
        }
    }

    // COBOL: 9600-WRITE-PROCESSING
    private void p9600WriteProcessing() {
        dclTrType = pad(newType, 2);
        dclDescText = pad(trim(newDesc), 50);
        dclDescLen = 50;

        sqlcode = 0;
        sqlerrm = "";
        try (PreparedStatement ps = Db.connection().prepareStatement(
                "UPDATE CARDDEMO.TRANSACTION_TYPE SET TR_DESCRIPTION = ? WHERE TR_TYPE = ?")) {
            ps.setString(1, dclDescText.substring(0, Math.min(dclDescLen, 50)));
            ps.setString(2, dclTrType);
            int n = ps.executeUpdate();
            sqlcode = n == 0 ? 100 : 0;
        } catch (SQLException e) {
            setSqlError(e);
        }

        dispSqlcode = fmtSqlcode(sqlcode);

        if (sqlcode == 0) {
            syncpoint();
        } else if (sqlcode == 100) {
            p9700InsertRecord();
        } else if (sqlcode == -911) {
            inputFlag = '1';
            if (retMsgOff()) {
                setRet(R_COULD_NOT_LOCK);
            }
        } else if (sqlcode < 0) {
            setRet(R_UPDATE_FAILED);
            returnMsg = stringInto(returnMsg,
                    "Error updating:", " TRANSACTION_TYPE Table. SQLCODE:", dispSqlcode, ":", sqlerrmField());
        }

        if (retIs(R_COULD_NOT_LOCK)) {
            action = 'L';
        } else if (retIs(R_UPDATE_FAILED)) {
            action = 'F';
        } else if (retIs(R_DATA_CHANGED)) {
            action = 'S';
        } else {
            action = 'C';
        }
    }

    // COBOL: 9700-INSERT-RECORD
    private void p9700InsertRecord() {
        sqlcode = 0;
        sqlerrm = "";
        try (PreparedStatement ps = Db.connection().prepareStatement(
                "INSERT INTO CARDDEMO.TRANSACTION_TYPE (TR_TYPE, TR_DESCRIPTION) VALUES (?, ?)")) {
            ps.setString(1, dclTrType);
            ps.setString(2, dclDescText.substring(0, Math.min(dclDescLen, 50)));
            ps.executeUpdate();
            sqlcode = 0;
        } catch (SQLException e) {
            setSqlError(e);
        }

        if (sqlcode == 0) {
            syncpoint();
        } else {
            setRet(R_UPDATE_FAILED);
            returnMsg = stringInto(returnMsg,
                    "Error inserting record into:", " TRANSACTION_TYPE Table. SQLCODE:", dispSqlcode, ":",
                    sqlerrmField());
        }
    }

    // COBOL: 9800-DELETE-PROCESSING
    private void p9800DeleteProcessing() {
        dclTrType = pad(oldType, 2);

        sqlcode = 0;
        sqlerrm = "";
        try (PreparedStatement ps = Db.connection().prepareStatement(
                "DELETE FROM CARDDEMO.TRANSACTION_TYPE WHERE TR_TYPE = ?")) {
            ps.setString(1, dclTrType);
            int n = ps.executeUpdate();
            sqlcode = n == 0 ? 100 : 0;
        } catch (SQLException e) {
            setSqlError(e);
        }

        dispSqlcode = fmtSqlcode(sqlcode);

        if (sqlcode == 0) {
            action = '7';
            syncpoint();
        } else if (sqlcode == -532) {
            setRet(R_DELETE_FAILED);
            returnMsg = stringInto(returnMsg,
                    "Please delete associated child records first:", "SQLCODE :", dispSqlcode, ":",
                    sqlerrmField(), sqlerrmField());
        } else {
            setRet(R_DELETE_FAILED);
            action = '6';
            returnMsg = stringInto(returnMsg,
                    "Delete failed with message:", "SQLCODE :", dispSqlcode, ":", sqlerrmField());
        }
    }

    // COBOL: YYYY-STORE-PFKEY
    private void yyyyStorePfkey() {
        String a = cics.eibaid();
        if (a == null) a = "";
        a = a.trim().toUpperCase(Locale.ROOT);
        if (a.equals("ENTER")) {
            ccAid = "ENTER";
        } else if (a.equals("CLEAR")) {
            ccAid = "CLEAR";
        } else if (a.equals("PA1")) {
            ccAid = "PA1  ";
        } else if (a.equals("PA2")) {
            ccAid = "PA2  ";
        } else {
            String num = null;
            if (a.startsWith("PFK")) num = a.substring(3);
            else if (a.startsWith("PF")) num = a.substring(2);
            if (num != null && !num.isEmpty() && num.chars().allMatch(Character::isDigit)) {
                int n = Integer.parseInt(num);
                if (n >= 1 && n <= 24) {
                    if (n > 12) n -= 12;
                    ccAid = String.format("PFK%02d", n);
                }
            }
        }
    }

    // COBOL: ABEND-ROUTINE
    private void abendRoutine() {
        if (isLow(abendMsg)) {
            abendMsg = pad("UNEXPECTED ABEND OCCURRED.", 72);
        }
        abendCulprit = pad(LIT_THISPGM, 8);
        abendCode = pad("9999", 4);

        cics.sendText(abendCode + abendCulprit + abendReason + abendMsg);
        cics.abend(abendCode);
        throw new TaskEnd();
    }
}
