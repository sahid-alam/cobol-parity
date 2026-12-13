package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

public final class Cousr01c implements CobolProgram {

    // WS-VARIABLES
    private static final String WS_PGMNAME = "COUSR01C";
    private static final String WS_TRANID = "CU01";
    private static final String WS_USRSEC_FILE = "USRSEC  ";
    private String wsMessage = "";
    private boolean errFlg = false;

    // CARDDEMO-COMMAREA offsets
    private static final int COMM_LEN = 160;
    private static final int OFF_FROM_TRANID = 0;
    private static final int OFF_FROM_PROGRAM = 4;
    private static final int OFF_TO_PROGRAM = 16;
    private static final int OFF_PGM_CONTEXT = 33;

    private static final String TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String TITLE02 = "              CardDemo                  ";
    private static final String MSG_INVALID_KEY =
            "Invalid key pressed. Please see below...         ";

    private final CobRecord comm = new CobRecord(COMM_LEN);

    // Screen field values (I/O share the same storage in the symbolic map)
    private String fname = "";
    private String lname = "";
    private String userid = "";
    private String passwd = "";
    private String usrtype = "";
    private String errmsgColor = null;

    private boolean done = false;
    private CicsContext cics;

    public Cousr01c() {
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

    private static boolean isBlank(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != ' ' && c != '\0') {
                return false;
            }
        }
        return true;
    }

    private boolean pgmReenter() {
        return comm.getAlpha(OFF_PGM_CONTEXT, 1).equals("1");
    }

    // COBOL: MAIN-PARA
    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        errFlg = false;
        wsMessage = "";
        errmsgColor = null;
        comm.fill((byte) ' ');
        comm.putAlpha(OFF_PGM_CONTEXT, 1, "0");

        if (cics.eibcalen() == 0) {
            comm.putAlpha(OFF_TO_PROGRAM, 8, "COSGN00C");
            returnToPrevScreen();
            return;
        } else {
            byte[] ca = cics.commarea();
            int n = Math.min(Math.min(cics.eibcalen(), COMM_LEN), ca == null ? 0 : ca.length);
            byte[] tmp = new byte[n];
            System.arraycopy(ca, 0, tmp, 0, n);
            comm.putAlpha(0, n, tmp);
            if (!pgmReenter()) {
                comm.putAlpha(OFF_PGM_CONTEXT, 1, "1");
                fname = "";
                lname = "";
                userid = "";
                passwd = "";
                usrtype = "";
                sendUsraddScreen();
            } else {
                receiveUsraddScreen();
                String aid = cics.eibaid();
                if ("ENTER".equals(aid)) {
                    processEnterKey();
                } else if ("PF3".equals(aid)) {
                    comm.putAlpha(OFF_TO_PROGRAM, 8, "COADM01C");
                    returnToPrevScreen();
                    return;
                } else if ("PF4".equals(aid)) {
                    clearCurrentScreen();
                } else {
                    errFlg = true;
                    wsMessage = fit(MSG_INVALID_KEY, 80);
                    sendUsraddScreen();
                }
            }
        }
        if (done) {
            return;
        }
        cics.returnTo(WS_TRANID, comm.copyOut());
    }

    // COBOL: PROCESS-ENTER-KEY
    private void processEnterKey() {
        if (isBlank(fname)) {
            errFlg = true;
            wsMessage = "First Name can NOT be empty...";
            sendUsraddScreen();
        } else if (isBlank(lname)) {
            errFlg = true;
            wsMessage = "Last Name can NOT be empty...";
            sendUsraddScreen();
        } else if (isBlank(userid)) {
            errFlg = true;
            wsMessage = "User ID can NOT be empty...";
            sendUsraddScreen();
        } else if (isBlank(passwd)) {
            errFlg = true;
            wsMessage = "Password can NOT be empty...";
            sendUsraddScreen();
        } else if (isBlank(usrtype)) {
            errFlg = true;
            wsMessage = "User Type can NOT be empty...";
            sendUsraddScreen();
        }

        if (!errFlg) {
            writeUserSecFile();
        }
    }

    // COBOL: RETURN-TO-PREV-SCREEN
    private void returnToPrevScreen() {
        String to = comm.getAlpha(OFF_TO_PROGRAM, 8);
        if (isBlank(to)) {
            comm.putAlpha(OFF_TO_PROGRAM, 8, "COSGN00C");
        }
        comm.putAlpha(OFF_FROM_TRANID, 4, WS_TRANID);
        comm.putAlpha(OFF_FROM_PROGRAM, 8, WS_PGMNAME);
        comm.putAlpha(OFF_PGM_CONTEXT, 1, "0");
        cics.xctl(comm.getAlpha(OFF_TO_PROGRAM, 8), comm.copyOut());
        done = true;
    }

    // COBOL: SEND-USRADD-SCREEN
    private void sendUsraddScreen() {
        Map<String, String> f = new HashMap<>();
        populateHeaderInfo(f);
        f.put("ERRMSG", fit(wsMessage, 78));
        if (errmsgColor != null) {
            f.put("ERRMSGC", errmsgColor);
        }
        f.put("FNAME", fname);
        f.put("LNAME", lname);
        f.put("USERID", userid);
        f.put("PASSWD", passwd);
        f.put("USRTYPE", usrtype);
        cics.sendMap("COUSR1A", "COUSR01", f, true);
    }

    // COBOL: RECEIVE-USRADD-SCREEN
    private void receiveUsraddScreen() {
        Map<String, String> m = cics.receiveMap("COUSR1A", "COUSR01");
        if (m == null) {
            m = new HashMap<>();
        }
        fname = fit(m.get("FNAME"), 20);
        lname = fit(m.get("LNAME"), 20);
        userid = fit(m.get("USERID"), 8);
        passwd = fit(m.get("PASSWD"), 8);
        usrtype = fit(m.get("USRTYPE"), 1);
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo(Map<String, String> f) {
        LocalDateTime now = LocalDateTime.now();
        String yyyy = String.format("%04d", now.getYear());
        String mm = String.format("%02d", now.getMonthValue());
        String dd = String.format("%02d", now.getDayOfMonth());
        String yy = yyyy.substring(2, 4);
        f.put("TITLE01", TITLE01);
        f.put("TITLE02", TITLE02);
        f.put("TRNNAME", WS_TRANID);
        f.put("PGMNAME", WS_PGMNAME);
        f.put("CURDATE", mm + "/" + dd + "/" + yy);
        f.put("CURTIME", String.format("%02d:%02d:%02d",
                now.getHour(), now.getMinute(), now.getSecond()));
    }

    // COBOL: WRITE-USER-SEC-FILE
    private void writeUserSecFile() {
        CobRecord sec = new CobRecord(80);
        sec.fill((byte) ' ');
        sec.putAlpha(0, 8, userid);
        sec.putAlpha(8, 20, fname);
        sec.putAlpha(28, 20, lname);
        sec.putAlpha(48, 8, passwd);
        sec.putAlpha(56, 1, usrtype);
        byte[] key = sec.get(0, 8);

        int resp = cics.write(WS_USRSEC_FILE, key, sec.copyOut());

        if (resp == CicsContext.NORMAL) {
            initializeAllFields();
            wsMessage = "";
            errmsgColor = "2"; // DFHGREEN
            String id = sec.getAlpha(0, 8);
            int sp = id.indexOf(' ');
            if (sp >= 0) {
                id = id.substring(0, sp);
            }
            wsMessage = fit("User " + id + " has been added ...", 80);
            sendUsraddScreen();
        } else if (resp == CicsContext.DUPKEY || resp == CicsContext.DUPREC) {
            errFlg = true;
            wsMessage = "User ID already exist...";
            sendUsraddScreen();
        } else {
            errFlg = true;
            wsMessage = "Unable to Add User...";
            sendUsraddScreen();
        }
    }

    // COBOL: CLEAR-CURRENT-SCREEN
    private void clearCurrentScreen() {
        initializeAllFields();
        sendUsraddScreen();
    }

    // COBOL: INITIALIZE-ALL-FIELDS
    private void initializeAllFields() {
        userid = fit("", 8);
        fname = fit("", 20);
        lname = fit("", 20);
        passwd = fit("", 8);
        usrtype = fit("", 1);
        wsMessage = "";
    }
}
