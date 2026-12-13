package com.cobolparity.app;

import com.cobolparity.runtime.Abend;
import com.cobolparity.runtime.CobRecord;
import com.cobolparity.runtime.Display;
import com.cobolparity.runtime.FixedWriter;
import com.cobolparity.runtime.IndexedFile;
import com.cobolparity.runtime.Num;
import com.cobolparity.runtime.Str;
import com.cobolparity.runtime.Zoned;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

/**
 * CBACT04C (AWS CardDemo): the monthly interest calculator, translated from COBOL by hand as the
 * reference Java for cobol-parity.
 *
 * <p>It reads the transaction category balances (TCATBAL) in key order. For every row it looks up
 * the interest rate of the account's disclosure group (falling back to group DEFAULT), computes the
 * monthly interest, and writes one interest transaction. At each change of account it adds the
 * total interest to the previous account's balance and resets its cycle credit and debit.
 *
 * <p>The layout follows the COBOL: one method per paragraph, named after it, in source order, and
 * one {@link CobRecord} per 01-level record, with each elementary field as a {@link Field} at its
 * copybook offset. Business rules are marked {@code // RULE Rn}, using the rule ids from {@code
 * parity parse CBACT04C}.
 *
 * <p>Run: {@code java -cp runtime.jar:app.jar com.cobolparity.app.Cbact04c <PARM-DATE>} with the
 * environment names of the JCL DD statements: {@code TCATBALF}, {@code XREFFILE}, {@code ACCTFILE},
 * {@code DISCGRP} (line sequential inputs), {@code TRANSACT} (output, fixed 350-byte records) and
 * {@code ACCTOUT} (the account file as it stands at CLOSE or abend, fixed 300-byte records in key
 * order, which is what the COBOL harness unloads from the indexed file).
 */
public final class Cbact04c {

  /**
   * An elementary data item: a byte range of a record, with its zoned scale and sign when it is
   * numeric. The methods are the COBOL statements that touch a field.
   */
  record Field(CobRecord rec, int off, int len, int scale, boolean signed) {
    /** PIC X(len). */
    static Field alpha(CobRecord rec, int off, int len) {
      return new Field(rec, off, len, 0, false);
    }

    /** PIC [S]9(len - scale)V9(scale), USAGE DISPLAY. */
    static Field zoned(CobRecord rec, int off, int len, int scale, boolean signed) {
      return new Field(rec, off, len, scale, signed);
    }

    /** The field's raw bytes (a copy). */
    byte[] bytes() {
      return rec.get(off, len);
    }

    /** The field's bytes as ISO-8859-1 text. */
    String text() {
      return rec.getAlpha(off, len);
    }

    /** The numeric value (a negative zero reads as 0). */
    BigDecimal value() {
      return rec.getZoned(off, len, scale, signed);
    }

    /** {@code MOVE 'literal' TO field} or {@code MOVE alpha-item TO field} (PIC X target). */
    void moveAlpha(String s) {
      rec.putAlpha(off, len, s);
    }

    /** {@code MOVE SPACES TO field}. */
    void moveSpaces() {
      rec.putAlpha(off, len, "");
    }

    /** {@code MOVE numeric-literal TO field} (a digit-only alphanumeric literal is the same). */
    void moveLiteral(String literal) {
      Zoned.move(rec.bytes(), off, len, scale, signed, literal);
    }

    /** {@code MOVE zoned-item TO field}: copies the sign as stored, even a negative zero. */
    void moveZoned(Field src) {
      rec.moveZoned(off, len, scale, signed, src.rec, src.off, src.len, src.scale, src.signed);
    }

    /**
     * Store an arithmetic result (COMPUTE, ADD) without ROUNDED or ON SIZE ERROR: low-order digits
     * truncated, sign taken, high-order digits dropped.
     */
    void store(BigDecimal v) {
      rec.putZoned(off, len, scale, signed, v);
    }

    /** {@code STRING parts DELIMITED BY SIZE INTO field}: the tail is left untouched. */
    void string(String... parts) {
      Str.delimitedBySize(rec, off, len, parts);
    }
  }

