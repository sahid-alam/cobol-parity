package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Cousr03c implements CobolProgram {

    // CARDDEMO-COMMAREA offsets (COCOM01Y + CDEMO-CU03-INFO)
    private static final int CA_LEN = 194;
    private static final int O_FROM_TRANID = 0;
    private static final int O_FROM_PROGRAM = 4;
    private static final int O_TO_TRANID = 12;
    private static final int O_TO_PROGRAM = 16;
    private static final int O_PGM_CONTEXT = 33;
    private static final int O_CU03_USR_SELECTED = 186;

    private static final String WS_PGMNAME = "COUSR03C";
    private static final String WS_TRANID = "CU03";
    private static final String WS_USRSEC_FILE = "USRSEC";

    private static final String TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String TITLE02 = "              CardDemo                  ";
    private static final String MSG_INVALID_KEY = "Invalid key pressed. Please see below...         ";

    private static final String DFHNEUTR = "7";
    private static final String DFHGREEN = "4";

    private CicsContext cics;
    private CobRecord commarea;
    private CobRecord secUser; // SEC-USER-DATA (80 bytes)

    private String wsMessage;
    private boolean errFlg;
    private boolean xctlDone;
    private int wsRespCd;
    private int wsReasCd;

    // COUSR3AI / COUSR3AO shared data fields
    private String usridin;
    private String fname;
    private String lname;
    private String usrtype;
    private String errmsg;
    private String errmsgc;
    private String trnname;
    private String title01;
    private String title02;
    private String curdate;
    private String curtime;
    private String pgmname;

    public Cousr03c() {
    }

    private static String fit(String s, int len) {
        if (s == null) {
            s = "";
        }
        if (s.length() >= len) {
            return s.substring(0, len);
        }
        return s + " ".repeat(len - s.length());
    }

    private static String lowValues(int len) {
        return "\0".repeat(len);
    }

    private static boolean spacesOrLow(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != ' ' && c != '\0') {
                return false;
            }
        }
        return true;
    }

    private static boolean allSpaces(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) != ' ') {
                return false;
            }
        }
        return true;
    }

    private static boolean allLow(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) != '\0') {
                return false;
            }
        }
        return true;
    }

    // COBOL: MAIN-PARA
    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        this.commarea = new CobRecord(CA_LEN);
        this.commarea.fill((byte) ' ');
        this.secUser = new CobRecord(80);
        this.secUser.fill((byte) ' ');
        this.wsMessage = fit("", 80);
        this.xctlDone = false;
        this.wsRespCd = 0;
        this.wsReasCd = 0;

        usridin = lowValues(8);
        fname = lowValues(20);
        lname = lowValues(20);
        usrtype = lowValues(1);
        errmsg = lowValues(78);
        errmsgc = "";
        trnname = lowValues(4);
        title01 = lowValues(40);
        title02 = lowValues(40);
        curdate = lowValues(8);
        curtime = lowValues(8);
        pgmname = lowValues(8);

        errFlg = false;
        // SET USR-MODIFIED-NO TO TRUE (no further use)

        wsMessage = fit("", 80);
        errmsg = fit("", 78);

        int eibcalen = cics.eibcalen();
        if (eibcalen == 0) {
            commarea.putAlpha(O_TO_PROGRAM, 8, "COSGN00C");
            returnToPrevScreen();
        } else {
            byte[] in = cics.commarea();
            int n = Math.min(Math.min(eibcalen, CA_LEN), in == null ? 0 : in.length);
            if (n > 0) {
                System.arraycopy(in, 0, commarea.bytes(), 0, n);
            }
            if (!pgmReenter()) {
                commarea.putAlpha(O_PGM_CONTEXT, 1, "1");
                // MOVE LOW-VALUES TO COUSR3AO
                usridin = lowValues(8);
                fname = lowValues(20);
                lname = lowValues(20);
                usrtype = lowValues(1);
                errmsg = lowValues(78);
                errmsgc = "";
                trnname = lowValues(4);
                title01 = lowValues(40);
                title02 = lowValues(40);
                curdate = lowValues(8);
                curtime = lowValues(8);
                pgmname = lowValues(8);
                String sel = commarea.getAlpha(O_CU03_USR_SELECTED, 8);
                if (!allSpaces(sel) && !allLow(sel)) {
                    usridin = fit(sel, 8);
                    processEnterKey();
                }
                sendUsrdelScreen();
            } else {
                receiveUsrdelScreen();
                String aid = cics.eibaid();
                if (aid == null) {
                    aid = "";
                }
                switch (aid) {
                    case "ENTER":
                        processEnterKey();
                        break;
                    case "PF3": {
                        String from = commarea.getAlpha(O_FROM_PROGRAM, 8);
                        if (spacesOrLow(from)) {
                            commarea.putAlpha(O_TO_PROGRAM, 8, "COADM01C");
                        } else {
                            commarea.putAlpha(O_TO_PROGRAM, 8, from);
                        }
                        returnToPrevScreen();
                        break;
                    }
                    case "PF4":
                        clearCurrentScreen();
                        break;
                    case "PF5":
                        deleteUserInfo();
                        break;
                    case "PF12":
                        commarea.putAlpha(O_TO_PROGRAM, 8, "COADM01C");
                        returnToPrevScreen();
                        break;
                    default:
                        errFlg = true;
                        wsMessage = fit(MSG_INVALID_KEY, 80);
                        sendUsrdelScreen();
                        break;
                }
            }
        }

        if (!xctlDone) {
            cics.returnTo(WS_TRANID, commarea.copyOut());
        }
    }

    private boolean pgmReenter() {
        return commarea.getAlpha(O_PGM_CONTEXT, 1).equals("1");
    }

    // COBOL: PROCESS-ENTER-KEY
    private void processEnterKey() {
        if (spacesOrLow(usridin)) {
            errFlg = true;
            wsMessage = fit("User ID can NOT be empty...", 80);
            sendUsrdelScreen();
        }

        if (!errFlg) {
            fname = fit("", 20);
            lname = fit("", 20);
            usrtype = fit("", 1);
            secUser.putAlpha(0, 8, fit(usridin, 8));
            readUserSecFile();
        }

        if (!errFlg) {
            fname = fit(secUser.getAlpha(8, 20), 20);
            lname = fit(secUser.getAlpha(28, 20), 20);
            usrtype = fit(secUser.getAlpha(76, 1), 1);
            sendUsrdelScreen();
        }
    }

    // COBOL: DELETE-USER-INFO
    private void deleteUserInfo() {
        if (spacesOrLow(usridin)) {
            errFlg = true;
            wsMessage = fit("User ID can NOT be empty...", 80);
            sendUsrdelScreen();
        }

        if (!errFlg) {
            secUser.putAlpha(0, 8, fit(usridin, 8));
            readUserSecFile();
            deleteUserSecFile();
        }
    }

    // COBOL: RETURN-TO-PREV-SCREEN
    private void returnToPrevScreen() {
        String to = commarea.getAlpha(O_TO_PROGRAM, 8);
        if (spacesOrLow(to)) {
            commarea.putAlpha(O_TO_PROGRAM, 8, "COSGN00C");
        }
        commarea.putAlpha(O_FROM_TRANID, 4, WS_TRANID);
        commarea.putAlpha(O_FROM_PROGRAM, 8, WS_PGMNAME);
        commarea.putAlpha(O_PGM_CONTEXT, 1, "0");
        String prog = commarea.getAlpha(O_TO_PROGRAM, 8).trim();
        cics.xctl(prog, commarea.copyOut());
        xctlDone = true;
    }

    // COBOL: SEND-USRDEL-SCREEN
    private void sendUsrdelScreen() {
        populateHeaderInfo();
        errmsg = fit(wsMessage, 78);

        Map<String, String> f = new LinkedHashMap<>();
        f.put("TRNNAME", trnname);
        f.put("TITLE01", title01);
        f.put("CURDATE", curdate);
        f.put("PGMNAME", pgmname);
        f.put("TITLE02", title02);
        f.put("CURTIME", curtime);
        f.put("USRIDIN", usridin);
        f.put("FNAME", fname);
        f.put("LNAME", lname);
        f.put("USRTYPE", usrtype);
        f.put("ERRMSG", errmsg);
        f.put("ERRMSGC", errmsgc);
        cics.sendMap("COUSR3A", "COUSR03", f, true);
    }

    // COBOL: RECEIVE-USRDEL-SCREEN
    private void receiveUsrdelScreen() {
        Map<String, String> m;
        try {
            m = cics.receiveMap("COUSR3A", "COUSR03");
        } catch (RuntimeException e) {
            wsRespCd = CicsContext.MAPFAIL;
            return;
        }
        wsRespCd = CicsContext.NORMAL;
        if (m == null) {
            return;
        }
        if (m.get("USRIDIN") != null) {
            usridin = fit(m.get("USRIDIN"), 8);
        }
        if (m.get("FNAME") != null) {
            fname = fit(m.get("FNAME"), 20);
        }
        if (m.get("LNAME") != null) {
            lname = fit(m.get("LNAME"), 20);
        }
        if (m.get("USRTYPE") != null) {
            usrtype = fit(m.get("USRTYPE"), 1);
        }
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo() {
        LocalDateTime now = LocalDateTime.now();
        title01 = fit(TITLE01, 40);
        title02 = fit(TITLE02, 40);
        trnname = fit(WS_TRANID, 4);
        pgmname = fit(WS_PGMNAME, 8);
        curdate = String.format("%02d/%02d/%02d", now.getMonthValue(), now.getDayOfMonth(),
                now.getYear() % 100);
        curtime = String.format("%02d:%02d:%02d", now.getHour(), now.getMinute(), now.getSecond());
    }

    // COBOL: READ-USER-SEC-FILE
    private void readUserSecFile() {
        byte[] key = secUser.get(0, 8);
        byte[] into = new byte[80];
        wsRespCd = cics.read(WS_USRSEC_FILE, key, into, true);
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            secUser.copyFrom(into);
            wsMessage = fit("Press PF5 key to delete this user ...", 80);
            errmsgc = DFHNEUTR;
            sendUsrdelScreen();
        } else if (wsRespCd == CicsContext.NOTFND) {
            errFlg = true;
            wsMessage = fit("User ID NOT found...", 80);
            sendUsrdelScreen();
        } else {
            Display.line("RESP:", Display.binary(wsRespCd, 4, true),
                    "REAS:", Display.binary(wsReasCd, 4, true));
            errFlg = true;
            wsMessage = fit("Unable to lookup User...", 80);
            sendUsrdelScreen();
        }
    }

    // COBOL: DELETE-USER-SEC-FILE
    private void deleteUserSecFile() {
        wsRespCd = cics.delete(WS_USRSEC_FILE, secUser.get(0, 8));
        wsReasCd = 0;
        if (wsRespCd == CicsContext.NORMAL) {
            initializeAllFields();
            wsMessage = fit("", 80);
            errmsgc = DFHGREEN;
            String id = secUser.getAlpha(0, 8);
            int sp = id.indexOf(' ');
            if (sp >= 0) {
                id = id.substring(0, sp);
            }
            wsMessage = fit("User " + id + " has been deleted ...", 80);
            sendUsrdelScreen();
        } else if (wsRespCd == CicsContext.NOTFND) {
            errFlg = true;
            wsMessage = fit("User ID NOT found...", 80);
            sendUsrdelScreen();
        } else {
            Display.line("RESP:", Display.binary(wsRespCd, 4, true),
                    "REAS:", Display.binary(wsReasCd, 4, true));
            errFlg = true;
            wsMessage = fit("Unable to Update User...", 80);
            sendUsrdelScreen();
        }
    }

    // COBOL: CLEAR-CURRENT-SCREEN
    private void clearCurrentScreen() {
        initializeAllFields();
        sendUsrdelScreen();
    }

    // COBOL: INITIALIZE-ALL-FIELDS
    private void initializeAllFields() {
        usridin = fit("", 8);
        fname = fit("", 20);
        lname = fit("", 20);
        usrtype = fit("", 1);
        wsMessage = fit("", 80);
    }
}
