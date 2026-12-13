package com.modernized.carddemo.programs;

import com.cobolparity.platform.CicsContext;
import com.cobolparity.platform.CobolProgram;
import com.cobolparity.runtime.CobRecord;
import com.cobolparity.runtime.Display;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

public final class Cousr02c implements CobolProgram {

    // CARDDEMO-COMMAREA offsets
    private static final int CA_LEN = 194;
    private static final int CA_FROM_TRANID = 0;
    private static final int CA_FROM_PROGRAM = 4;
    private static final int CA_TO_PROGRAM = 16;
    private static final int CA_PGM_CONTEXT = 33;
    private static final int CA_SELECTED = 186;

    // Screen (COUSR2AI / COUSR2AO) offsets: data positions
    private static final int SCR_LEN = 339;
    private static final int TRNNAME = 19;
    private static final int TITLE01 = 30;
    private static final int CURDATE = 77;
    private static final int PGMNAME = 92;
    private static final int TITLE02 = 107;
    private static final int CURTIME = 154;
    private static final int USRIDIN = 169;
    private static final int FNAME = 184;
    private static final int LNAME = 211;
    private static final int PASSWD = 238;
    private static final int USRTYPE = 253;
    private static final int ERRMSG = 261;
    // length-field offsets
    private static final int USRIDINL = 162;
    private static final int FNAMEL = 177;
    private static final int LNAMEL = 204;
    private static final int PASSWDL = 231;
    private static final int USRTYPEL = 246;
    // color attribute of ERRMSG
    private static final int ERRMSGC = 256;

    // SEC-USER-DATA offsets
    private static final int SEC_LEN = 80;
    private static final int SEC_ID = 0;
    private static final int SEC_FNAME = 8;
    private static final int SEC_LNAME = 28;
    private static final int SEC_PWD = 48;
    private static final int SEC_TYPE = 56;

    private static final String WS_PGMNAME = "COUSR02C";
    private static final String WS_TRANID = "CU02";
    private static final String WS_USRSEC_FILE = "USRSEC";

    private static final String TITLE01_TXT = "      AWS Mainframe Modernization       ";
    private static final String TITLE02_TXT = "              CardDemo                  ";
    private static final String MSG_INVALID_KEY = "Invalid key pressed. Please see below...";

    private static final String DFHRED = "2";
    private static final String DFHNEUTR = "7";
    private static final String DFHGREEN = "4";

    private CicsContext cics;
    private CobRecord ca;
    private CobRecord scr;
    private CobRecord sec;
    private String wsMessage;
    private boolean errFlg;
    private boolean usrModified;
    private int wsRespCd;
    private int wsReasCd;

    public Cousr02c() {
    }

    private static String pad(String s, int len) {
        StringBuilder sb = new StringBuilder(s);
        while (sb.length() < len) {
            sb.append(' ');
        }
        return sb.substring(0, len);
    }

    private void setMsg(String s) {
        wsMessage = pad(s, 80);
    }

    private static boolean blank(CobRecord r, int off, int len) {
        byte[] b = r.bytes();
        boolean allSpace = true;
        boolean allLow = true;
        for (int i = off; i < off + len; i++) {
            if (b[i] != 0x20) {
                allSpace = false;
            }
            if (b[i] != 0x00) {
                allLow = false;
            }
        }
        return allSpace || allLow;
    }

    private void setL(int off) {
        scr.bytes()[off] = (byte) 0xFF;
        scr.bytes()[off + 1] = (byte) 0xFF;
    }

    private boolean fieldEquals(int scrOff, int secOff, int len) {
        byte[] a = scr.bytes();
        byte[] b = sec.bytes();
        for (int i = 0; i < len; i++) {
            if (a[scrOff + i] != b[secOff + i]) {
                return false;
            }
        }
        return true;
    }

    // COBOL: MAIN-PARA
    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        ca = new CobRecord(CA_LEN);
        ca.fill((byte) 0x20);
        scr = new CobRecord(SCR_LEN);
        scr.fill((byte) 0x20);
        sec = new CobRecord(SEC_LEN);
        sec.fill((byte) 0x20);
        wsMessage = pad("", 80);
        errFlg = false;
        usrModified = false;
        wsRespCd = 0;
        wsReasCd = 0;