  private static final BigDecimal TWELVE_HUNDRED = new BigDecimal("1200");

  // ---------------------------------------------------------------- FILE SECTION (FD records)
  // Only the key fields are referenced; READ ... INTO fills the WORKING-STORAGE copies below.

  private final CobRecord fdXrefFileRec = new CobRecord(50);
  private final Field fdXrefAcctId = Field.zoned(fdXrefFileRec, 25, 11, 0, false);

  private final CobRecord fdDiscgrpRec = new CobRecord(50);
  private final Field fdDiscgrpKey = Field.alpha(fdDiscgrpRec, 0, 16);
  private final Field fdDisAcctGroupId = Field.alpha(fdDiscgrpRec, 0, 10);
  private final Field fdDisTranTypeCd = Field.alpha(fdDiscgrpRec, 10, 2);
  private final Field fdDisTranCatCd = Field.zoned(fdDiscgrpRec, 12, 4, 0, false);

  private final CobRecord fdAcctfileRec = new CobRecord(300);
  private final Field fdAcctId = Field.zoned(fdAcctfileRec, 0, 11, 0, false);

  // ---------------------------------------------------------------- WORKING-STORAGE SECTION

  // COPY CVTRA01Y.
  private final CobRecord tranCatBalRecord = new CobRecord(50);
  private final Field trancatAcctId = Field.zoned(tranCatBalRecord, 0, 11, 0, false);
  private final Field trancatTypeCd = Field.alpha(tranCatBalRecord, 11, 2);
  private final Field trancatCd = Field.zoned(tranCatBalRecord, 13, 4, 0, false);
  private final Field tranCatBal = Field.zoned(tranCatBalRecord, 17, 11, 2, true);
  private String tcatbalfStatus = "00";

  // COPY CVACT03Y.
  private final CobRecord cardXrefRecord = new CobRecord(50);
  private final Field xrefCardNum = Field.alpha(cardXrefRecord, 0, 16);
  private String xreffileStatus = "00";

  // COPY CVTRA02Y.
  private final CobRecord disGroupRecord = new CobRecord(50);
  private final Field disIntRate = Field.zoned(disGroupRecord, 16, 6, 2, true);
  private String discgrpStatus = "00";

  // COPY CVACT01Y.
  private final CobRecord accountRecord = new CobRecord(300);
  private final Field acctId = Field.zoned(accountRecord, 0, 11, 0, false);
  private final Field acctCurrBal = Field.zoned(accountRecord, 12, 12, 2, true);
  private final Field acctCurrCycCredit = Field.zoned(accountRecord, 78, 12, 2, true);
  private final Field acctCurrCycDebit = Field.zoned(accountRecord, 90, 12, 2, true);
  private final Field acctGroupId = Field.alpha(accountRecord, 112, 10);
  private String acctfileStatus = "00";

  // COPY CVTRA05Y. No VALUE clause: it starts as low-values, and the bytes no MOVE or STRING
  // touches (the TRAN-DESC tail, the FILLER) stay 0x00 in every record written (fact 5).
  private final CobRecord tranRecord = new CobRecord(350);
  private final Field tranId = Field.alpha(tranRecord, 0, 16);
  private final Field tranTypeCd = Field.alpha(tranRecord, 16, 2);
  private final Field tranCatCd = Field.zoned(tranRecord, 18, 4, 0, false);
  private final Field tranSource = Field.alpha(tranRecord, 22, 10);
  private final Field tranDesc = Field.alpha(tranRecord, 32, 100);
  private final Field tranAmt = Field.zoned(tranRecord, 132, 11, 2, true);
  private final Field tranMerchantId = Field.zoned(tranRecord, 143, 9, 0, false);
  private final Field tranMerchantName = Field.alpha(tranRecord, 152, 50);
  private final Field tranMerchantCity = Field.alpha(tranRecord, 202, 50);
  private final Field tranMerchantZip = Field.alpha(tranRecord, 252, 10);
  private final Field tranCardNum = Field.alpha(tranRecord, 262, 16);
  private final Field tranOrigTs = Field.alpha(tranRecord, 278, 26);
  private final Field tranProcTs = Field.alpha(tranRecord, 304, 26);
  private String tranfileStatus = "00";

