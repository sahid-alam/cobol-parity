package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Coadm01c implements CobolProgram {

    // WORKING-STORAGE constants
    private static final String WS_PGMNAME = "COADM01C";
    private static final String WS_TRANID = "CA00";
    private static final String DFHGREEN = "\u00f4";
    private static final String CCDA_TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String CCDA_TITLE02 = "              CardDemo                  ";
    private static final String CCDA_MSG_INVALID_KEY =
            "Invalid key pressed. Please see below...         ";

    // COADM02Y
    private static final int CDEMO_ADMIN_OPT_COUNT = 6;
    private static final int[] OPT_NUM = {1, 2, 3, 4, 5, 6};
    private static final String[] OPT_NAME = {
        "User List (Security)",
        "User Add (Security)",
        "User Update (Security)",
        "User Delete (Security)",
        "Transaction Type List/Update (Db2)",
        "Transaction Type Maintenance (Db2)"
    };
    private static final String[] OPT_PGM = {
        "COUSR00C", "COUSR01C", "COUSR02C", "COUSR03C", "COTRTLIC", "COTRTUPC"
    };

    // CARDDEMO-COMMAREA layout (160 bytes)
    private static final int CA_LEN = 160;
    private static final int OFF_FROM_TRANID = 0;
    private static final int OFF_FROM_PROGRAM = 4;
    private static final int OFF_TO_PROGRAM = 16;
    private static final int OFF_PGM_CONTEXT = 33;

    private CicsContext cics;
    private CobRecord ca;
    private String wsMessage;
    private boolean errFlg;
    private boolean done;
    private Map<String, String> out;
    private String optionIn;

    public Coadm01c() {
    }

    private static String pad(String s, int len) {
        if (s == null) {
            s = "";
        }
        if (s.length() >= len) {
            return s.substring(0, len);
        }
        return s + " ".repeat(len - s.length());
    }

    private boolean cdemoPgmReenter() {
        return ca.bytes()[OFF_PGM_CONTEXT] == (byte) '1';
    }

    // COBOL: MAIN-PARA
    @Override
    public void handle(CicsContext cics) {
        this.cics = cics;
        this.ca = new CobRecord(CA_LEN);
        this.ca.fill((byte) ' ');
        this.out = new LinkedHashMap<>();
        this.optionIn = "  ";
        this.done = false;

        errFlg = false;
        wsMessage = pad("", 80);
        out.put("ERRMSG", pad("", 78));

        int eibcalen = cics.eibcalen();
        if (eibcalen == 0) {
            ca.putAlpha(OFF_FROM_PROGRAM, 8, "COSGN00C");
            returnToSignonScreen();
        } else {
            byte[] in = cics.commarea();
            int n = Math.min(Math.min(eibcalen, CA_LEN), in == null ? 0 : in.length);
            System.arraycopy(in, 0, ca.bytes(), 0, n);
            if (!cdemoPgmReenter()) {
                ca.bytes()[OFF_PGM_CONTEXT] = (byte) '1';
                out.clear();
                sendMenuScreen();
            } else {
                receiveMenuScreen();
                String aid = cics.eibaid();
                if ("ENTER".equals(aid)) {
                    processEnterKey();
                } else if ("PF3".equals(aid)) {
                    ca.putAlpha(OFF_TO_PROGRAM + 0, 8, "COSGN00C");
                    returnToSignonScreen();
                } else {
                    errFlg = true;
                    wsMessage = pad(CCDA_MSG_INVALID_KEY, 80);
                    sendMenuScreen();
                }
            }
        }
        if (done) {
            return;
        }
        cics.returnTo(WS_TRANID, ca.copyOut());
    }

    // COBOL: PROCESS-ENTER-KEY
    private void processEnterKey() {
        int idx = 2;
        while (!(optionIn.charAt(idx - 1) != ' ' || idx == 1)) {
            idx--;
        }
        String sub = optionIn.substring(0, idx);
        // MOVE to PIC X(02) JUST RIGHT
        String optionX = sub.length() >= 2 ? sub.substring(sub.length() - 2) : " ".repeat(2 - sub.length()) + sub;
        optionX = optionX.replace(' ', '0');
        // MOVE WS-OPTION-X TO WS-OPTION; MOVE WS-OPTION TO OPTIONO
        out.put("OPTION", optionX);

        boolean numeric = Character.isDigit(optionX.charAt(0)) && Character.isDigit(optionX.charAt(1))
                && optionX.charAt(0) < 128 && optionX.charAt(1) < 128;
        int wsOption = numeric ? Integer.parseInt(optionX) : 0;

        if (!numeric || wsOption > CDEMO_ADMIN_OPT_COUNT || wsOption == 0) {
            errFlg = true;
            wsMessage = pad("Please enter a valid option number...", 80);
            sendMenuScreen();
        }

        if (!errFlg) {
            if (!OPT_PGM[wsOption - 1].startsWith("DUMMY")) {
                ca.putAlpha(OFF_FROM_TRANID, 4, WS_TRANID);
                ca.putAlpha(OFF_FROM_PROGRAM, 8, WS_PGMNAME);
                ca.bytes()[OFF_PGM_CONTEXT] = (byte) '0';
                try {
                    cics.xctl(OPT_PGM[wsOption - 1], ca.copyOut());
                    done = true;
                    return;
                } catch (RuntimeException e) {
                    String m = String.valueOf(e.getMessage());
                    if (m.contains("PGMIDERR")) {
                        pgmidErrPara();
                        return;
                    }
                    throw e;
                }
            }
            wsMessage = pad("", 80);
            out.put("ERRMSGC", DFHGREEN);
            wsMessage = pad("This option is not installed ...", 80);
            sendMenuScreen();
        }
    }

    // COBOL: RETURN-TO-SIGNON-SCREEN
    private void returnToSignonScreen() {
        String to = ca.getAlpha(OFF_TO_PROGRAM, 8);
        boolean lowOrSpaces = to.chars().allMatch(c -> c == 0) || to.trim().isEmpty();
        if (lowOrSpaces) {
            ca.putAlpha(OFF_TO_PROGRAM, 8, "COSGN00C");
        }
        String target = ca.getAlpha(OFF_TO_PROGRAM, 8);
        try {
            cics.xctl(target, new byte[0]);
        } catch (RuntimeException e) {
            String m = String.valueOf(e.getMessage());
            if (m.contains("PGMIDERR")) {
                pgmidErrPara();
                return;
            }
            throw e;
        }
        done = true;
    }

    // COBOL: SEND-MENU-SCREEN
    private void sendMenuScreen() {
        populateHeaderInfo();
        buildMenuOptions();
        out.put("ERRMSG", pad(wsMessage, 78));
        cics.sendMap("COADM1A", "COADM01", out, true);
    }

    // COBOL: RECEIVE-MENU-SCREEN
    private void receiveMenuScreen() {
        Map<String, String> in = null;
        try {
            in = cics.receiveMap("COADM1A", "COADM01");
        } catch (RuntimeException e) {
            in = null; // RESP captured (e.g. MAPFAIL); input area left unchanged
        }
        if (in != null && in.get("OPTION") != null) {
            optionIn = pad(in.get("OPTION"), 2);
        }
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo() {
        LocalDateTime now = LocalDateTime.now();
        out.put("TITLE01", pad(CCDA_TITLE01, 40));
        out.put("TITLE02", pad(CCDA_TITLE02, 40));
        out.put("TRNNAME", pad(WS_TRANID, 4));
        out.put("PGMNAME", pad(WS_PGMNAME, 8));
        String mm = String.format("%02d", now.getMonthValue());
        String dd = String.format("%02d", now.getDayOfMonth());
        String yy = String.format("%04d", now.getYear()).substring(2, 4);
        out.put("CURDATE", mm + "/" + dd + "/" + yy);
        out.put("CURTIME", String.format("%02d:%02d:%02d",
                now.getHour(), now.getMinute(), now.getSecond()));
    }

    // COBOL: BUILD-MENU-OPTIONS
    private void buildMenuOptions() {
        for (int idx = 1; idx <= CDEMO_ADMIN_OPT_COUNT; idx++) {
            String txt = String.format("%02d", OPT_NUM[idx - 1]) + ". " + pad(OPT_NAME[idx - 1], 35);
            txt = pad(txt, 40);
            if (idx >= 1 && idx <= 10) {
                out.put(String.format("OPTN%03d", idx), txt);
            }
        }
    }

    // COBOL: PGMIDERR-ERR-PARA
    private void pgmidErrPara() {
        wsMessage = pad("", 80);
        out.put("ERRMSGC", DFHGREEN);
        wsMessage = pad("This option is not installed ...", 80);
        sendMenuScreen();
        cics.returnTo(WS_TRANID, ca.copyOut());
        done = true;
    }
}
