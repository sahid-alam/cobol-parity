package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Cosgn00c implements CobolProgram {

    private static final String WS_PGMNAME = "COSGN00C";
    private static final String WS_TRANID = "CC00";
    private static final String WS_USRSEC_FILE = "USRSEC  ";

    private static final String CCDA_TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String CCDA_TITLE02 = "              CardDemo                  ";
    private static final String CCDA_MSG_THANK_YOU =
            "Thank you for using CardDemo application...      ";
    private static final String CCDA_MSG_INVALID_KEY =
            "Invalid key pressed. Please see below...         ";

    // CARDDEMO-COMMAREA offsets
    private static final int CA_LEN = 160;
    private static final int CA_FROM_TRANID = 0;
    private static final int CA_FROM_PROGRAM = 4;
    private static final int CA_USER_ID = 24;
    private static final int CA_USER_TYPE = 32;
    private static final int CA_PGM_CONTEXT = 33;

    // SEC-USER-DATA offsets
    private static final int SEC_LEN = 80;
    private static final int SEC_PWD = 48;
    private static final int SEC_TYPE = 56;

    private boolean errFlg;
    private String wsMessage;
    private String wsUserId;
    private String wsUserPwd;
    private int wsRespCd;
    private CobRecord commarea;
    private Map<String, String> mapOut;
    private Map<String, String> mapIn;
    private boolean finished;
    private CicsContext cics;

    public Cosgn00c() {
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

    private static boolean isSpacesOrLowValues(String s) {
        boolean allSpaces = true;
        boolean allLow = true;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != ' ') {
                allSpaces = false;
            }
            if (c != '\0') {
                allLow = false;
            }
        }
        return allSpaces || allLow;
    }

    private String inField(String name, int len) {
        String v = mapIn == null ? null : mapIn.get(name);
        return pad(v, len);
    }

    // COBOL: MAIN-PARA
    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        this.finished = false;
        this.mapOut = new LinkedHashMap<>();
        this.mapIn = null;
        this.wsRespCd = 0;
        this.commarea = new CobRecord(CA_LEN);
        this.commarea.fill((byte) ' ');

        errFlg = false;
        wsMessage = pad("", 80);
        mapOut.put("ERRMSG", pad("", 78));

        if (cics.eibcalen() == 0) {
            // MOVE LOW-VALUES TO COSGN0AO
            mapOut.put("USERID", "\0".repeat(8));
            mapOut.put("PASSWD", "\0".repeat(8));
            p5000SendSignonScreen();
        } else {
            String aid = cics.eibaid();
            if ("ENTER".equals(aid)) {
                processEnterKey();
            } else if ("PF3".equals(aid)) {
                wsMessage = pad(CCDA_MSG_THANK_YOU, 80);
                sendPlainText();
            } else {
                errFlg = true;
                wsMessage = pad(CCDA_MSG_INVALID_KEY, 80);
                p5000SendSignonScreen();
            }
        }

        if (!finished) {
            cics.returnTo(WS_TRANID, commarea.copyOut());
        }
    }

    // COBOL: PROCESS-ENTER-KEY
    private void processEnterKey() {
        mapIn = cics.receiveMap("COSGN0A", "COSGN00");

        String userIdI = inField("USERID", 8);
        String passwdI = inField("PASSWD", 8);

        if (isSpacesOrLowValues(userIdI)) {
            errFlg = true;
            wsMessage = pad("Please enter User ID ...", 80);
            p5000SendSignonScreen();
        } else if (isSpacesOrLowValues(passwdI)) {
            errFlg = true;
            wsMessage = pad("Please enter Password ...", 80);
            p5000SendSignonScreen();
        }

        wsUserId = userIdI.toUpperCase();
        commarea.putAlpha(CA_USER_ID, 8, wsUserId);
        wsUserPwd = passwdI.toUpperCase();

        if (!errFlg) {
            readUserSecFile();
        }
    }

    // COBOL: SEND-SIGNON-SCREEN
    private void p5000SendSignonScreen() {
        populateHeaderInfo();
        mapOut.put("ERRMSG", pad(wsMessage, 78));
        cics.sendMap("COSGN0A", "COSGN00", mapOut, true);
    }

    // COBOL: SEND-PLAIN-TEXT
    private void sendPlainText() {
        cics.sendText(pad(wsMessage, 80));
        // EXEC CICS RETURN (no transid): end of task
        cics.returnTo("", new byte[0]);
        finished = true;
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo() {
        LocalDateTime now = LocalDateTime.now();
        String year = String.format("%04d", now.getYear());
        String mm = String.format("%02d", now.getMonthValue());
        String dd = String.format("%02d", now.getDayOfMonth());
        String yy = year.substring(2, 4);
        String hh = String.format("%02d", now.getHour());
        String mi = String.format("%02d", now.getMinute());
        String ss = String.format("%02d", now.getSecond());

        mapOut.put("TITLE01", pad(CCDA_TITLE01, 40));
        mapOut.put("TITLE02", pad(CCDA_TITLE02, 40));
        mapOut.put("TRNNAME", pad(WS_TRANID, 4));
        mapOut.put("PGMNAME", pad(WS_PGMNAME, 8));
        mapOut.put("CURDATE", mm + "/" + dd + "/" + yy);
        mapOut.put("CURTIME", pad(hh + ":" + mi + ":" + ss, 9));
        // EXEC CICS ASSIGN APPLID / SYSID: not available on the platform API
        mapOut.put("APPLID", pad("", 8));
        mapOut.put("SYSID", pad("", 8));
    }

    // COBOL: READ-USER-SEC-FILE
    private void readUserSecFile() {
        CobRecord sec = new CobRecord(SEC_LEN);
        sec.fill((byte) ' ');
        byte[] key = pad(wsUserId, 8).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        wsRespCd = cics.read(WS_USRSEC_FILE.trim(), key, sec.bytes(), false);

        switch (wsRespCd) {
            case 0 -> {
                String secPwd = sec.getAlpha(SEC_PWD, 8);
                if (secPwd.equals(pad(wsUserPwd, 8))) {
                    commarea.putAlpha(CA_FROM_TRANID, 4, WS_TRANID);
                    commarea.putAlpha(CA_FROM_PROGRAM, 8, WS_PGMNAME);
                    commarea.putAlpha(CA_USER_ID, 8, wsUserId);
                    commarea.putAlpha(CA_USER_TYPE, 1, sec.getAlpha(SEC_TYPE, 1));
                    commarea.putAlpha(CA_PGM_CONTEXT, 1, "0");

                    boolean admin = "A".equals(commarea.getAlpha(CA_USER_TYPE, 1));
                    if (admin) {
                        cics.xctl("COADM01C", commarea.copyOut());
                    } else {
                        cics.xctl("COMEN01C", commarea.copyOut());
                    }
                    finished = true;
                } else {
                    wsMessage = pad("Wrong Password. Try again ...", 80);
                    p5000SendSignonScreen();
                }
            }
            case 13 -> {
                errFlg = true;
                wsMessage = pad("User not found. Try again ...", 80);
                p5000SendSignonScreen();
            }
            default -> {
                errFlg = true;
                wsMessage = pad("Unable to verify the User ...", 80);
                p5000SendSignonScreen();
            }
        }
    }
}