  private String ioStatus = "00";
  private int applResult; // APPL-RESULT: 88 APPL-AOK VALUE 0, 88 APPL-EOF VALUE 16
  private char endOfFile = 'N';
  private int abcode;
  private String db2FormatTs = "";

  // 01 WS-MISC-VARS. WS-MONTHLY-INT and WS-TOTAL-INT have no VALUE (low-values until set).
  private final CobRecord wsMiscVars = new CobRecord(34);
  private final Field wsLastAcctNum = Field.alpha(wsMiscVars, 0, 11);
  private final Field wsMonthlyInt = Field.zoned(wsMiscVars, 11, 11, 2, true);
  private final Field wsTotalInt = Field.zoned(wsMiscVars, 22, 11, 2, true);
  private final Field wsFirstTime = Field.alpha(wsMiscVars, 33, 1);

  // 01 WS-COUNTERS.
  private final CobRecord wsCounters = new CobRecord(15);
  private final Field wsRecordCount = Field.zoned(wsCounters, 0, 9, 0, false);
  private final Field wsTranidSuffix = Field.zoned(wsCounters, 9, 6, 0, false);

  // LINKAGE SECTION: 01 EXTERNAL-PARMS, 05 PARM-DATE PIC X(10).
  private final CobRecord externalParms = new CobRecord(10);
  private final Field parmDate = Field.alpha(externalParms, 0, 10);

  // ---------------------------------------------------------------- files (SELECT ... ASSIGN)

  private final Path tcatbalfPath = assigned("TCATBALF");
  private final Path xreffilePath = assigned("XREFFILE");
  private final Path acctfilePath = assigned("ACCTFILE");
  private final Path discgrpPath = assigned("DISCGRP");
  private final Path transactPath = assigned("TRANSACT");
  private final Path acctoutPath = assigned("ACCTOUT");

  private IndexedFile tcatbalFile; // ACCESS SEQUENTIAL, RECORD KEY FD-TRAN-CAT-KEY
  private IndexedFile xrefFile; // ACCESS RANDOM, ALTERNATE RECORD KEY FD-XREF-ACCT-ID (unique)
  private IndexedFile discgrpFile; // ACCESS RANDOM, RECORD KEY FD-DISCGRP-KEY
  private IndexedFile accountFile; // ACCESS RANDOM, OPEN I-O
  private FixedWriter transactFile; // ORGANIZATION SEQUENTIAL, OPEN OUTPUT

  /** PARM-DATE is the command line, as the driver's ACCEPT ... FROM COMMAND-LINE reads it. */
  Cbact04c(String[] args) {
    parmDate.moveAlpha(String.join(" ", args));
    wsLastAcctNum.moveSpaces(); // VALUE SPACES
    wsFirstTime.moveAlpha("Y"); // VALUE 'Y'
    wsRecordCount.moveLiteral("0"); // VALUE 0
    wsTranidSuffix.moveLiteral("0"); // VALUE 0
  }

  /** Entry point: {@code args[0]} is PARM-DATE. Exits with 16 on the abend path. */
  public static void main(String[] args) throws IOException {
    new Cbact04c(args).procedureDivision();
  }

  /** The environment variable named like the ASSIGN name, or the name itself, as libcob does. */
  private static Path assigned(String name) {
    String value = System.getenv(name);
    return Path.of(value == null || value.isEmpty() ? name : value);
  }

  // ---------------------------------------------------------------- PROCEDURE DIVISION