        errFlg = false;
        usrModified = false;

        wsMessage = pad("", 80);
        scr.putAlpha(ERRMSG, 78, "");

        if (cics.eibcalen() == 0) {
            ca.putAlpha(CA_TO_PROGRAM, 8, "COSGN00C");
            returnToPrevScreen();
            return;
        } else {
            byte[] src = cics.commarea();
            int n = Math.min(Math.min(cics.eibcalen(), CA_LEN), src == null ? 0 : src.length);
            ca.fill((byte) 0x20);
            if (n > 0) {
                System.arraycopy(src, 0, ca.bytes(), 0, n);
            }
            boolean reenter = ca.bytes()[CA_PGM_CONTEXT] == (byte) '1';
            if (!reenter) {
                ca.putAlpha(CA_PGM_CONTEXT, 1, "1");
                scr.fill((byte) 0x00);
                setL(USRIDINL);
                if (!blank(ca, CA_SELECTED, 8)) {
                    scr.putAlpha(USRIDIN, 8, ca.getAlpha(CA_SELECTED, 8));
                    processEnterKey();
                }
                sendUsrupdScreen();
            } else {
                receiveUsrupdScreen();
                String aid = cics.eibaid();
                if (aid == null) {
                    aid = "";
                }
                switch (aid) {
                    case "ENTER":
                        processEnterKey();
                        break;
                    case "PF3":
                        updateUserInfo();
                        if (blank(ca, CA_FROM_PROGRAM, 8)) {
                            ca.putAlpha(CA_TO_PROGRAM, 8, "COADM01C");
                        } else {
                            ca.putAlpha(CA_TO_PROGRAM, 8, ca.getAlpha(CA_FROM_PROGRAM, 8));
                        }
                        returnToPrevScreen();
                        return;
                    case "PF4":
                        clearCurrentScreen();
                        break;
                    case "PF5":
                        updateUserInfo();
                        break;
                    case "PF12":
                        ca.putAlpha(CA_TO_PROGRAM, 8, "COADM01C");
                        returnToPrevScreen();
                        return;
                    default:
                        errFlg = true;
                        setMsg(MSG_INVALID_KEY);
                        sendUsrupdScreen();
                        break;
                }
            }
        }

