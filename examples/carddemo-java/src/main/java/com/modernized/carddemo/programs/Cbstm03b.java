package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

public final class Cbstm03b implements CobolProgram {

    // Linkage offsets
    private static final int OFF_DD = 0;
    private static final int OFF_OPER = 8;
    private static final int OFF_RC = 9;
    private static final int OFF_KEY = 11;
    private static final int OFF_KEYLN = 36;
    private static final int OFF_FLDT = 40;
    private static final int LEN_FLDT = 1000;

    // File state persists across calls (files stay open between CALLs)
    private static IndexedFile trnxFile;
    private static IndexedFile xrefFile;
    private static IndexedFile custFile;
    private static IndexedFile acctFile;

    private static String trnxStatus = "  ";
    private static String xrefStatus = "  ";
    private static String custStatus = "  ";
    private static String acctStatus = "  ";

    private CobRecord lk;

    public Cbstm03b() {
    }

    // COBOL: 0000-START
    @Override
    public int call(CobRecord... using) {
        lk = using[0];
        String dd = lk.getAlpha(OFF_DD, 8);
        switch (dd) {
            case "TRNXFILE" -> p1000TrnxfileProc();
            case "XREFFILE" -> p2000XreffileProc();
            case "CUSTFILE" -> p3000CustfileProc();
            case "ACCTFILE" -> p4000AcctfileProc();
            default -> {
                // GO TO 9999-GOBACK
            }
        }
        // COBOL: 9999-GOBACK
        return 0;
    }

    private char oper() {
        String s = lk.getAlpha(OFF_OPER, 1);
        return s.isEmpty() ? ' ' : s.charAt(0);
    }

    private boolean m03bOpen() { return oper() == 'O'; }
    private boolean m03bClose() { return oper() == 'C'; }
    private boolean m03bRead() { return oper() == 'R'; }
    private boolean m03bReadK() { return oper() == 'K'; }

    private void setRc(String status) {
        lk.putAlpha(OFF_RC, 2, status);
    }

    private void moveToFldt(CobRecord rec) {
        byte[] out = new byte[LEN_FLDT];
        Arrays.fill(out, (byte) ' ');
        byte[] src = rec.bytes();
        System.arraycopy(src, 0, out, 0, Math.min(src.length, LEN_FLDT));
        lk.putAlpha(OFF_FLDT, LEN_FLDT, out);
    }

    private int keyLen() {
        return (int) lk.getZoned(OFF_KEYLN, 4, 0, true).longValue();
    }

    private byte[] keySlice() {
        int ln = keyLen();
        if (ln < 0) ln = 0;
        if (ln > 25) ln = 25;
        return lk.get(OFF_KEY, ln);
    }

    private static String openFile(String dd, int recLen, int keyOff, int keyLen, IndexedFile[] holder) {
        if (holder[0] != null) {
            return "41";
        }
        try {
            Path p = Dd.path(dd);
            if (p == null || !Files.exists(p)) {
                return "35";
            }
            holder[0] = IndexedFile.load(p, recLen, keyOff, keyLen);
            return "00";
        } catch (Exception e) {
            return "37";
        }
    }

    // COBOL: 1000-TRNXFILE-PROC
    private void p1000TrnxfileProc() {
        if (m03bOpen()) {
            IndexedFile[] h = {trnxFile};
            trnxStatus = openFile("TRNXFILE", 350, 0, 32, h);
            trnxFile = h[0];
        } else if (m03bRead()) {
            if (trnxFile == null) {
                trnxStatus = "47";
            } else {
                CobRecord rec = new CobRecord(350);
                trnxStatus = trnxFile.next(rec);
                if ("00".equals(trnxStatus)) moveToFldt(rec);
            }
        } else if (m03bClose()) {
            if (trnxFile == null) {
                trnxStatus = "42";
            } else {
                trnxFile = null;
                trnxStatus = "00";
            }
        }
        // COBOL: 1900-EXIT
        setRc(trnxStatus);
    }

    // COBOL: 2000-XREFFILE-PROC
    private void p2000XreffileProc() {
        if (m03bOpen()) {
            IndexedFile[] h = {xrefFile};
            xrefStatus = openFile("XREFFILE", 50, 0, 16, h);
            xrefFile = h[0];
        } else if (m03bRead()) {
            if (xrefFile == null) {
                xrefStatus = "47";
            } else {
                CobRecord rec = new CobRecord(50);
                xrefStatus = xrefFile.next(rec);
                if ("00".equals(xrefStatus)) moveToFldt(rec);
            }
        } else if (m03bClose()) {
            if (xrefFile == null) {
                xrefStatus = "42";
            } else {
                xrefFile = null;
                xrefStatus = "00";
            }
        }
        // COBOL: 2900-EXIT
        setRc(xrefStatus);
    }

    // COBOL: 3000-CUSTFILE-PROC
    private void p3000CustfileProc() {
        if (m03bOpen()) {
            IndexedFile[] h = {custFile};
            custStatus = openFile("CUSTFILE", 500, 0, 9, h);
            custFile = h[0];
        } else if (m03bReadK()) {
            // MOVE LK-M03B-KEY (1:LK-M03B-KEY-LN) TO FD-CUST-ID
            byte[] key = new byte[9];
            Arrays.fill(key, (byte) ' ');
            byte[] src = keySlice();
            System.arraycopy(src, 0, key, 0, Math.min(src.length, 9));
            if (custFile == null) {
                custStatus = "47";
            } else {
                CobRecord rec = new CobRecord(500);
                custStatus = custFile.read(key, rec);
                if ("00".equals(custStatus)) moveToFldt(rec);
            }
        } else if (m03bClose()) {
            if (custFile == null) {
                custStatus = "42";
            } else {
                custFile = null;
                custStatus = "00";
            }
        }
        // COBOL: 3900-EXIT
        setRc(custStatus);
    }

    // COBOL: 4000-ACCTFILE-PROC
    private void p4000AcctfileProc() {
        if (m03bOpen()) {
            IndexedFile[] h = {acctFile};
            acctStatus = openFile("ACCTFILE", 300, 0, 11, h);
            acctFile = h[0];
        } else if (m03bReadK()) {
            // MOVE LK-M03B-KEY (1:LK-M03B-KEY-LN) TO FD-ACCT-ID (PIC 9(11))
            byte[] key = new byte[11];
            Arrays.fill(key, (byte) '0');
            byte[] src = keySlice();
            int n = Math.min(src.length, 11);
            System.arraycopy(src, src.length - n, key, 11 - n, n);
            if (acctFile == null) {
                acctStatus = "47";
            } else {
                CobRecord rec = new CobRecord(300);
                acctStatus = acctFile.read(key, rec);
                if ("00".equals(acctStatus)) moveToFldt(rec);
            }
        } else if (m03bClose()) {
            if (acctFile == null) {
                acctStatus = "42";
            } else {
                acctFile = null;
                acctStatus = "00";
            }
        }
        // COBOL: 4900-EXIT
        setRc(acctStatus);
    }
}