  void procedureDivision() throws IOException {
    Display.line("START OF EXECUTION OF PROGRAM CBACT04C");
    tcatbalfOpen();
    xreffileOpen();
    discgrpOpen();
    acctfileOpen();
    tranfileOpen();

    while (endOfFile != 'Y') { // PERFORM UNTIL END-OF-FILE = 'Y'
      if (endOfFile == 'N') {
        tcatbalfGetNext();
        if (endOfFile == 'N') {
          wsRecordCount.store(wsRecordCount.value().add(BigDecimal.ONE));
          Display.line(tranCatBalRecord);
          // RULE R1: control break. A new account id (compared as 11 characters) first updates
          // the previous account, then loads the new account and its card cross-reference.
          if (!trancatAcctId.text().equals(wsLastAcctNum.text())) {
            if (!wsFirstTime.text().equals("Y")) {
              updateAccount();
            } else {
              wsFirstTime.moveAlpha("N");
            }
            wsTotalInt.moveLiteral("0");
            wsLastAcctNum.moveAlpha(trancatAcctId.text());
            fdAcctId.moveZoned(trancatAcctId);
            getAcctData();
            fdXrefAcctId.moveZoned(trancatAcctId);
            getXrefData();
          }
          fdDisAcctGroupId.moveAlpha(acctGroupId.text());
          fdDisTranCatCd.moveZoned(trancatCd);
          fdDisTranTypeCd.moveAlpha(trancatTypeCd.text());
          getInterestRate();
          // RULE R2: a zero rate writes no transaction (numeric comparison: 0.00 = 0).
          if (disIntRate.value().signum() != 0) {
            computeInterest();
            computeFees();
          }
        }
      } else {
        // RULE R3: last-account quirk. The loop ends as soon as END-OF-FILE is 'Y', so this
        // branch never runs and the last account is never updated (fact 6). Kept as written.
        updateAccount();
      }
    }

    tcatbalfClose();
    xreffileClose();
    discgrpClose();
    acctfileClose();
    tranfileClose();
    Display.line("END OF EXECUTION OF PROGRAM CBACT04C");
  }

  /** 0000-TCATBALF-OPEN. */
  private void tcatbalfOpen() throws IOException {
    applResult = 8;
    tcatbalfStatus = openInputStatus(tcatbalfPath);
    if (tcatbalfStatus.equals("00")) {
      tcatbalFile = IndexedFile.load(tcatbalfPath, 50, 0, 17);
      applResult = 0;
    } else {
      applResult = 12;
    }
    if (applResult != 0) {
      Display.line("ERROR OPENING TRANSACTION CATEGORY BALANCE");
      ioStatus = tcatbalfStatus;
      displayIoStatus();
      abendProgram();
    }
  }

  /** 0100-XREFFILE-OPEN. */
  private void xreffileOpen() throws IOException {
    applResult = 8;
    xreffileStatus = openInputStatus(xreffilePath);
    if (xreffileStatus.equals("00")) {
      xrefFile = IndexedFile.load(xreffilePath, 50, 0, 16, 25, 11, false);
      applResult = 0;
    } else {
      applResult = 12;
    }
    if (applResult != 0) {
      Display.line("ERROR OPENING CROSS REF FILE", xreffileStatus);
      ioStatus = xreffileStatus;
      displayIoStatus();
      abendProgram();
    }
  }

  /** 0200-DISCGRP-OPEN. */
  private void discgrpOpen() throws IOException {
    applResult = 8;
    discgrpStatus = openInputStatus(discgrpPath);
    if (discgrpStatus.equals("00")) {
      discgrpFile = IndexedFile.load(discgrpPath, 50, 0, 16);
      applResult = 0;
    } else {
      applResult = 12;
    }
    if (applResult != 0) {
      Display.line("ERROR OPENING DALY REJECTS FILE");
      ioStatus = discgrpStatus;
      displayIoStatus();
      abendProgram();
    }
  }

  /** 0300-ACCTFILE-OPEN (OPEN I-O). */
  private void acctfileOpen() throws IOException {
    applResult = 8;
    acctfileStatus = openInputStatus(acctfilePath);
    if (acctfileStatus.equals("00")) {
      accountFile = IndexedFile.load(acctfilePath, 300, 0, 11);
      applResult = 0;
    } else {
      applResult = 12;
    }
    if (applResult != 0) {
      Display.line("ERROR OPENING ACCOUNT MASTER FILE");
      ioStatus = acctfileStatus;
      displayIoStatus();
      abendProgram();
    }
  }