        cics.returnTo(WS_TRANID, ca.copyOut());
    }

    // COBOL: PROCESS-ENTER-KEY
    private void processEnterKey() {
        if (blank(scr, USRIDIN, 8)) {
            errFlg = true;
            setMsg("User ID can NOT be empty...");
            setL(USRIDINL);
            sendUsrupdScreen();
        } else {
            setL(USRIDINL);
        }

        if (!errFlg) {
            scr.putAlpha(FNAME, 20, "");
            scr.putAlpha(LNAME, 20, "");
            scr.putAlpha(PASSWD, 8, "");
            scr.putAlpha(USRTYPE, 1, "");
            sec.putAlpha(SEC_ID, 8, scr.getAlpha(USRIDIN, 8));
            readUserSecFile();
        }

        if (!errFlg) {
            scr.putAlpha(FNAME, 20, sec.getAlpha(SEC_FNAME, 20));
            scr.putAlpha(LNAME, 20, sec.getAlpha(SEC_LNAME, 20));
            scr.putAlpha(PASSWD, 8, sec.getAlpha(SEC_PWD, 8));
            scr.putAlpha(USRTYPE, 1, sec.getAlpha(SEC_TYPE, 1));
            sendUsrupdScreen();
        }
    }

    // COBOL: UPDATE-USER-INFO
    private void updateUserInfo() {
        if (blank(scr, USRIDIN, 8)) {
            errFlg = true;
            setMsg("User ID can NOT be empty...");
            setL(USRIDINL);
            sendUsrupdScreen();
        } else if (blank(scr, FNAME, 20)) {
            errFlg = true;
            setMsg("First Name can NOT be empty...");
            setL(FNAMEL);
            sendUsrupdScreen();
        } else if (blank(scr, LNAME, 20)) {
            errFlg = true;
            setMsg("Last Name can NOT be empty...");
            setL(LNAMEL);
            sendUsrupdScreen();
        } else if (blank(scr, PASSWD, 8)) {
            errFlg = true;
            setMsg("Password can NOT be empty...");
            setL(PASSWDL);
            sendUsrupdScreen();
        } else if (blank(scr, USRTYPE, 1)) {
            errFlg = true;
            setMsg("User Type can NOT be empty...");
            setL(USRTYPEL);
            sendUsrupdScreen();
        } else {
            setL(FNAMEL);
        }

        if (!errFlg) {
            sec.putAlpha(SEC_ID, 8, scr.getAlpha(USRIDIN, 8));
            readUserSecFile();

            if (!fieldEquals(FNAME, SEC_FNAME, 20)) {
                sec.putAlpha(SEC_FNAME, 20, scr.getAlpha(FNAME, 20));
                usrModified = true;
            }
            if (!fieldEquals(LNAME, SEC_LNAME, 20)) {
                sec.putAlpha(SEC_LNAME, 20, scr.getAlpha(LNAME, 20));
                usrModified = true;
            }
            if (!fieldEquals(PASSWD, SEC_PWD, 8)) {
                sec.putAlpha(SEC_PWD, 8, scr.getAlpha(PASSWD, 8));
                usrModified = true;
            }
            if (!fieldEquals(USRTYPE, SEC_TYPE, 1)) {
                sec.putAlpha(SEC_TYPE, 1, scr.getAlpha(USRTYPE, 1));
                usrModified = true;
            }

            if (usrModified) {
                updateUserSecFile();
            } else {
                setMsg("Please modify to update ...");
                scr.putAlpha(ERRMSGC, 1, DFHRED);
                sendUsrupdScreen();
            }
        }
    }

    // COBOL: RETURN-TO-PREV-SCREEN
    private void returnToPrevScreen() {
        if (blank(ca, CA_TO_PROGRAM, 8)) {
            ca.putAlpha(CA_TO_PROGRAM, 8, "COSGN00C");
        }
        ca.putAlpha(CA_FROM_TRANID, 4, WS_TRANID);
        ca.putAlpha(CA_FROM_PROGRAM, 8, WS_PGMNAME);
        ca.putAlpha(CA_PGM_CONTEXT, 1, "0");
        cics.xctl(ca.getAlpha(CA_TO_PROGRAM, 8).trim(), ca.copyOut());
    }

    // COBOL: SEND-USRUPD-SCREEN
    private void sendUsrupdScreen() {
        populateHeaderInfo();
        scr.putAlpha(ERRMSG, 78, wsMessage);

        Map<String, String> f = new LinkedHashMap<>();
        f.put("TRNNAME", scr.getAlpha(TRNNAME, 4));
        f.put("TITLE01", scr.getAlpha(TITLE01, 40));
        f.put("CURDATE", scr.getAlpha(CURDATE, 8));
        f.put("PGMNAME", scr.getAlpha(PGMNAME, 8));
        f.put("TITLE02", scr.getAlpha(TITLE02, 40));
        f.put("CURTIME", scr.getAlpha(CURTIME, 8));
        f.put("USRIDIN", scr.getAlpha(USRIDIN, 8));
        f.put("FNAME", scr.getAlpha(FNAME, 20));
        f.put("LNAME", scr.getAlpha(LNAME, 20));
        f.put("PASSWD", scr.getAlpha(PASSWD, 8));
        f.put("USRTYPE", scr.getAlpha(USRTYPE, 1));
        f.put("ERRMSG", scr.getAlpha(ERRMSG, 78));
        byte color = scr.bytes()[ERRMSGC];
        if (color != 0x20 && color != 0x00) {
            f.put("ERRMSGC", scr.getAlpha(ERRMSGC, 1));
        }
        cics.sendMap("COUSR2A", "COUSR02", f, true);
    }

    // COBOL: RECEIVE-USRUPD-SCREEN
    private void receiveUsrupdScreen() {
        Map<String, String> m = cics.receiveMap("COUSR2A", "COUSR02");
        wsRespCd = CicsContext.NORMAL;
        wsReasCd = 0;
        if (m == null) {
            return;
        }
        String v;
        if ((v = m.get("USRIDIN")) != null) {
            scr.putAlpha(USRIDIN, 8, v);
        }
        if ((v = m.get("FNAME")) != null) {
            scr.putAlpha(FNAME, 20, v);
        }
        if ((v = m.get("LNAME")) != null) {
            scr.putAlpha(LNAME, 20, v);
        }
        if ((v = m.get("PASSWD")) != null) {
            scr.putAlpha(PASSWD, 8, v);
        }
        if ((v = m.get("USRTYPE")) != null) {
            scr.putAlpha(USRTYPE, 1, v);
        }
    }

    // COBOL: POPULATE-HEADER-INFO
    private void populateHeaderInfo() {
        LocalDateTime now = LocalDateTime.now();
        String yyyy = String.format("%04d", now.getYear());
        String mm = String.format("%02d", now.getMonthValue());
        String dd = String.format("%02d", now.getDayOfMonth());
        String yy = yyyy.substring(2, 4);
        String hh = String.format("%02d", now.getHour());
        String mi = String.format("%02d", now.getMinute());
        String ss = String.format("%02d", now.getSecond());

        scr.putAlpha(TITLE01, 40, TITLE01_TXT);
        scr.putAlpha(TITLE02, 40, TITLE02_TXT);
        scr.putAlpha(TRNNAME, 4, WS_TRANID);
        scr.putAlpha(PGMNAME, 8, WS_PGMNAME);
        scr.putAlpha(CURDATE, 8, mm + "/" + dd + "/" + yy);
        scr.putAlpha(CURTIME, 8, hh + ":" + mi + ":" + ss);
    }

    // COBOL: READ-USER-SEC-FILE
    private void readUserSecFile() {
        byte[] into = new byte[SEC_LEN];
        wsRespCd = cics.read(WS_USRSEC_FILE, sec.get(SEC_ID, 8), into, true);
        wsReasCd = 0;

        if (wsRespCd == CicsContext.NORMAL) {
            sec.copyFrom(into);
            setMsg("Press PF5 key to save your updates ...");
            scr.putAlpha(ERRMSGC, 1, DFHNEUTR);
            sendUsrupdScreen();
        } else if (wsRespCd == CicsContext.NOTFND) {
            errFlg = true;
            setMsg("User ID NOT found...");
            setL(USRIDINL);
            sendUsrupdScreen();
        } else {
            Display.line("RESP:", Display.binary(wsRespCd, 4, true),
                    "REAS:", Display.binary(wsReasCd, 4, true));
            errFlg = true;
            setMsg("Unable to lookup User...");
            setL(FNAMEL);
            sendUsrupdScreen();
        }
    }

    // COBOL: UPDATE-USER-SEC-FILE
    private void updateUserSecFile() {
        wsRespCd = cics.rewrite(WS_USRSEC_FILE, sec.copyOut());
        wsReasCd = 0;

        if (wsRespCd == CicsContext.NORMAL) {
            setMsg("");
            scr.putAlpha(ERRMSGC, 1, DFHGREEN);
            String id = sec.getAlpha(SEC_ID, 8);
            int sp = id.indexOf(' ');
            if (sp >= 0) {
                id = id.substring(0, sp);
            }
            setMsg("User " + id + " has been updated ...");
            sendUsrupdScreen();
        } else if (wsRespCd == CicsContext.NOTFND) {
            errFlg = true;
            setMsg("User ID NOT found...");
            setL(USRIDINL);
            sendUsrupdScreen();
        } else {
            Display.line("RESP:", Display.binary(wsRespCd, 4, true),
                    "REAS:", Display.binary(wsReasCd, 4, true));
            errFlg = true;
            setMsg("Unable to Update User...");
            setL(FNAMEL);
            sendUsrupdScreen();
        }
    }

    // COBOL: CLEAR-CURRENT-SCREEN
    private void clearCurrentScreen() {
        initializeAllFields();
        sendUsrupdScreen();
    }

    // COBOL: INITIALIZE-ALL-FIELDS
    private void initializeAllFields() {
        setL(USRIDINL);
        scr.putAlpha(USRIDIN, 8, "");
        scr.putAlpha(FNAME, 20, "");
        scr.putAlpha(LNAME, 20, "");
        scr.putAlpha(PASSWD, 8, "");
        scr.putAlpha(USRTYPE, 1, "");
        setMsg("");
    }
}
