package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class Cobtupdt implements CobolProgram {

    private static final int REC_LEN = 53;

    // FLAGS
    private String lastrec = " ";
    // WORKING-VARIABLES
    private final CobRecord wsReturnMsg = new CobRecord(80);
    // WS-MISC-VARS
    private String wsVarSqlcode = "    0";
    // WS-INF-STATUS
    private String wsInfStatus = "  ";
    // WS-INPUT-REC
    private final CobRecord wsInputRec = new CobRecord(REC_LEN);

    private int sqlcode = 0;
    private int returnCode = 0;

    private List<byte[]> inputRecords = new ArrayList<>();
    private int inputPos = 0;
    private boolean inputOpen = false;

    public Cobtupdt() {
        wsReturnMsg.fill((byte) ' ');
        wsInputRec.fill((byte) ' ');
    }

    public static void main(String[] a) {
        System.exit(new Cobtupdt().run(a));
    }

    @Override
    public int run(String[] args) {
        p0001OpenFiles();
        p1001ReadNextRecords();
        return returnCode;
    }

    // COBOL: 0001-OPEN-FILES
    private void p0001OpenFiles() {
        Path p = Dd.path("INPFILE");
        if (!Files.exists(p)) {
            wsInfStatus = "35";
        } else {
            try {
                inputRecords = new ArrayList<>(LineSeq.read(p, REC_LEN));
                inputPos = 0;
                inputOpen = true;
                wsInfStatus = "00";
            } catch (IOException e) {
                wsInfStatus = "37";
            }
        }
        if (wsInfStatus.equals("00")) {
            Display.line("OPEN FILE OK");
        } else {
            Display.line("OPEN FILE NOT OK");
        }
    }

    // COBOL: 1001-READ-NEXT-RECORDS
    private void p1001ReadNextRecords() {
        p1002ReadRecords();
        while (!lastrec.equals("Y")) {
            p1003TreatRecord();
            p1002ReadRecords();
        }
        p2001CloseStop();
        // STOP RUN
    }

    // COBOL: 1002-READ-RECORDS
    private void p1002ReadRecords() {
        if (!inputOpen) {
            // file not open: COBOL would give status 47 and loop forever; end processing instead
            wsInfStatus = "47";
            lastrec = "Y";
        } else if (inputPos >= inputRecords.size()) {
            wsInfStatus = "10";
            lastrec = "Y";
        } else {
            byte[] r = inputRecords.get(inputPos++);
            wsInputRec.fill((byte) ' ');
            byte[] b = wsInputRec.bytes();
            System.arraycopy(r, 0, b, 0, Math.min(r.length, REC_LEN));
            wsInfStatus = "00";
        }
        if (!lastrec.equals("Y")) {
            Display.line("PROCESSING   ", wsInputRec.getAlpha(0, REC_LEN));
        }
    }

    // COBOL: 1003-TREAT-RECORD
    private void p1003TreatRecord() {
        String type = wsInputRec.getAlpha(0, 1);
        switch (type) {
            case "A" -> {
                Display.line("ADDING RECORD");
                p10031InsertDb();
            }
            case "U" -> {
                Display.line("UPDATING RECORD");
                p10032UpdateDb();
            }
            case "D" -> {
                Display.line("DELETING RECORD");
                p10033DeleteDb();
            }
            case "*" -> Display.line("IGNORING COMMENTED LINE");
            default -> {
                Str.delimitedBySize(wsReturnMsg, 0, 80, "ERROR: TYPE NOT VALID");
                p9999Abend();
            }
        }
    }

    private String recNumber() {
        return wsInputRec.getAlpha(1, 2);
    }

    private String recDesc() {
        return wsInputRec.getAlpha(3, 50);
    }

    private int mapSqlError(SQLException e) {
        String st = e.getSQLState();
        if (st != null && st.startsWith("23")) {
            return -803;
        }
        int c = e.getErrorCode();
        return c == 0 ? -1 : -Math.abs(c);
    }

    // executes statement; sets sqlcode (0, 100 when no rows affected for update/delete, <0 error)
    private void execSql(String sql, String[] params, boolean notFoundIs100) {
        try {
            Connection con = Db.connection();
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                for (int i = 0; i < params.length; i++) {
                    ps.setString(i + 1, params[i]);
                }
                int n = ps.executeUpdate();
                sqlcode = (notFoundIs100 && n == 0) ? 100 : 0;
            }
        } catch (SQLException e) {
            sqlcode = mapSqlError(e);
        } catch (RuntimeException e) {
            sqlcode = -1;
        }
    }

    private void moveSqlcode() {
        String s = Long.toString(sqlcode);
        if (s.length() > 5) {
            s = s.substring(s.length() - 5);
        }
        wsVarSqlcode = " ".repeat(5 - s.length()) + s;
    }

    private void errorAccessing() {
        Str.delimitedBySize(wsReturnMsg, 0, 80,
                "Error accessing:", " TRANSACTION_TYPE table. SQLCODE:", wsVarSqlcode);
        p9999Abend();
    }

    // COBOL: 10031-INSERT-DB
    private void p10031InsertDb() {
        execSql("INSERT INTO CARDDEMO.TRANSACTION_TYPE (TR_TYPE, TR_DESCRIPTION) VALUES (?, ?)",
                new String[] {recNumber(), recDesc()}, false);
        moveSqlcode();
        if (sqlcode == 0) {
            Display.line("RECORD INSERTED SUCCESSFULLY");
        } else if (sqlcode < 0) {
            errorAccessing();
        }
    }

    // COBOL: 10032-UPDATE-DB
    private void p10032UpdateDb() {
        execSql("UPDATE CARDDEMO.TRANSACTION_TYPE SET TR_DESCRIPTION = ? WHERE TR_TYPE = ?",
                new String[] {recDesc(), recNumber()}, true);
        moveSqlcode();
        if (sqlcode == 0) {
            Display.line("RECORD UPDATED SUCCESSFULLY");
        } else if (sqlcode == 100) {
            Str.delimitedBySize(wsReturnMsg, 0, 80, "No records found.");
            p9999Abend();
        } else if (sqlcode < 0) {
            errorAccessing();
        }
    }

    // COBOL: 10033-DELETE-DB
    private void p10033DeleteDb() {
        execSql("DELETE FROM CARDDEMO.TRANSACTION_TYPE WHERE TR_TYPE = ?",
                new String[] {recNumber()}, true);
        moveSqlcode();
        if (sqlcode == 0) {
            Display.line("RECORD DELETED SUCCESSFULLY");
        } else if (sqlcode == 100) {
            Str.delimitedBySize(wsReturnMsg, 0, 80, "No records found.");
            p9999Abend();
        } else if (sqlcode < 0) {
            errorAccessing();
        }
    }

    // COBOL: 9999-ABEND
    private void p9999Abend() {
        Display.line(wsReturnMsg.getAlpha(0, 80));
        returnCode = 4;
    }

    // COBOL: 2001-CLOSE-STOP
    private void p2001CloseStop() {
        inputOpen = false;
        wsInfStatus = "00";
        try {
            Connection con = Db.connection();
            if (!con.getAutoCommit()) {
                con.commit();
            }
        } catch (SQLException | RuntimeException e) {
            // ignore: implicit commit at end of run
        }
    }
}