  /** 0400-TRANFILE-OPEN (OPEN OUTPUT). */
  private void tranfileOpen() {
    applResult = 8;
    try {
      transactFile = new FixedWriter(transactPath, 350);
      tranfileStatus = "00";
    } catch (IOException e) {
      tranfileStatus = "30";
    }
    if (tranfileStatus.equals("00")) {
      applResult = 0;
    } else {
      applResult = 12;
    }
    if (applResult != 0) {
      Display.line("ERROR OPENING TRANSACTION FILE");
      ioStatus = tranfileStatus;
      displayIoStatus();
      abendProgram();
    }
  }

  /** 1000-TCATBALF-GET-NEXT: READ TCATBAL-FILE INTO TRAN-CAT-BAL-RECORD. */
  private void tcatbalfGetNext() {
    tcatbalfStatus = tcatbalFile.next(tranCatBalRecord);
    if (tcatbalfStatus.equals("00")) {
      applResult = 0;
    } else if (tcatbalfStatus.equals("10")) {
      applResult = 16;
    } else {
      applResult = 12;
    }
    if (applResult != 0) {
      if (applResult == 16) {
        endOfFile = 'Y';
      } else {
        Display.line("ERROR READING TRANSACTION CATEGORY FILE");
        ioStatus = tcatbalfStatus;
        displayIoStatus();
        abendProgram();
      }
    }
  }

  /** 1050-UPDATE-ACCOUNT. */
  private void updateAccount() {
    // RULE R4: ADD WS-TOTAL-INT TO ACCT-CURR-BAL (S9(10)V99: high-order digits dropped).
    acctCurrBal.store(acctCurrBal.value().add(wsTotalInt.value()));
    // RULE R5: reset the cycle credit and debit, then REWRITE the account.
    acctCurrCycCredit.moveLiteral("0");
    acctCurrCycDebit.moveLiteral("0");
    fdAcctfileRec.copyFrom(accountRecord); // REWRITE FD-ACCTFILE-REC FROM ACCOUNT-RECORD
    acctfileStatus = accountFile.rewrite(fdAcctfileRec);
    if (acctfileStatus.equals("00")) {
      applResult = 0;
    } else {
      applResult = 12;
    }
    if (applResult != 0) {
      Display.line("ERROR RE-WRITING ACCOUNT FILE");
      ioStatus = acctfileStatus;
      displayIoStatus();
      abendProgram();
    }
  }

  /** 1100-GET-ACCT-DATA: READ ACCOUNT-FILE INTO ACCOUNT-RECORD. */
  private void getAcctData() {
    acctfileStatus = accountFile.read(fdAcctId.bytes(), accountRecord);
    if (acctfileStatus.equals("23")) { // INVALID KEY
      Display.line("ACCOUNT NOT FOUND: ", fdAcctId.bytes());
    }
    if (acctfileStatus.equals("00")) {
      applResult = 0;
    } else {
      applResult = 12;
    }
    if (applResult != 0) {
      Display.line("ERROR READING ACCOUNT FILE");
      ioStatus = acctfileStatus;
      displayIoStatus();
      abendProgram();
    }
  }

  /** 1110-GET-XREF-DATA: READ XREF-FILE INTO CARD-XREF-RECORD KEY IS FD-XREF-ACCT-ID. */
  private void getXrefData() {
    xreffileStatus = xrefFile.readAlt(fdXrefAcctId.bytes(), cardXrefRecord);
    if (xreffileStatus.equals("23")) { // INVALID KEY
      Display.line("ACCOUNT NOT FOUND: ", fdXrefAcctId.bytes());
    }
    if (xreffileStatus.equals("00")) {
      applResult = 0;
    } else {
      applResult = 12;
    }
    if (applResult != 0) {
      Display.line("ERROR READING XREF FILE");
      ioStatus = xreffileStatus;
      displayIoStatus();
      abendProgram();
    }
  }

