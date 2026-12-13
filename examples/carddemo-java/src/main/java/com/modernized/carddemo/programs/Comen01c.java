package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Comen01c implements CobolProgram {

    // ---- WORKING-STORAGE constants ----
    private static final String WS_PGMNAME = "COMEN01C";
    private static final String WS_TRANID = "CM00";
    private static final String MAPNAME = "COMEN1A";
    private static final String MAPSET = "COMEN01";

    private static final String CCDA_TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String CCDA_TITLE02 = "              CardDemo                  ";
    private static final String CCDA_MSG_INVALID_KEY =
            "Invalid key pressed. Please see below...         ";

    private static final byte DFHRED = (byte) 0xF2;
    private static final byte DFHGREEN = (byte) 0xF4;

    // CARDDEMO-COMMAREA offsets
    private static final int COMM_LEN = 160;
    private static final int C_FROM_TRANID = 0;
    private static final int C_FROM_PROGRAM = 4;
    private static final int C_TO_PROGRAM = 16;
    private static final int C_USER_TYPE = 32;
    private static final int C_PGM_CONTEXT = 33;

    // COMEN1AI / COMEN1AO offsets (shared storage)
    private static final int MAP_LEN = 820;
    private static final int O_TRNNAME = 19;
    private static final int O_TITLE01 = 30;
    private static final int O_CURDATE = 77;
    private static final int O_PGMNAME = 92;
    private static final int O_TITLE02 = 107;
    private static final int O_CURTIME = 154;
    private static final int O_OPTN001 = 169;
    private static final int O_OPTION = 733;
    private static final int O_ERRMSG = 742;
    private static final int O_ERRMSGC = 738;

    // CARDDEMO-MAIN-MENU-OPTIONS
    private static final int MENU_OPT_COUNT = 11;
    private static final int[] MENU_NUM = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11};
    private static final String[] MENU_NAME = {
        "Account View                       ",
        "Account Update                     ",
        "Credit Card List                   ",
        "Credit Card View                   ",
        "Credit Card Update                 ",
        "Transaction List                   ",
        "Transaction View                   ",
        "Transaction Add                    ",
        "Transaction Reports                ",
        "Bill Payment                       ",
        "Pending Authorization View         "
    };
    private static final String[] MENU_PGM = {
        "COACTVWC", "COACTUPC", "COCRDLIC", "COCRDSLC", "COCRDUPC",
        "COTRN00C", "COTRN01C", "COTRN02C", "CORPT00C", "COBIL00C", "COPAUS0C"
    };
    private static final String[] MENU_USRTYPE = {
        "U", "U", "U", "U", "U", "U", "U", "U", "U", "U", "U"
    };

    // ---- WORKING-STORAGE variables ----
    private String wsMessage = " ".repeat(80);
    private boolean errFlg = false;
    private String wsOptionX = "  ";
    private int wsOption = 0;
    private boolean wsOptionNumeric = true;

    private CobRecord comm;
    private CobRecord map;
    private CicsContext cics;

    public Comen01c() {
    }

    // COBOL: MAIN-PARA
    @Override
    public void handle(CicsContext cics) {
        this.cics = cics;
        comm = new CobRecord(COMM_LEN);
        comm.fill((byte) ' ');
        map = new CobRecord(MAP_LEN);
        map.fill((byte) ' ');
        wsMessage = " ".repeat(80);
        errFlg = false;

        // MOVE SPACES TO WS-MESSAGE ERRMSGO OF COMEN1AO
        map.putAlpha(O_ERRMSG, 78, " ".repeat(78));

        int eibcalen = cics.eibcalen();
        if (eibcalen == 0) {
            comm.putAlpha(C_FROM_PROGRAM, 8, "COSGN00C");
            returnToSignonScreen();
            return;
        } else {
            byte[] ca = cics.commarea();
            int n = Math.min(Math.min(eibcalen, COMM_LEN), ca == null ? 0 : ca.length);
            System.arraycopy(ca == null ? new byte[0] : ca, 0, comm.bytes(), 0, n);
            if (!pgmReenter()) {
                comm.putAlpha(C_PGM_CONTEXT, 1, "1");
                map.fill((byte) 0);
                sendMenuScreen();
            } else {
                receiveMenuScreen();
                String aid = cics.eibaid();
                if ("ENTER".equals(aid)) {
                    if (processEnterKey()) {
                        return;
                    }
                } else if ("PF3".equals(aid)) {
                    comm.putAlpha(C_TO_PROGRAM, 8, "COSGN00C");
                    returnToSignonScreen();
                    return;
                } else {
                    errFlg = true;
                    wsMessage = pad(CCDA_MSG_INVALID_KEY, 80);
                    sendMenuScreen();
                }
            }
        }

        cics.returnTo(WS_TRANID, comm.copyOut());
    }

    // 88 CDEMO-PGM-REENTER
    private boolean pgmReenter() {
        return comm.bytes()[C_PGM_CONTEXT] == (byte) '1';
    }

    // 88 CDEMO-USRTYP-USER
    private boolean usrtypUser() {
        return comm.bytes()[C_USER_TYPE] == (byte) 'U';
    }

    // COBOL: PROCESS-ENTER-KEY
    // returns true when control was transferred (XCTL) and the task must end
    private boolean processEnterKey() {
        // PERFORM VARYING WS-IDX FROM 2 BY -1 UNTIL OPTIONI(WS-IDX:1) NOT = SPACES OR WS-IDX = 1
        int idx = 2;
        while (true) {
            if (map.bytes()[O_OPTION + idx - 1] != (byte) ' ' || idx == 1) {
                break;
            }
            idx--;
        }
        // MOVE OPTIONI(1:WS-IDX) TO WS-OPTION-X (JUST RIGHT)
        String src = map.getAlpha(O_OPTION, idx);
        if (src.length() >= 2) {
            wsOptionX = src.substring(src.length() - 2);
        } else {
            wsOptionX = " " + src;
        }
        // INSPECT REPLACING ALL ' ' BY '0'
        wsOptionX = wsOptionX.replace(' ', '0');
        // MOVE WS-OPTION-X TO WS-OPTION
        char c1 = wsOptionX.charAt(0);
        char c2 = wsOptionX.charAt(1);
        wsOptionNumeric = c1 >= '0' && c1 <= '9' && c2 >= '0' && c2 <= '9';
        wsOption = wsOptionNumeric ? (c1 - '0') * 10 + (c2 - '0') : 0;
        // MOVE WS-OPTION TO OPTIONO
        map.putAlpha(O_OPTION, 2, wsOptionX);

        if (!wsOptionNumeric || wsOption > MENU_OPT_COUNT || wsOption == 0) {
            errFlg = true;
            wsMessage = pad("Please enter a valid option number...", 80);
            sendMenuScreen();
        }

        boolean inTable = wsOptionNumeric && wsOption >= 1 && wsOption <= MENU_OPT_COUNT;
        if (usrtypUser() && inTable && "A".equals(MENU_USRTYPE[wsOption - 1])) {
            errFlg = true;
            wsMessage = pad("No access - Admin Only option... ", 80);
            sendMenuScreen();
        }

        if (!errFlg) {
            String pgm = MENU_PGM[wsOption - 1];
            String name = MENU_NAME[wsOption - 1];
            if (pgm.equals("COPAUS0C")) {
                // EXEC CICS INQUIRE PROGRAM NOHANDLE
                boolean installed;
                try {
                    installed = Programs.get(pgm) != null;
                } catch (RuntimeException e) {
                    installed = false;
                }
                if (installed) {
                    comm.putAlpha(C_FROM_TRANID, 4, WS_TRANID);
                    comm.putAlpha(C_FROM_PROGRAM, 8, WS_PGMNAME);
                    comm.putAlpha(C_PGM_CONTEXT, 1, "0");
                    cics.xctl(pgm.trim(), comm.copyOut());
                    return true;
                } else {
                    wsMessage = " ".repeat(80);
                    map.bytes()[O_ERRMSGC] = DFHRED;
                    String s = "This option " + delimitedBy(name, "  ") + " is not installed...";
                    wsMessage = pad(s, 80);
                }
            } else if (pgm.startsWith("DUMMY")) {
                wsMessage = " ".repeat(80);
                map.bytes()[O_ERRMSGC] = DFHGREEN;
                String s = "This option " + delimitedBy(name, " ") + "is coming soon ...";
                wsMessage = pad(s, 80);
            } else {
                comm.putAlpha(C_FROM_TRANID, 4, WS_TRANID);
                comm.putAlpha(C_FROM_PROGRAM, 8, WS_PGMNAME);
                comm.putAlpha(C_FROM_PROGRAM, 8, WS_PGMNAME);
                comm.putAlpha(C_PGM_CONTEXT, 1, "0");
                cics.xctl(pgm.trim(), comm.copyOut());
                return true;
            }

            sendMenuScreen();
        }
        return false;
    }

    // COBOL: RETURN-TO-SIGNON-SCREEN
    private void returnToSignonScreen() {
        byte[] b = comm.bytes();
        boolean allLow = true;
        boolean allSpace = true;
        for (int i = 0; i < 8; i++) {
            if (b[C_TO_PROGRAM + i] != 0) {
                allLow = false;
            }
            if (b[C_TO_PROGRAM + i] != (byte) ' ') {
                allSpace = false;
            }
        }
        if (allLow || allSpace) {
            comm.putAlpha(C_TO_PROGRAM, 8, "COSGN00C");
        }
        cics.xctl(comm.getAlpha(C_TO_PROGRAM, 8).trim(), new byte[0]);
    }

    // COBOL: SEND-MENU-SCREEN
    private void sendMenuScreen() {
        populateHeaderInfo();
        buildMenuOptions();

        map.putAlpha(O_ERRMSG, 78, wsMessage);

        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("TRNNAME", fld(O_TRNNAME, 4));
        fields.put("TITLE01", fld(O_TITLE01, 40));
        fields.put("CURDATE", fld(O_CURDATE, 8));
        fields.put("PGMNAME", fld(O_PGMNAME, 8));
        fields.put("TITLE02", fld(O_TITLE02, 40));
        fields.put("CURTIME", fld(O_CURTIME, 8));
        for (int i = 1; i <= 12; i++) {
            fields.put(String.format("OPTN%03d", i), fld(O_OPTN001 + 47 * (i - 1), 40));
        }
        fields.put("OPTION", fld(O_OPTION, 2));
        fields.put("ERRMSG", fld(O_ERRMSG, 78));
        byte color = map.bytes()[O_ERRMSGC];
        if (color != 0 && color != (byte) ' ') {
            fields.put("ERRMSGC", new String(new byte[] {color}, StandardCharsets.ISO_8859_1));
        }
        cics.sendMap(MAPNAME, MAPSET, fields, true);
    }

    // COBOL: RECEIVE-MENU-SCREEN
    private void receiveMenuScreen() {
        Map<String, String> in = null;
        try {
            in = cics.receiveMap(MAPNAME, MAPSET);
        } catch (RuntimeException e) {
            in = null;
        }
        if (in != null) {
            String v = in.get("OPTION");
            if (v != null) {
                map.putAlpha(O_OPTION, 2, v);
            }
        }
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo() {
        LocalDateTime now = LocalDateTime.now();
        map.putAlpha(O_TITLE01, 40, CCDA_TITLE01);
        map.putAlpha(O_TITLE02, 40, CCDA_TITLE02);
        map.putAlpha(O_TRNNAME, 4, WS_TRANID);
        map.putAlpha(O_PGMNAME, 8, WS_PGMNAME);

        String date = String.format("%02d/%02d/%02d",
                now.getMonthValue(), now.getDayOfMonth(), now.getYear() % 100);
        map.putAlpha(O_CURDATE, 8, date);

        String time = String.format("%02d:%02d:%02d",
                now.getHour(), now.getMinute(), now.getSecond());
        map.putAlpha(O_CURTIME, 8, time);
    }

    // COBOL: BUILD-MENU-OPTIONS
    private void buildMenuOptions() {
        for (int idx = 1; idx <= MENU_OPT_COUNT; idx++) {
            String txt = String.format("%02d", MENU_NUM[idx - 1] % 100) + ". " + MENU_NAME[idx - 1];
            txt = pad(txt, 40);
            if (idx <= 12) {
                map.putAlpha(O_OPTN001 + 47 * (idx - 1), 40, txt);
            }
        }
    }

    // ---- helpers ----
    private String fld(int off, int len) {
        byte[] b = map.get(off, len);
        boolean allNul = true;
        for (byte x : b) {
            if (x != 0) {
                allNul = false;
                break;
            }
        }
        if (allNul) {
            return "";
        }
        return new String(b, StandardCharsets.ISO_8859_1);
    }

    private static String pad(String s, int len) {
        if (s.length() >= len) {
            return s.substring(0, len);
        }
        return s + " ".repeat(len - s.length());
    }

    // STRING ... DELIMITED BY <delim>: text up to the first occurrence of delim
    private static String delimitedBy(String s, String delim) {
        int i = s.indexOf(delim);
        return i < 0 ? s : s.substring(0, i);
    }
}