  /** 1200-GET-INTEREST-RATE: READ DISCGRP-FILE INTO DIS-GROUP-RECORD. */
  private void getInterestRate() {
    discgrpStatus = discgrpFile.read(fdDiscgrpKey.bytes(), disGroupRecord);
    if (discgrpStatus.equals("23")) { // INVALID KEY
      Display.line("DISCLOSURE GROUP RECORD MISSING");
      Display.line("TRY WITH DEFAULT GROUP CODE");
    }
    if (discgrpStatus.equals("00") || discgrpStatus.equals("23")) {
      applResult = 0;
    } else {
      applResult = 12;
    }
    if (applResult != 0) {
      Display.line("ERROR READING DISCLOSURE GROUP FILE");
      ioStatus = discgrpStatus;
      displayIoStatus();
      abendProgram();
    }
    // RULE R6: no rate for (group, type, category): retry with group DEFAULT.
    if (discgrpStatus.equals("23")) {
      fdDisAcctGroupId.moveAlpha("DEFAULT");
      getDefaultIntRate();
    }
  }

  /** 1200-A-GET-DEFAULT-INT-RATE. A missing DEFAULT row abends (rc 16). */
  private void getDefaultIntRate() {
    discgrpStatus = discgrpFile.read(fdDiscgrpKey.bytes(), disGroupRecord);
    if (discgrpStatus.equals("00")) {
      applResult = 0;
    } else {
      applResult = 12;
    }
    if (applResult != 0) {
      Display.line("ERROR READING DEFAULT DISCLOSURE GROUP");
      ioStatus = discgrpStatus;
      displayIoStatus();
      abendProgram();
    }
  }

  /** 1300-COMPUTE-INTEREST. */
  private void computeInterest() {
    // RULE R7: COMPUTE WS-MONTHLY-INT = (TRAN-CAT-BAL * DIS-INT-RATE) / 1200, no ROUNDED:
    // truncated toward zero to 2 decimals, high-order digits beyond S9(9) dropped.
    wsMonthlyInt.store(Num.div(tranCatBal.value().multiply(disIntRate.value()), TWELVE_HUNDRED));
    // RULE R8: ADD WS-MONTHLY-INT TO WS-TOTAL-INT (S9(9)V99: high-order digits dropped).
    wsTotalInt.store(wsTotalInt.value().add(wsMonthlyInt.value()));
    writeTx();
  }

  /** 1300-B-WRITE-TX. */
  private void writeTx() {
    wsTranidSuffix.store(wsTranidSuffix.value().add(BigDecimal.ONE));
    // RULE R9: TRAN-ID is PARM-DATE followed by the 6-digit suffix.
    tranId.string(parmDate.text(), wsTranidSuffix.text());
    tranTypeCd.moveAlpha("01");
    tranCatCd.moveLiteral("05"); // MOVE '05' TO TRAN-CAT-CD (PIC 9(4)): 0005
    tranSource.moveAlpha("System");
    // RULE R10: STRING leaves the rest of TRAN-DESC as it was (low-values, fact 5).
    tranDesc.string("Int. for a/c ", acctId.text());
    tranAmt.moveZoned(wsMonthlyInt); // MOVE keeps the sign as stored, even -0 (fact 14)
    tranMerchantId.moveLiteral("0");
    tranMerchantName.moveSpaces();
    tranMerchantCity.moveSpaces();
    tranMerchantZip.moveSpaces();
    tranCardNum.moveAlpha(xrefCardNum.text());
    getDb2FormatTimestamp();
    tranOrigTs.moveAlpha(db2FormatTs);
    tranProcTs.moveAlpha(db2FormatTs);
    // RULE R11: WRITE FD-TRANFILE-REC FROM TRAN-RECORD.
    try {
      transactFile.write(tranRecord);
      tranfileStatus = "00";
    } catch (IOException e) {
      tranfileStatus = "30";
    }
    if (tranfileStatus.equals("00")) {
      applResult = 0;
    } else {
      applResult = 12;
    }
    if (applResult != 0) {
      Display.line("ERROR WRITING TRANSACTION RECORD");
      ioStatus = tranfileStatus;
      displayIoStatus();
      abendProgram();
    }
  }

  /** 1400-COMPUTE-FEES: an empty paragraph in CardDemo ("to be implemented"). */
  private void computeFees() {}

  // 9000-TCATBALF-CLOSE to 9400-TRANFILE-CLOSE. The input files are in memory, so closing
  // them cannot fail; only the two outputs do real work.

  /** 9000-TCATBALF-CLOSE. */
  private void tcatbalfClose() {
    tcatbalfStatus = "00";
  }

  /** 9100-XREFFILE-CLOSE. */
  private void xreffileClose() {
    xreffileStatus = "00";
  }

  /** 9200-DISCGRP-CLOSE. */
  private void discgrpClose() {
    discgrpStatus = "00";
  }

  /** 9300-ACCTFILE-CLOSE: the account file as it stands goes to ACCTOUT. */
  private void acctfileClose() throws IOException {
    accountFile.writeFixed(acctoutPath);
    acctfileStatus = "00";
  }

  /** 9400-TRANFILE-CLOSE. */
  private void tranfileClose() throws IOException {
    transactFile.close();
    tranfileStatus = "00";
  }

  /** Z-GET-DB2-FORMAT-TIMESTAMP: FUNCTION CURRENT-DATE as YYYY-MM-DD-HH.MM.SS.cc0000. */
  private void getDb2FormatTimestamp() {
    LocalDateTime now = LocalDateTime.now();
    db2FormatTs =
        String.format(
            "%04d-%02d-%02d-%02d.%02d.%02d.%02d0000",
            now.getYear(),
            now.getMonthValue(),
            now.getDayOfMonth(),
            now.getHour(),
            now.getMinute(),
            now.getSecond(),
            now.getNano() / 10_000_000);
  }

  /**
   * 9999-ABEND-PROGRAM: CALL 'CEE3ABD' displays the ABEND line and ends the run with rc 16. The
   * outputs keep what was written so far: the transactions, and the account file with its rewrites.
   */
  private void abendProgram() {
    Display.line("ABENDING PROGRAM");
    abcode = 999; // MOVE 0 TO TIMING has no observable effect: the stub ignores it
    // ponytail: an abend before ACCTFILE is open leaves ACCTOUT unwritten (reported as empty);
    // the COBOL harness would unload the untouched input. Only reachable on unreadable inputs.
    Abend.cee3abd(
        abcode,
        () -> {
          if (transactFile != null) {
            transactFile.close();
          }
        },
        () -> {
          if (accountFile != null) {
            accountFile.writeFixed(acctoutPath);
          }
        });
  }

  /** 9910-DISPLAY-IO-STATUS. */
  private void displayIoStatus() {
    Display.line("FILE STATUS IS: NNNN", ioStatus04(ioStatus));
  }

  /**
   * IO-STATUS-04 as 9910-DISPLAY-IO-STATUS builds it: {@code 00} and the two status digits, or, for
   * a non-numeric status or one starting with 9, the first byte followed by the second byte's code
   * (moved through a binary halfword) as three digits.
   */
  static String ioStatus04(String ioStatus) {
    char stat1 = ioStatus.charAt(0);
    char stat2 = ioStatus.charAt(1);
    boolean numeric = stat1 >= '0' && stat1 <= '9' && stat2 >= '0' && stat2 <= '9';
    if (!numeric || stat1 == '9') {
      return stat1 + String.format("%03d", (stat2 & 0xFF) % 1000);
    }
    return "00" + ioStatus;
  }

  /** OPEN status for an input file: 00, or 35 when it does not exist. */
  private static String openInputStatus(Path path) {
    return Files.isRegularFile(path) ? "00" : "35";
  }
}
