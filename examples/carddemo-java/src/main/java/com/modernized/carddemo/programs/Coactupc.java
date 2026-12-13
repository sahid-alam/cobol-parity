package com.modernized.carddemo.programs;

import com.cobolparity.platform.*;
import com.cobolparity.runtime.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

public final class Coactupc implements CobolProgram {

    public Coactupc() { }

    // ------------------------------------------------------------------
    // Literals
    // ------------------------------------------------------------------
    private static final String LIT_THISPGM = "COACTUPC";
    private static final String LIT_THISTRANID = "CAUP";
    private static final String LIT_THISMAPSET = "COACTUP";
    private static final String LIT_THISMAP = "CACTUPA";
    private static final String LIT_MENUPGM = "COMEN01C";
    private static final String LIT_MENUTRANID = "CM00";
    private static final String LIT_CCLISTMAPSET = "COCRDLI";
    private static final String LIT_ACCTFILENAME = "ACCTDAT";
    private static final String LIT_CUSTFILENAME = "CUSTDAT";
    private static final String LIT_CARDXREFNAME_ACCT_PATH = "CXACAIX";

    private static final String CCDA_TITLE01 = "      AWS Mainframe Modernization       ";
    private static final String CCDA_TITLE02 = "              CardDemo                  ";

    private static final String MSG_FOUND = "Details of selected account shown above";
    private static final String MSG_PROMPT_KEYS = "Enter or update id of account to update";
    private static final String MSG_PROMPT_CHANGES = "Update account details presented above.";
    private static final String MSG_PROMPT_CONFIRM = "Changes validated.Press F5 to save";
    private static final String MSG_CONFIRM_SUCCESS = "Changes committed to database";
    private static final String MSG_INFORM_FAILURE = "Changes unsuccessful. Please try again";
    private static final String MSG_NO_INPUT = "No input received";
    private static final String MSG_NO_CHANGES = "No change detected with respect to values fetched.";
    private static final String MSG_PROMPT_ACCT = "Account number not provided";
    private static final String MSG_LOCK_ACCT = "Could not lock account record for update";
    private static final String MSG_LOCK_CUST = "Could not lock customer record for update";
    private static final String MSG_DATA_CHANGED = "Record changed by some one else. Please review";
    private static final String MSG_UPD_FAILED = "Update of record failed";
    private static final String MSG_NOFIND_ACCTDAT = "Did not find this account in account master file";
    private static final String MSG_NOFIND_CUSTDAT = "Did not find associated customer in master file";

    // BMS attribute / colour constants
    private static final char DFHBMPRF = '/';
    private static final char DFHBMFSE = 'I';
    private static final char DFHBMASB = '8';
    private static final char DFHBMDAR = '<';
    private static final char DFHRED = '2';
    private static final char DFHDFCOL = '\0';

    // ------------------------------------------------------------------
    // Layout offsets: WS-THIS-PROGCOMMAREA (873 bytes)
    // ------------------------------------------------------------------
    private static final int OLD = 1;
    private static final int NEW = 437;
    private static final int PG_LEN = 873;
    private static final int A_ID = 0, A_STATUS = 11, A_BAL = 12, A_CRED = 24, A_CASH = 36;
    private static final int A_OPEN = 48, A_EXP = 56, A_REIS = 64, A_CYCCR = 72, A_CYCDB = 84, A_GROUP = 96;
    private static final int C_ID = 106, C_FN = 115, C_MN = 140, C_LN = 165, C_A1 = 190, C_A2 = 240, C_A3 = 290;
    private static final int C_ST = 340, C_CTRY = 342, C_ZIP = 345, C_PH1 = 355, C_PH2 = 370, C_SSN = 385;
    private static final int C_GOVT = 394, C_DOB = 414, C_EFT = 422, C_PRI = 432, C_FICO = 433;

    // ACCOUNT-RECORD offsets
    private static final int R_ID = 0, R_STATUS = 11, R_BAL = 12, R_CRED = 24, R_CASH = 36, R_OPEN = 48,
            R_EXP = 58, R_REIS = 68, R_CYCCR = 78, R_CYCDB = 90, R_GROUP = 112;
    private static final int U_GROUP = 102;
    // CUSTOMER-RECORD offsets
    private static final int K_ID = 0, K_FN = 9, K_MN = 34, K_LN = 59, K_A1 = 84, K_A2 = 134, K_A3 = 184,
            K_ST = 234, K_CTRY = 236, K_ZIP = 239, K_PH1 = 249, K_PH2 = 264, K_SSN = 279, K_GOVT = 288,
            K_DOB = 308, K_EFT = 318, K_PRI = 328, K_FICO = 329;

    // non-key flag indexes
    private static final int F_STATUS = 0, F_CRED = 1, F_CASH = 2, F_BAL = 3, F_CYCCR = 4, F_CYCDB = 5,
            F_DOB = 6, F_FICO = 9, F_OPEN = 10, F_EXP = 13, F_REIS = 16, F_FIRST = 19, F_MIDDLE = 20,
            F_LAST = 21, F_ADDR1 = 22, F_ADDR2 = 23, F_CITY = 24, F_STATE = 25, F_ZIP = 26, F_COUNTRY = 27,
            F_PH1 = 28, F_PH2 = 31, F_EFT = 34, F_PRI = 35, F_NK = 36;
    private static final String[] NK_FIELD = {
        "ACSTTUS", "ACRDLIM", "ACSHLIM", "ACURBAL", "ACRCYCR", "ACRCYDB",
        "DOBYEAR", "DOBMON", "DOBDAY", "ACSTFCO",
        "OPNYEAR", "OPNMON", "OPNDAY", "EXPYEAR", "EXPMON", "EXPDAY", "RISYEAR", "RISMON", "RISDAY",
        "ACSFNAM", "ACSMNAM", "ACSLNAM", "ACSADL1", "ACSADL2", "ACSCITY", "ACSSTTE", "ACSZIPC", "ACSCTRY",
        "ACSPH1A", "ACSPH1B", "ACSPH1C", "ACSPH2A", "ACSPH2B", "ACSPH2C", "ACSEFTC", "ACSPFLG"};
    private static final String[] SSN_FIELD = {"ACTSSN1", "ACTSSN2", "ACTSSN3"};

    // ------------------------------------------------------------------
    // Map field lengths
    // ------------------------------------------------------------------
    private static final LinkedHashMap<String, Integer> FIELD_LEN = new LinkedHashMap<>();
    private static final Set<String> AREA_CODES = new HashSet<>();
    private static final Set<String> STATE_CODES = new HashSet<>();
    private static final Set<String> STATE_ZIP = new HashSet<>();

    static {
        Object[] f = {
            "TRNNAME", 4, "TITLE01", 40, "CURDATE", 8, "PGMNAME", 8, "TITLE02", 40, "CURTIME", 8,
            "ACCTSID", 11, "ACSTTUS", 1, "OPNYEAR", 4, "OPNMON", 2, "OPNDAY", 2, "ACRDLIM", 15,
            "EXPYEAR", 4, "EXPMON", 2, "EXPDAY", 2, "ACSHLIM", 15, "RISYEAR", 4, "RISMON", 2, "RISDAY", 2,
            "ACURBAL", 15, "ACRCYCR", 15, "AADDGRP", 10, "ACRCYDB", 15, "ACSTNUM", 9, "ACTSSN1", 3,
            "ACTSSN2", 2, "ACTSSN3", 4, "DOBYEAR", 4, "DOBMON", 2, "DOBDAY", 2, "ACSTFCO", 3,
            "ACSFNAM", 25, "ACSMNAM", 25, "ACSLNAM", 25, "ACSADL1", 50, "ACSSTTE", 2, "ACSADL2", 50,
            "ACSZIPC", 5, "ACSCITY", 50, "ACSCTRY", 3, "ACSPH1A", 3, "ACSPH1B", 3, "ACSPH1C", 4,
            "ACSGOVT", 20, "ACSPH2A", 3, "ACSPH2B", 3, "ACSPH2C", 4, "ACSEFTC", 10, "ACSPFLG", 1,
            "INFOMSG", 45, "ERRMSG", 78, "FKEYS", 21, "FKEY05", 7, "FKEY12", 10};
        for (int i = 0; i < f.length; i += 2) FIELD_LEN.put((String) f[i], (Integer) f[i + 1]);

        String[] areas = {
            "201 202 203 204 205 206 207 208 209 210 212 213 214 215 216 217 218 219 220 223 224 225 226 228 229 231 234 236 239 240 242 246 248 249 250 251 252 253 254 256 260 262 264 267 268 269 270 272 276 279 281 284 289",
            "301 302 303 304 305 306 307 308 309 310 312 313 314 315 316 317 318 319 320 321 323 325 326 330 331 332 334 336 337 339 340 341 343 345 346 347 351 352 360 361 364 365 367 368 380 385 386",
            "401 402 403 404 405 406 407 408 409 410 412 413 414 415 416 417 418 419 423 424 425 430 431 432 434 435 437 438 440 441 442 443 445 447 448 450 458 463 464 469 470 473 474 475 478 479 480 484",
            "501 502 503 504 505 506 507 508 509 510 512 513 514 515 516 517 518 519 520 530 531 534 539 540 541 548 551 559 561 562 563 564 567 570 571 572 573 574 575 579 580 581 582 585 586 587",
            "601 602 603 604 605 606 607 608 609 610 612 613 614 615 616 617 618 619 620 623 626 628 629 630 631 636 639 640 641 646 647 649 650 651 656 657 658 659 660 661 662 664 667 669 670 671 672 678 680 681 682 683 684 689",
            "701 702 703 704 705 706 707 708 709 712 713 714 715 716 717 718 719 720 721 724 725 726 727 731 732 734 737 740 742 743 747 753 754 757 758 760 762 763 765 767 769 770 771 772 773 774 775 778 779 780 781 782 784 785 786 787",
            "801 802 803 804 805 806 807 808 809 810 812 813 814 815 816 817 818 819 820 825 826 828 829 830 831 832 838 839 840 843 845 847 848 849 850 854 856 857 858 859 860 862 863 864 865 867 868 869 870 872 873 876 878",
            "901 902 903 904 905 906 907 908 909 910 912 913 914 915 916 917 918 919 920 925 928 929 930 931 934 936 937 938 939 940 941 943 945 947 948 949 951 952 954 956 959 970 971 972 973 978 979 980 983 984 985 986 989"};
        for (String a : areas) AREA_CODES.addAll(Arrays.asList(a.split(" ")));

        String st = "AL AK AZ AR CA CO CT DE FL GA HI ID IL IN IA KS KY LA ME MD MA MI MN MS MO MT NE NV NH NJ NM NY NC ND OH OK OR PA RI SC SD TN TX UT VT VA WA WV WI WY DC AS GU MP PR VI";
        STATE_CODES.addAll(Arrays.asList(st.split(" ")));

        String sz = "AA34 AE90 AE91 AE92 AE93 AE94 AE95 AE96 AE97 AE98 AK99 AL35 AL36 AP96 AR71 AR72 AS96 AZ85 AZ86 "
            + "CA90 CA91 CA92 CA93 CA94 CA95 CA96 CO80 CO81 CT60 CT61 CT62 CT63 CT64 CT65 CT66 CT67 CT68 CT69 "
            + "DC20 DC56 DC88 DE19 FL32 FL33 FL34 FM96 GA30 GA31 GA39 GU96 HI96 IA50 IA51 IA52 ID83 IL60 IL61 IL62 "
            + "IN46 IN47 KS66 KS67 KY40 KY41 KY42 LA70 LA71 MA10 MA11 MA12 MA13 MA14 MA15 MA16 MA17 MA18 MA19 MA20 "
            + "MA21 MA22 MA23 MA24 MA25 MA26 MA27 MA55 MD20 MD21 ME39 ME40 ME41 ME42 ME43 ME44 ME45 ME46 ME47 ME48 ME49 "
            + "MH96 MI48 MI49 MN55 MN56 MO63 MO64 MO65 MO72 MP96 MS38 MS39 MT59 NC27 NC28 ND58 NE68 NE69 "
            + "NH30 NH31 NH32 NH33 NH34 NH35 NH36 NH37 NH38 NJ70 NJ71 NJ72 NJ73 NJ74 NJ75 NJ76 NJ77 NJ78 NJ79 NJ80 "
            + "NJ81 NJ82 NJ83 NJ84 NJ85 NJ86 NJ87 NJ88 NJ89 NM87 NM88 NV88 NV89 NY50 NY54 NY63 NY10 NY11 NY12 NY13 NY14 "
            + "OH43 OH44 OH45 OK73 OK74 OR97 PA15 PA16 PA17 PA18 PA19 PW96 RI28 RI29 SC29 SD57 TN37 TN38 "
            + "TX73 TX75 TX76 TX77 TX78 TX79 TX88 UT84 VA20 VA22 VA23 VA24 VI80 VI82 VI83 VI84 VI85 "
            + "VT50 VT51 VT52 VT53 VT54 VT56 VT57 VT58 VT59 WA98 WA99 WI53 WI54 WV24 WV25 WV26 WY82 WY83";
        STATE_ZIP.addAll(Arrays.asList(sz.split(" ")));
        for (int i = 60; i <= 79; i++) STATE_ZIP.add("PR" + i);
        for (int i = 90; i <= 98; i++) STATE_ZIP.add("PR" + i);
    }

    // ------------------------------------------------------------------
    // Working storage
    // ------------------------------------------------------------------
    private CicsContext cics;
    private boolean ended;

    private final CobRecord cd = new CobRecord(160);        // CARDDEMO-COMMAREA
    private final CobRecord pg = new CobRecord(PG_LEN);     // WS-THIS-PROGCOMMAREA
    private final CobRecord acct = new CobRecord(300);      // ACCOUNT-RECORD
    private final CobRecord cust = new CobRecord(500);      // CUSTOMER-RECORD
    private final CobRecord xref = new CobRecord(50);       // CARD-XREF-RECORD

    // CC-WORK-AREA
    private String ccardAid;
    private String ccAcctId;
    private String ccardErrorMsg;
    private String ccardNextProg, ccardNextMapset, ccardNextMap;

    // WS-MISC-STORAGE
    private int respCd, reasCd;
    private String wsTranid;
    private String editVarName;
    private String editDate;
    private final char[] df = new char[3];
    private final char[] nk = new char[F_NK];
    private final char[] ssnFlg = new char[3];
    private char changedFlag, inputFlag, acctFilter, custFilter, foundAcct, foundCust;
    private String retMsg, infoMsg;
    private String newCreditLimitX, newCashCreditLimitX, newCurrBalX, newCycCreditX, newCycDebitX;
    private String ridAcctX, ridCustX;
    private String abendCode, abendCulprit, abendReason, abendMsg;

    private Map<String, String> in = new HashMap<>();
    private final LinkedHashMap<String, String> out = new LinkedHashMap<>();
    private final Map<String, Character> attr = new HashMap<>();
    private final Map<String, Character> color = new HashMap<>();
    private String cursor;

    // ------------------------------------------------------------------
    // Generic helpers
    // ------------------------------------------------------------------
    private static String low(int n) { return "\0".repeat(n); }

    private static String sp(int n) { return " ".repeat(n); }

    private static String pad(String s, int n) {
        if (s == null) s = "";
        if (s.length() >= n) return s.substring(0, n);
        return s + " ".repeat(n - s.length());
    }

    private static boolean isAllSpaces(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) != ' ') return false;
        return true;
    }

    private static boolean isAllLow(String s) {
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) != '\0') return false;
        return true;
    }

    private static boolean blank(String s) { return isAllSpaces(s) || isAllLow(s); }

    private static boolean isNumeric(String s) {
        if (s.isEmpty()) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    private static long num(String s) {
        long v = 0;
        for (int i = 0; i < s.length(); i++) v = v * 10 + (s.charAt(i) & 0x0F) % 10;
        return v;
    }

    private static String trimSp(String s) {
        int b = 0, e = s.length();
        while (b < e && s.charAt(b) == ' ') b++;
        while (e > b && s.charAt(e - 1) == ' ') e--;
        return s.substring(b, e);
    }

    private static boolean cobEq(String a, String b) {
        int n = Math.max(a.length(), b.length());
        return pad(a, n).equals(pad(b, n));
    }

    private static boolean eq(String field, String literal) { return cobEq(field, literal); }

    private static String upper(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) sb.append(Character.toUpperCase(s.charAt(i)));
        return sb.toString();
    }

    private static String lower(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) sb.append(Character.toLowerCase(s.charAt(i)));
        return sb.toString();
    }

    private static boolean teq(String a, String b) { return cobEq(upper(trimSp(a)), upper(trimSp(b))); }

    private static byte[] latin(String s) { return s.getBytes(StandardCharsets.ISO_8859_1); }

    private static String zeroFmt(int v) { return pad(String.format("%09d", Math.abs(v)), 10); }

    private static boolean letterOrSpace(char c, boolean digits) {
        return c == ' ' || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (digits && c >= '0' && c <= '9');
    }

    private static boolean onlyChars(String s, boolean digits) {
        for (int i = 0; i < s.length(); i++) if (!letterOrSpace(s.charAt(i), digits)) return false;
        return true;
    }

    private BigDecimal zg(CobRecord r, int off) {
        try {
            return r.getZoned(off, 12, 2, true);
        } catch (RuntimeException e) {
            return BigDecimal.ZERO;
        }
    }

    private static BigDecimal parseNumval(String s, boolean cur) {
        int n = s.length(), i = 0;
        while (i < n && s.charAt(i) == ' ') i++;
        int sign = 1;
        boolean lead = false;
        if (i < n && (s.charAt(i) == '+' || s.charAt(i) == '-')) {
            lead = true;
            if (s.charAt(i) == '-') sign = -1;
            i++;
            while (i < n && s.charAt(i) == ' ') i++;
        }
        if (cur && i < n && s.charAt(i) == '$') {
            i++;
            while (i < n && s.charAt(i) == ' ') i++;
        }
        StringBuilder ip = new StringBuilder(), fp = new StringBuilder();
        boolean dot = false;
        while (i < n) {
            char ch = s.charAt(i);
            if (ch >= '0' && ch <= '9') {
                (dot ? fp : ip).append(ch);
            } else if (ch == '.' && !dot) {
                dot = true;
            } else if (cur && ch == ',' && !dot && ip.length() > 0) {
                // thousands separator
            } else {
                break;
            }
            i++;
        }
        if (ip.length() + fp.length() == 0) return null;
        while (i < n && s.charAt(i) == ' ') i++;
        if (i < n && !lead) {
            char ch = s.charAt(i);
            if (ch == '+') {
                i++;
            } else if (ch == '-') {
                sign = -1;
                i++;
            } else if (i + 1 < n && Character.toUpperCase(ch) == 'C' && Character.toUpperCase(s.charAt(i + 1)) == 'R') {
                sign = -1;
                i += 2;
            } else if (i + 1 < n && Character.toUpperCase(ch) == 'D' && Character.toUpperCase(s.charAt(i + 1)) == 'B') {
                sign = -1;
                i += 2;
            }
            while (i < n && s.charAt(i) == ' ') i++;
        }
        if (i < n) return null;
        BigDecimal v = new BigDecimal((ip.length() == 0 ? "0" : ip.toString()) + "." + (fp.length() == 0 ? "0" : fp.toString()));
        return sign < 0 ? v.negate() : v;
    }

    private static String fmtCurrency(BigDecimal v) {
        boolean neg = v.signum() < 0;
        BigDecimal a = v.abs().setScale(2, RoundingMode.DOWN);
        String digits = a.unscaledValue().toString();
        if (digits.length() > 11) digits = digits.substring(digits.length() - 11);
        digits = "0".repeat(11 - digits.length()) + digits;
        String ip = digits.substring(0, 9), fp = digits.substring(9);
        StringBuilder sb = new StringBuilder();
        sb.append(neg ? '-' : '+');
        boolean sup = true;
        for (int i = 0; i < 9; i++) {
            if (i == 3 || i == 6) sb.append(sup ? ' ' : ',');
            char ch = ip.charAt(i);
            if (sup && ch == '0') {
                sb.append(' ');
            } else {
                sup = false;
                sb.append(ch);
            }
        }
        sb.append('.').append(fp);
        return sb.toString();
    }

    // commarea / program commarea accessors
    private String cdStr(int off, int len) { return cd.getAlpha(off, len); }

    private void cdPut(int off, int len, String s) { cd.putAlpha(off, len, s); }

    private String og(int rel, int len) { return pg.getAlpha(OLD + rel, len); }

    private String ng(int rel, int len) { return pg.getAlpha(NEW + rel, len); }

    private void os(int rel, int len, String v) { pg.putAlpha(OLD + rel, len, v); }

    private void ns(int rel, int len, String v) { pg.putAlpha(NEW + rel, len, v); }

    private char action() { return pg.getAlpha(0, 1).charAt(0); }

    private void setAction(char c) { pg.putAlpha(0, 1, String.valueOf(c)); }

    // 88-levels
    private boolean notFetched() { char c = action(); return c == '\0' || c == ' '; }
    private boolean showDetails() { return action() == 'S'; }
    private boolean changesMade() { char c = action(); return c == 'E' || c == 'N' || c == 'C' || c == 'L' || c == 'F'; }
    private boolean changesNotOk() { return action() == 'E'; }
    private boolean okNotConfirmed() { return action() == 'N'; }
    private boolean okayedAndDone() { return action() == 'C'; }
    private boolean changesFailed() { char c = action(); return c == 'L' || c == 'F'; }
    private boolean lockError() { return action() == 'L'; }
    private boolean butFailed() { return action() == 'F'; }
    private boolean pgmEnter() { return cdStr(33, 1).equals("0"); }
    private boolean pgmReenter() { return cdStr(33, 1).equals("1"); }
    private boolean aidIs(String a) { return ccardAid.equals(a); }
    private boolean retOff() { return isAllSpaces(retMsg); }
    private boolean noChangesDetected() { return eq(retMsg, MSG_NO_CHANGES); }

    private void inputError() { inputFlag = '1'; }

    private void msgIfOff(String s) { if (retOff()) retMsg = pad(s, 75); }

    private String vn() { return trimSp(editVarName); }

    private void setVar(String s) { editVarName = pad(s, 25); }

    private void fillNk(char c) { Arrays.fill(nk, 0, F_NK, c); }

    private boolean bad(int i) { return nk[i] == '0' || nk[i] == 'B'; }

    private void fillRec(CobRecord r, int off, int len, String c) { r.putAlpha(off, len, c.repeat(len)); }

    // ------------------------------------------------------------------
    // Initial storage
    // ------------------------------------------------------------------
    private void initCdemo() {
        fillRec(cd, 0, 160, " ");
        cdPut(33, 1, "0");
        cdPut(34, 9, "0".repeat(9));
        cdPut(118, 11, "0".repeat(11));
        cdPut(130, 16, "0".repeat(16));
    }

    private void initProg() { fillRec(pg, 0, PG_LEN, " "); }

    private void resetState() {
        initCdemo();
        initProg();
        pg.putAlpha(0, 1, "\0");
        fillRec(acct, 0, 300, " ");
        fillRec(acct, R_ID, 11, "0");
        fillRec(acct, R_BAL, 12, "0");
        fillRec(acct, R_CRED, 12, "0");
        fillRec(acct, R_CASH, 12, "0");
        fillRec(acct, R_CYCCR, 12, "0");
        fillRec(acct, R_CYCDB, 12, "0");
        fillRec(cust, 0, 500, " ");
        fillRec(cust, K_ID, 9, "0");
        fillRec(cust, K_SSN, 9, "0");
        fillRec(cust, K_FICO, 3, "0");
        fillRec(xref, 0, 50, " ");
        fillRec(xref, 16, 9, "0");
        fillRec(xref, 25, 11, "0");
        // INITIALIZE CC-WORK-AREA
        ccardAid = sp(5);
        ccAcctId = sp(11);
        ccardErrorMsg = sp(75);
        ccardNextProg = sp(8);
        ccardNextMapset = sp(7);
        ccardNextMap = sp(7);
        initMiscStorage();
        ended = false;
        cursor = null;
        attr.clear();
        color.clear();
        out.clear();
        in = new HashMap<>();
    }

    private void initMiscStorage() {
        respCd = 0;
        reasCd = 0;
        wsTranid = sp(4);
        editVarName = sp(25);
        editDate = sp(8);
        Arrays.fill(df, ' ');
        Arrays.fill(nk, ' ');
        Arrays.fill(ssnFlg, ' ');
        changedFlag = ' ';
        inputFlag = ' ';
        acctFilter = ' ';
        custFilter = ' ';
        foundAcct = ' ';
        foundCust = ' ';
        retMsg = sp(75);
        infoMsg = sp(40);
        newCreditLimitX = sp(15);
        newCashCreditLimitX = sp(15);
        newCurrBalX = sp(15);
        newCycCreditX = sp(15);
        newCycDebitX = sp(15);
        ridAcctX = sp(11);
        ridCustX = sp(9);
        abendCode = sp(4);
        abendCulprit = sp(8);
        abendReason = sp(50);
        abendMsg = sp(72);
    }

    // ------------------------------------------------------------------
    // COBOL: 0000-MAIN
    // ------------------------------------------------------------------
    @Override
    public void handle(CicsContext c) {
        this.cics = c;
        resetState();
        wsTranid = pad(LIT_THISTRANID, 4);
        retMsg = sp(75);

        int calen = c.eibcalen();
        byte[] ca = c.commarea();
        if (ca == null) ca = new byte[0];

        if (calen == 0 || (cdStr(4, 8).equals(LIT_MENUPGM) && !pgmReenter())) {
            initCdemo();
            initProg();
            cdPut(33, 1, "0");
            pg.putAlpha(0, 1, "\0");
        } else {
            int n1 = Math.min(160, ca.length);
            if (n1 > 0) cd.putAlpha(0, n1, new String(ca, 0, n1, StandardCharsets.ISO_8859_1));
            int n2 = Math.min(PG_LEN, ca.length - 160);
            if (n2 > 0) pg.putAlpha(0, n2, new String(ca, 160, n2, StandardCharsets.ISO_8859_1));
        }

        yyyyStorePfkey();

        boolean pfkValid = false;
        if (aidIs("ENTER") || aidIs("PFK03")
                || (aidIs("PFK05") && okNotConfirmed())
                || (aidIs("PFK12") && !notFetched())) {
            pfkValid = true;
        }
        if (!pfkValid) ccardAid = "ENTER";

        if (aidIs("PFK03")) {
            String fromTran = cdStr(0, 4);
            if (isAllLow(fromTran) || isAllSpaces(fromTran)) cdPut(12, 4, LIT_MENUTRANID);
            else cdPut(12, 4, fromTran);
            String fromPgm = cdStr(4, 8);
            if (isAllLow(fromPgm) || isAllSpaces(fromPgm)) cdPut(16, 8, LIT_MENUPGM);
            else cdPut(16, 8, fromPgm);
            cdPut(0, 4, LIT_THISTRANID);
            cdPut(4, 8, LIT_THISPGM);
            cdPut(32, 1, "U");
            cdPut(33, 1, "0");
            cdPut(153, 7, LIT_THISMAPSET);
            cdPut(146, 7, LIT_THISMAP);
            cics.syncpoint(false);
            cics.xctl(trimSp(cdStr(16, 8)), cd.copyOut());
            return;
        }

        if ((notFetched() && pgmEnter()) || (cdStr(4, 8).equals(LIT_MENUPGM) && !pgmReenter())) {
            initProg();
            p3000SendMap();
            cdPut(33, 1, "1");
            pg.putAlpha(0, 1, "\0");
            commonReturn();
            return;
        }

        if (okayedAndDone() || changesFailed()) {
            initProg();
            initMiscStorage();
            cdPut(118, 11, "0".repeat(11));
            cdPut(33, 1, "0");
            p3000SendMap();
            cdPut(33, 1, "1");
            pg.putAlpha(0, 1, "\0");
            commonReturn();
            return;
        }

        p1000ProcessInputs();
        p2000DecideAction();
        if (ended) return;
        p3000SendMap();
        commonReturn();
    }

    // COBOL: COMMON-RETURN
    private void commonReturn() {
        ccardErrorMsg = retMsg;
        byte[] wsCommarea = new byte[2000];
        Arrays.fill(wsCommarea, (byte) ' ');
        byte[] a = cd.copyOut();
        System.arraycopy(a, 0, wsCommarea, 0, a.length);
        byte[] b = pg.copyOut();
        System.arraycopy(b, 0, wsCommarea, 160, b.length);
        cics.returnTo(LIT_THISTRANID, wsCommarea);
    }

    // COBOL: YYYY-STORE-PFKEY
    private void yyyyStorePfkey() {
        String aid = cics.eibaid();
        if (aid == null) aid = "";
        aid = aid.trim().toUpperCase();
        if (aid.equals("ENTER")) {
            ccardAid = "ENTER";
        } else if (aid.equals("CLEAR")) {
            ccardAid = "CLEAR";
        } else if (aid.equals("PA1")) {
            ccardAid = "PA1";
        } else if (aid.equals("PA2")) {
            ccardAid = "PA2";
        } else if (aid.startsWith("PF") && isNumeric(aid.substring(2))) {
            int n = Integer.parseInt(aid.substring(2));
            if (n >= 1 && n <= 24) {
                if (n > 12) n -= 12;
                ccardAid = "PFK" + (n < 10 ? "0" + n : String.valueOf(n));
            }
        }
    }

    // COBOL: 1000-PROCESS-INPUTS
    private void p1000ProcessInputs() {
        p1100ReceiveMap();
        p1200EditMapInputs();
        ccardErrorMsg = retMsg;
        ccardNextProg = pad(LIT_THISPGM, 8);
        ccardNextMapset = pad(LIT_THISMAPSET, 7);
        ccardNextMap = pad(LIT_THISMAP, 7);
    }

    private String rcv(String name, int len) { return pad(in.get(name), len); }

    private static boolean starOrBlank(String v) {
        return isAllSpaces(v) || (v.length() > 0 && v.charAt(0) == '*' && isAllSpaces(v.substring(1)));
    }

    private void nf(String map, int srcLen, int dstRel, int dstLen) {
        String v = rcv(map, srcLen);
        ns(dstRel, dstLen, starOrBlank(v) ? low(dstLen) : pad(v, dstLen));
    }

    // COBOL: 1100-RECEIVE-MAP
    private void p1100ReceiveMap() {
        Map<String, String> m = cics.receiveMap(LIT_THISMAP, LIT_THISMAPSET);
        in = (m == null) ? new HashMap<>() : m;
        fillRec(pg, NEW, 436, " ");     // INITIALIZE ACUP-NEW-DETAILS

        String a = rcv("ACCTSID", 11);
        if (starOrBlank(a)) {
            ccAcctId = low(11);
            ns(A_ID, 11, low(11));
        } else {
            ccAcctId = a;
            ns(A_ID, 11, a);
        }

        if (notFetched()) return;

        nf("ACSTTUS", 1, A_STATUS, 1);

        String v = rcv("ACRDLIM", 15);
        if (starOrBlank(v)) {
            newCreditLimitX = low(15);
        } else {
            newCreditLimitX = v;
            BigDecimal n = parseNumval(v, true);
            if (n != null) pg.putZoned(NEW + A_CRED, 12, 2, true, n.setScale(2, RoundingMode.DOWN));
        }

        v = rcv("ACSHLIM", 15);
        if (starOrBlank(v)) {
            newCashCreditLimitX = low(15);
        } else {
            newCashCreditLimitX = v;
            BigDecimal n = parseNumval(v, true);
            if (n != null) pg.putZoned(NEW + A_CASH, 12, 2, true, n.setScale(2, RoundingMode.DOWN));
        }

        v = rcv("ACURBAL", 15);
        if (starOrBlank(v)) {
            newCurrBalX = low(15);
        } else {
            newCurrBalX = v;
            BigDecimal n = parseNumval(v, true);
            if (n != null) pg.putZoned(NEW + A_BAL, 12, 2, true, n.setScale(2, RoundingMode.DOWN));
        }

        v = rcv("ACRCYCR", 15);
        if (starOrBlank(v)) {
            newCycCreditX = low(15);
        } else {
            newCycCreditX = v;
            BigDecimal n = parseNumval(v, true);
            if (n != null) pg.putZoned(NEW + A_CYCCR, 12, 2, true, n.setScale(2, RoundingMode.DOWN));
        }

        v = rcv("ACRCYDB", 15);
        if (starOrBlank(v)) {
            newCycDebitX = low(15);
        } else {
            newCycDebitX = v;
            BigDecimal n = parseNumval(v, true);
            if (n != null) pg.putZoned(NEW + A_CYCDB, 12, 2, true, n.setScale(2, RoundingMode.DOWN));
        }

        nf("OPNYEAR", 4, A_OPEN, 4);
        nf("OPNMON", 2, A_OPEN + 4, 2);
        nf("OPNDAY", 2, A_OPEN + 6, 2);
        nf("EXPYEAR", 4, A_EXP, 4);
        nf("EXPMON", 2, A_EXP + 4, 2);
        nf("EXPDAY", 2, A_EXP + 6, 2);
        nf("RISYEAR", 4, A_REIS, 4);
        nf("RISMON", 2, A_REIS + 4, 2);
        nf("RISDAY", 2, A_REIS + 6, 2);
        nf("AADDGRP", 10, A_GROUP, 10);

        nf("ACSTNUM", 9, C_ID, 9);
        nf("ACTSSN1", 3, C_SSN, 3);
        nf("ACTSSN2", 2, C_SSN + 3, 2);
        nf("ACTSSN3", 4, C_SSN + 5, 4);
        nf("DOBYEAR", 4, C_DOB, 4);
        nf("DOBMON", 2, C_DOB + 4, 2);
        nf("DOBDAY", 2, C_DOB + 6, 2);
        nf("ACSTFCO", 3, C_FICO, 3);
        nf("ACSFNAM", 25, C_FN, 25);
        nf("ACSMNAM", 25, C_MN, 25);
        nf("ACSLNAM", 25, C_LN, 25);
        nf("ACSADL1", 50, C_A1, 50);
        nf("ACSADL2", 50, C_A2, 50);
        nf("ACSCITY", 50, C_A3, 50);
        nf("ACSSTTE", 2, C_ST, 2);
        nf("ACSCTRY", 3, C_CTRY, 3);
        nf("ACSZIPC", 5, C_ZIP, 10);
        nf("ACSPH1A", 3, C_PH1 + 1, 3);
        nf("ACSPH1B", 3, C_PH1 + 5, 3);
        nf("ACSPH1C", 4, C_PH1 + 9, 4);
        nf("ACSPH2A", 3, C_PH2 + 1, 3);
        nf("ACSPH2B", 3, C_PH2 + 5, 3);
        nf("ACSPH2C", 4, C_PH2 + 9, 4);
        nf("ACSGOVT", 20, C_GOVT, 20);
        nf("ACSEFTC", 10, C_EFT, 10);
        nf("ACSPFLG", 1, C_PRI, 1);
    }

    // COBOL: 1200-EDIT-MAP-INPUTS
    private void p1200EditMapInputs() {
        inputFlag = '0';

        if (notFetched()) {
            p1210EditAccount();
            os(0, 106, low(106));
            if (acctFilter == ' ') retMsg = pad(MSG_NO_INPUT, 75);
            return;
        }

        infoMsg = pad(MSG_FOUND, 40);
        foundAcct = '1';
        acctFilter = '1';
        foundCust = '1';
        custFilter = '1';

        p1205CompareOldNew();

        if (changedFlag == '0' || okNotConfirmed() || okayedAndDone()) {
            fillNk('\0');
            return;
        }

        setAction('E');

        setVar("Account Status");
        nk[F_STATUS] = p1220EditYesNo(ng(A_STATUS, 1).charAt(0));

        setVar("Open Date");
        editDate = ng(A_OPEN, 8);
        editDateCcyymmdd();
        System.arraycopy(df, 0, nk, F_OPEN, 3);

        setVar("Credit Limit");
        nk[F_CRED] = p1250EditSigned9v2(newCreditLimitX);

        setVar("Expiry Date");
        editDate = ng(A_EXP, 8);
        editDateCcyymmdd();
        System.arraycopy(df, 0, nk, F_EXP, 3);

        setVar("Cash Credit Limit");
        nk[F_CASH] = p1250EditSigned9v2(newCashCreditLimitX);

        setVar("Reissue Date");
        editDate = ng(A_REIS, 8);
        editDateCcyymmdd();
        System.arraycopy(df, 0, nk, F_REIS, 3);

        setVar("Current Balance");
        nk[F_BAL] = p1250EditSigned9v2(newCurrBalX);

        setVar("Current Cycle Credit Limit");
        nk[F_CYCCR] = p1250EditSigned9v2(newCycCreditX);

        setVar("Current Cycle Debit Limit");
        nk[F_CYCDB] = p1250EditSigned9v2(newCycDebitX);

        setVar("SSN");
        p1265EditUsSsn();

        setVar("Date of Birth");
        editDate = ng(C_DOB, 8);
        editDateCcyymmdd();
        System.arraycopy(df, 0, nk, F_DOB, 3);
        if (nk[F_DOB] == '\0' && nk[F_DOB + 1] == '\0' && nk[F_DOB + 2] == '\0') {
            editDateOfBirth();
            System.arraycopy(df, 0, nk, F_DOB, 3);
        }

        setVar("FICO Score");
        nk[F_FICO] = p1245EditNumReqd(ng(C_FICO, 3), 3);
        if (nk[F_FICO] == '\0') p1275EditFicoScore();

        setVar("First Name");
        nk[F_FIRST] = p1225EditAlphaReqd(ng(C_FN, 25), 25);

        setVar("Middle Name");
        nk[F_MIDDLE] = p1235EditAlphaOpt(ng(C_MN, 25), 25);

        setVar("Last Name");
        nk[F_LAST] = p1225EditAlphaReqd(ng(C_LN, 25), 25);

        setVar("Address Line 1");
        nk[F_ADDR1] = p1215EditMandatory(ng(C_A1, 50), 50);

        setVar("State");
        char alphaFlag = p1225EditAlphaReqd(ng(C_ST, 2), 2);
        nk[F_STATE] = alphaFlag;
        if (alphaFlag == '\0') p1270EditUsStateCd();

        setVar("Zip");
        nk[F_ZIP] = p1245EditNumReqd(ng(C_ZIP, 10), 5);

        setVar("City");
        nk[F_CITY] = p1225EditAlphaReqd(ng(C_A3, 50), 50);

        setVar("Country");
        nk[F_COUNTRY] = p1225EditAlphaReqd(ng(C_CTRY, 3), 3);

        setVar("Phone Number 1");
        char[] p = p1260EditUsPhoneNum(ng(C_PH1, 15));
        System.arraycopy(p, 0, nk, F_PH1, 3);

        setVar("Phone Number 2");
        p = p1260EditUsPhoneNum(ng(C_PH2, 15));
        System.arraycopy(p, 0, nk, F_PH2, 3);

        setVar("EFT Account Id");
        nk[F_EFT] = p1245EditNumReqd(ng(C_EFT, 10), 10);

        setVar("Primary Card Holder");
        nk[F_PRI] = p1220EditYesNo(ng(C_PRI, 1).charAt(0));

        if (nk[F_STATE] == '\0' && nk[F_ZIP] == '\0') p1280EditUsStateZipCd();

        if (inputFlag == '1') {
            // CONTINUE
        } else {
            setAction('N');
        }
    }

    // COBOL: 1205-COMPARE-OLD-NEW
    private void p1205CompareOldNew() {
        changedFlag = '0';

        boolean same = ng(A_ID, 11).equals(og(A_ID, 11))
            && cobEq(upper(ng(A_STATUS, 1)), upper(og(A_STATUS, 1)))
            && ng(A_BAL, 12).equals(og(A_BAL, 12))
            && ng(A_CRED, 12).equals(og(A_CRED, 12))
            && ng(A_CASH, 12).equals(og(A_CASH, 12))
            && ng(A_OPEN, 8).equals(og(A_OPEN, 8))
            && ng(A_EXP, 8).equals(og(A_EXP, 8))
            && ng(A_REIS, 8).equals(og(A_REIS, 8))
            && ng(A_CYCCR, 12).equals(og(A_CYCCR, 12))
            && ng(A_CYCDB, 12).equals(og(A_CYCDB, 12))
            && teq(ng(A_GROUP, 10), og(A_GROUP, 10));
        if (!same) {
            changedFlag = '1';
            return;
        }

        same = teq(ng(C_ID, 9), og(C_ID, 9))
            && teq(ng(C_FN, 25), og(C_FN, 25))
            && teq(ng(C_MN, 25), og(C_MN, 25))
            && teq(ng(C_LN, 25), og(C_LN, 25))
            && teq(ng(C_A1, 50), og(C_A1, 50))
            && teq(ng(C_A2, 50), og(C_A2, 50))
            && teq(ng(C_A3, 50), og(C_A3, 50))
            && teq(ng(C_ST, 2), og(C_ST, 2))
            && teq(ng(C_CTRY, 3), og(C_CTRY, 3))
            && teq(ng(C_ZIP, 10), og(C_ZIP, 10))
            && ng(C_PH1 + 1, 3).equals(og(C_PH1 + 1, 3))
            && ng(C_PH1 + 5, 3).equals(og(C_PH1 + 5, 3))
            && ng(C_PH1 + 9, 4).equals(og(C_PH1 + 9, 4))
            && ng(C_PH2 + 1, 3).equals(og(C_PH2 + 1, 3))
            && ng(C_PH2 + 5, 3).equals(og(C_PH2 + 5, 3))
            && ng(C_PH2 + 9, 4).equals(og(C_PH2 + 9, 4))
            && ng(C_SSN, 9).equals(og(C_SSN, 9))
            && teq(ng(C_GOVT, 20), og(C_GOVT, 20))
            && ng(C_DOB, 8).equals(og(C_DOB, 8))
            && ng(C_EFT, 10).equals(og(C_EFT, 10))
            && teq(ng(C_PRI, 1), og(C_PRI, 1))
            && ng(C_FICO, 3).equals(og(C_FICO, 3));
        if (same) {
            retMsg = pad(MSG_NO_CHANGES, 75);
        } else {
            changedFlag = '1';
        }
    }

    // COBOL: 1210-EDIT-ACCOUNT
    private void p1210EditAccount() {
        acctFilter = '0';

        if (isAllLow(ccAcctId) || isAllSpaces(ccAcctId)) {
            inputError();
            acctFilter = ' ';
            msgIfOff(MSG_PROMPT_ACCT);
            cdPut(118, 11, "0".repeat(11));
            ns(A_ID, 11, "0".repeat(11));
            return;
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 11; i++) {
            char ch = ccAcctId.charAt(i);
            sb.append(ch >= '0' && ch <= '9' ? ch : '0');
        }
        ns(A_ID, 11, sb.toString());
        if (!isNumeric(ccAcctId) || num(ccAcctId) == 0) {
            inputError();
            msgIfOff("Account Number if supplied must be a 11 digit Non-Zero Number");
            cdPut(118, 11, "0".repeat(11));
        } else {
            cdPut(118, 11, ccAcctId);
            acctFilter = '1';
        }
    }

    // COBOL: 1215-EDIT-MANDATORY
    private char p1215EditMandatory(String v, int len) {
        String s = pad(v, 256).substring(0, len);
        if (blank(s)) {
            inputError();
            msgIfOff(vn() + " must be supplied.");
            return 'B';
        }
        return '\0';
    }

    // COBOL: 1220-EDIT-YESNO
    private char p1220EditYesNo(char c) {
        if (c == '\0' || c == ' ' || c == '0') {
            inputError();
            msgIfOff(vn() + " must be supplied.");
            return 'B';
        }
        if (c == 'Y' || c == 'N') return c;
        inputError();
        msgIfOff(vn() + " must be Y or N.");
        return '0';
    }

    // COBOL: 1225-EDIT-ALPHA-REQD
    private char p1225EditAlphaReqd(String v, int len) {
        String s = pad(v, 256).substring(0, len);
        if (blank(s)) {
            inputError();
            msgIfOff(vn() + " must be supplied.");
            return 'B';
        }
        if (onlyChars(s, false)) return '\0';
        inputError();
        msgIfOff(vn() + " can have alphabets only.");
        return '0';
    }

    // COBOL: 1230-EDIT-ALPHANUM-REQD
    private char p1230EditAlphanumReqd(String v, int len) {
        String s = pad(v, 256).substring(0, len);
        if (blank(s)) {
            inputError();
            msgIfOff(vn() + " must be supplied.");
            return 'B';
        }
        if (onlyChars(s, true)) return '\0';
        inputError();
        msgIfOff(vn() + " can have numbers or alphabets only.");
        return '0';
    }

    // COBOL: 1235-EDIT-ALPHA-OPT
    private char p1235EditAlphaOpt(String v, int len) {
        String s = pad(v, 256).substring(0, len);
        if (blank(s)) return '\0';
        if (onlyChars(s, false)) return '\0';
        inputError();
        msgIfOff(vn() + " can have alphabets only.");
        return '0';
    }

    // COBOL: 1240-EDIT-ALPHANUM-OPT
    private char p1240EditAlphanumOpt(String v, int len) {
        String s = pad(v, 256).substring(0, len);
        if (blank(s)) return '\0';
        if (onlyChars(s, true)) return '\0';
        inputError();
        msgIfOff(vn() + " can have numbers or alphabets only.");
        return '0';
    }

    // COBOL: 1245-EDIT-NUM-REQD
    private char p1245EditNumReqd(String v, int len) {
        String s = pad(v, 256).substring(0, len);
        if (blank(s)) {
            inputError();
            msgIfOff(vn() + " must be supplied.");
            return 'B';
        }
        if (!isNumeric(s)) {
            inputError();
            msgIfOff(vn() + " must be all numeric.");
            return '0';
        }
        if (num(s) == 0) {
            inputError();
            msgIfOff(vn() + " must not be zero.");
            return '0';
        }
        return '\0';
    }

    // COBOL: 1250-EDIT-SIGNED-9V2
    private char p1250EditSigned9v2(String x) {
        if (blank(x)) {
            inputError();
            msgIfOff(vn() + " must be supplied.");
            return 'B';
        }
        if (parseNumval(x, true) != null) return '\0';
        inputError();
        msgIfOff(vn() + " is not valid");
        return '0';
    }

    // COBOL: 1260-EDIT-US-PHONE-NUM  (with EDIT-AREA-CODE / EDIT-US-PHONE-PREFIX / EDIT-US-PHONE-LINENUM)
    private char[] p1260EditUsPhoneNum(String ph) {
        char[] f = {'0', '0', '0'};
        String a = ph.substring(1, 4), b = ph.substring(5, 8), c = ph.substring(9, 13);

        if (blank(a) && blank(b) && (isAllSpaces(a) || isAllLow(c))) {
            return new char[] {'\0', '\0', '\0'};
        }

        // EDIT-AREA-CODE
        if (blank(a)) {
            inputError();
            f[0] = 'B';
            msgIfOff(vn() + ": Area code must be supplied.");
        } else if (!isNumeric(a)) {
            inputError();
            f[0] = '0';
            msgIfOff(vn() + ": Area code must be A 3 digit number.");
        } else if (num(a) == 0) {
            inputError();
            f[0] = '0';
            msgIfOff(vn() + ": Area code cannot be zero");
        } else if (!AREA_CODES.contains(trimSp(a))) {
            inputError();
            f[0] = '0';
            msgIfOff(vn() + ": Not valid North America general purpose area code");
        } else {
            f[0] = '\0';
        }

        // EDIT-US-PHONE-PREFIX
        if (blank(b)) {
            inputError();
            f[1] = 'B';
            msgIfOff(vn() + ": Prefix code must be supplied.");
        } else if (!isNumeric(b)) {
            inputError();
            f[1] = '0';
            msgIfOff(vn() + ": Prefix code must be A 3 digit number.");
        } else if (num(b) == 0) {
            inputError();
            f[1] = '0';
            msgIfOff(vn() + ": Prefix code cannot be zero");
        } else {
            f[1] = '\0';
        }

        // EDIT-US-PHONE-LINENUM
        if (blank(c)) {
            inputError();
            f[2] = 'B';
            msgIfOff(vn() + ": Line number code must be supplied.");
        } else if (!isNumeric(c)) {
            inputError();
            f[2] = '0';
            msgIfOff(vn() + ": Line number code must be A 4 digit number.");
        } else if (num(c) == 0) {
            inputError();
            f[2] = '0';
            msgIfOff(vn() + ": Line number code cannot be zero");
        } else {
            f[2] = '\0';
        }
        return f;
    }

    // COBOL: 1265-EDIT-US-SSN
    private void p1265EditUsSsn() {
        setVar("SSN: First 3 chars");
        ssnFlg[0] = p1245EditNumReqd(ng(C_SSN, 3), 3);
        if (ssnFlg[0] == '\0') {
            long p1 = num(ng(C_SSN, 3));
            if (p1 == 0 || p1 == 666 || (p1 >= 900 && p1 <= 999)) {
                inputError();
                ssnFlg[0] = '0';
                msgIfOff(vn() + ": should not be 000, 666, or between 900 and 999");
            }
            // the remaining edits belong to the unterminated outer IF
            setVar("SSN 4th & 5th chars");
            ssnFlg[1] = p1245EditNumReqd(ng(C_SSN + 3, 2), 2);

            setVar("SSN Last 4 chars");
            ssnFlg[2] = p1245EditNumReqd(ng(C_SSN + 5, 4), 4);
        }
    }

    // COBOL: 1270-EDIT-US-STATE-CD
    private void p1270EditUsStateCd() {
        if (STATE_CODES.contains(ng(C_ST, 2))) return;
        inputError();
        nk[F_STATE] = '0';
        msgIfOff(vn() + ": is not a valid state code");
    }

    // COBOL: 1275-EDIT-FICO-SCORE
    private void p1275EditFicoScore() {
        long f = num(ng(C_FICO, 3));
        if (f >= 300 && f <= 850) return;
        inputError();
        nk[F_FICO] = '0';
        msgIfOff(vn() + ": should be between 300 and 850");
    }

    // COBOL: 1280-EDIT-US-STATE-ZIP-CD
    private void p1280EditUsStateZipCd() {
        String key = ng(C_ST, 2) + ng(C_ZIP, 10).substring(0, 2);
        if (STATE_ZIP.contains(key)) return;
        inputError();
        nk[F_STATE] = '0';
        nk[F_ZIP] = '0';
        msgIfOff("Invalid zip code for state");
    }

    // ------------------------------------------------------------------
    // Date routines (CSUTLDPY)
    // ------------------------------------------------------------------
    // COBOL: EDIT-DATE-CCYYMMDD (falls through EDIT-YEAR-CCYY .. EDIT-DATE-LE-EXIT)
    private void editDateCcyymmdd() {
        df[0] = '0';
        df[1] = '0';
        df[2] = '0';

        // EDIT-YEAR-CCYY
        String ccyy = editDate.substring(0, 4);
        df[0] = '0';
        if (isAllLow(ccyy) || isAllSpaces(ccyy)) {
            inputError();
            df[0] = 'B';
            msgIfOff(vn() + " : Year must be supplied.");
        } else if (!isNumeric(ccyy)) {
            inputError();
            df[0] = '0';
            msgIfOff(vn() + " must be 4 digit number.");
        } else {
            long cc = num(ccyy.substring(0, 2));
            if (cc == 20 || cc == 19) {
                df[0] = '\0';
            } else {
                inputError();
                df[0] = '0';
                msgIfOff(vn() + " : Century is not valid.");
            }
        }

        // EDIT-MONTH
        df[1] = '0';
        String mm = editDate.substring(4, 6);
        if (isAllLow(mm) || isAllSpaces(mm)) {
            inputError();
            df[1] = 'B';
            msgIfOff(vn() + " : Month must be supplied.");
        } else {
            long mn = num(mm);
            if (!(mn >= 1 && mn <= 12)) {
                inputError();
                df[1] = '0';
                msgIfOff(vn() + ": Month must be a number between 1 and 12.");
            } else {
                BigDecimal nv = parseNumval(mm, false);
                if (nv != null) {
                    int iv = Math.abs(nv.intValue()) % 100;
                    editDate = editDate.substring(0, 4) + (iv < 10 ? "0" + iv : String.valueOf(iv)) + editDate.substring(6);
                    df[1] = '\0';
                } else {
                    inputError();
                    df[1] = '0';
                    msgIfOff(vn() + ": Month must be a number between 1 and 12.");
                }
            }
        }

        // EDIT-DAY
        df[2] = '\0';
        String dd = editDate.substring(6, 8);
        if (isAllLow(dd) || isAllSpaces(dd)) {
            inputError();
            df[2] = 'B';
            msgIfOff(vn() + " : Day must be supplied.");
        } else {
            BigDecimal nv = parseNumval(dd, false);
            if (nv != null) {
                int iv = Math.abs(nv.intValue()) % 100;
                editDate = editDate.substring(0, 6) + (iv < 10 ? "0" + iv : String.valueOf(iv));
                long dn = num(editDate.substring(6, 8));
                if (dn >= 1 && dn <= 31) {
                    df[2] = '\0';
                } else {
                    inputError();
                    df[2] = '0';
                    msgIfOff(vn() + ":day must be a number between 1 and 31.");
                }
            } else {
                inputError();
                df[2] = '0';
                msgIfOff(vn() + ":day must be a number between 1 and 31.");
            }
        }

        // EDIT-DAY-MONTH-YEAR
        if (!editDayMonthYear()) return;

        // EDIT-DATE-LE
        CobRecord d = new CobRecord(10);
        d.putAlpha(0, 10, pad(editDate, 10));
        CobRecord fmt = new CobRecord(10);
        fmt.putAlpha(0, 10, pad("YYYYMMDD", 10));
        CobRecord res = new CobRecord(80);
        res.putAlpha(0, 80, sp(80));
        res.putAlpha(4, 11, "Mesg Code:");
        res.putAlpha(36, 9, "TstDate:");
        res.putAlpha(56, 10, "Mask used:");
        Programs.call("CSUTLDTC", d, fmt, res);
        String sev = res.getAlpha(0, 4);
        String msgNo = res.getAlpha(15, 4);
        if (num(sev) == 0) {
            if (inputFlag != '1') df[2] = '\0';
        } else {
            inputError();
            df[2] = '0';
            df[1] = '0';
            df[0] = '0';
            msgIfOff(vn() + " validation error Sev code: " + sev + " Message code: " + msgNo);
        }
        // EDIT-DATE-LE-EXIT: SET WS-EDIT-DATE-IS-VALID
        df[0] = '\0';
        df[1] = '\0';
        df[2] = '\0';
    }

    // COBOL: EDIT-DAY-MONTH-YEAR  (returns false when control goes to EDIT-DATE-CCYYMMDD-EXIT)
    private boolean editDayMonthYear() {
        long mmN = num(editDate.substring(4, 6));
        long ddN = num(editDate.substring(6, 8));
        long yyN = num(editDate.substring(2, 4));
        long ccyyN = num(editDate.substring(0, 4));
        boolean m31 = mmN == 1 || mmN == 3 || mmN == 5 || mmN == 7 || mmN == 8 || mmN == 10 || mmN == 12;

        if (!m31 && ddN == 31) {
            inputError();
            df[2] = '0';
            df[1] = '0';
            msgIfOff(vn() + ":Cannot have 31 days in this month.");
            return false;
        }
        if (mmN == 2 && ddN == 30) {
            inputError();
            df[2] = '0';
            df[1] = '0';
            msgIfOff(vn() + ":Cannot have 30 days in this month.");
            return false;
        }
        if (mmN == 2 && ddN == 29) {
            long divBy = (yyN == 0) ? 400 : 4;
            long rem = ccyyN % divBy;
            if (rem != 0) {
                inputError();
                df[2] = '0';
                df[1] = '0';
                df[0] = '0';
                msgIfOff(vn() + ":Not a leap year.Cannot have 29 days in this month.");
                return false;
            }
        }
        return df[0] == '\0' && df[1] == '\0' && df[2] == '\0';
    }

    // COBOL: EDIT-DATE-OF-BIRTH
    private void editDateOfBirth() {
        LocalDate today = LocalDate.now();
        long currBinary = today.toEpochDay();
        long editBinary;
        try {
            editBinary = LocalDate.of((int) num(editDate.substring(0, 4)), (int) num(editDate.substring(4, 6)),
                (int) num(editDate.substring(6, 8))).toEpochDay();
        } catch (RuntimeException e) {
            editBinary = 0;
        }
        if (currBinary > editBinary) {
            // CONTINUE
        } else {
            inputError();
            df[2] = '0';
            df[1] = '0';
            df[0] = '0';
            msgIfOff(vn() + ":cannot be in the future ");
        }
    }

    // ------------------------------------------------------------------
    // COBOL: 2000-DECIDE-ACTION
    // ------------------------------------------------------------------
    private void p2000DecideAction() {
        if (notFetched() || aidIs("PFK12")) {
            if (acctFilter == '1') {
                retMsg = sp(75);
                p9000ReadAcct();
                if (foundCust == '1') setAction('S');
            }
        } else if (showDetails()) {
            if (inputFlag == '1' || noChangesDetected()) {
                // CONTINUE
            } else {
                setAction('N');
            }
        } else if (changesNotOk()) {
            // CONTINUE
        } else if (okNotConfirmed() && aidIs("PFK05")) {
            p9600WriteProcessing();
            if (eq(retMsg, MSG_LOCK_ACCT)) {
                setAction('L');
            } else if (eq(retMsg, MSG_UPD_FAILED)) {
                setAction('F');
            } else if (eq(retMsg, MSG_DATA_CHANGED)) {
                setAction('S');
            } else {
                setAction('C');
            }
        } else if (okNotConfirmed()) {
            // CONTINUE
        } else if (okayedAndDone()) {
            setAction('S');
            String ft = cdStr(0, 4);
            if (isAllLow(ft) || isAllSpaces(ft)) {
                cdPut(118, 11, "0".repeat(11));
                cdPut(130, 16, "0".repeat(16));
                cdPut(129, 1, "\0");
            }
        } else {
            abendCulprit = pad(LIT_THISPGM, 8);
            abendCode = "0001";
            abendReason = sp(50);
            abendMsg = pad("UNEXPECTED DATA SCENARIO", 72);
            abendRoutine();
        }
    }

    // ------------------------------------------------------------------
    // Screen build
    // ------------------------------------------------------------------
    // COBOL: 3000-SEND-MAP
    private void p3000SendMap() {
        p3100ScreenInit();
        p3200SetupScreenVars();
        p3250SetupInfomsg();
        p3300SetupScreenAttrs();
        p3390SetupInfomsgAttrs();
        p3400SendScreen();
    }

    private void o(String name, String value) {
        Integer len = FIELD_LEN.get(name);
        out.put(name, pad(value, len == null ? value.length() : len));
    }

    private void setAttr(String f, char a) { attr.put(f, a); }

    private void setColor(String f, char c) { color.put(f, c); }

    // COBOL: 3100-SCREEN-INIT
    private void p3100ScreenInit() {
        out.clear();
        for (Map.Entry<String, Integer> e : FIELD_LEN.entrySet()) out.put(e.getKey(), low(e.getValue()));
        LocalDateTime now = LocalDateTime.now();
        o("TITLE01", CCDA_TITLE01);
        o("TITLE02", CCDA_TITLE02);
        o("TRNNAME", LIT_THISTRANID);
        o("PGMNAME", LIT_THISPGM);
        String yy = String.format("%04d", now.getYear()).substring(2, 4);
        o("CURDATE", String.format("%02d", now.getMonthValue()) + "/" + String.format("%02d", now.getDayOfMonth()) + "/" + yy);
        o("CURTIME", String.format("%02d", now.getHour()) + ":" + String.format("%02d", now.getMinute()) + ":"
            + String.format("%02d", now.getSecond()));
    }

    // COBOL: 3200-SETUP-SCREEN-VARS
    private void p3200SetupScreenVars() {
        if (pgmEnter()) return;
        long acctN = num(ccAcctId);
        if (acctN == 0 && acctFilter == '1') o("ACCTSID", low(11));
        else o("ACCTSID", ccAcctId);

        if (notFetched() || acctN == 0) {
            p3201ShowInitialValues();
        } else if (showDetails()) {
            p3202ShowOriginalValues();
        } else if (changesMade()) {
            p3203ShowUpdatedValues();
        } else {
            p3202ShowOriginalValues();
        }
    }

    // COBOL: 3201-SHOW-INITIAL-VALUES
    private void p3201ShowInitialValues() {
        String[] names = {"ACSTTUS", "ACRDLIM", "ACURBAL", "ACSHLIM", "ACRCYCR", "ACRCYDB", "OPNYEAR", "OPNMON",
            "OPNDAY", "EXPYEAR", "EXPMON", "EXPDAY", "RISYEAR", "RISMON", "RISDAY", "AADDGRP", "ACSTNUM", "ACTSSN1",
            "ACTSSN2", "ACTSSN3", "ACSTFCO", "DOBYEAR", "DOBMON", "DOBDAY", "ACSFNAM", "ACSMNAM", "ACSLNAM",
            "ACSADL1", "ACSADL2", "ACSCITY", "ACSSTTE", "ACSZIPC", "ACSCTRY", "ACSPH1A", "ACSPH1B", "ACSPH1C",
            "ACSPH2A", "ACSPH2B", "ACSPH2C", "ACSGOVT", "ACSEFTC", "ACSPFLG"};
        for (String n : names) out.put(n, low(FIELD_LEN.get(n)));
    }

    // COBOL: 3202-SHOW-ORIGINAL-VALUES
    private void p3202ShowOriginalValues() {
        fillNk('\0');
        infoMsg = pad(MSG_PROMPT_CHANGES, 40);

        if (foundAcct == '1' || foundCust == '1') {
            o("ACSTTUS", og(A_STATUS, 1));
            o("ACURBAL", fmtCurrency(zg(pg, OLD + A_BAL)));
            o("ACRDLIM", fmtCurrency(zg(pg, OLD + A_CRED)));
            o("ACSHLIM", fmtCurrency(zg(pg, OLD + A_CASH)));
            o("ACRCYCR", fmtCurrency(zg(pg, OLD + A_CYCCR)));
            o("ACRCYDB", fmtCurrency(zg(pg, OLD + A_CYCDB)));
            o("OPNYEAR", og(A_OPEN, 4));
            o("OPNMON", og(A_OPEN + 4, 2));
            o("OPNDAY", og(A_OPEN + 6, 2));
            o("EXPYEAR", og(A_EXP, 4));
            o("EXPMON", og(A_EXP + 4, 2));
            o("EXPDAY", og(A_EXP + 6, 2));
            o("RISYEAR", og(A_REIS, 4));
            o("RISMON", og(A_REIS + 4, 2));
            o("RISDAY", og(A_REIS + 6, 2));
            o("AADDGRP", og(A_GROUP, 10));
        }

        if (foundCust == '1') {
            o("ACSTNUM", og(C_ID, 9));
            o("ACTSSN1", og(C_SSN, 3));
            o("ACTSSN2", og(C_SSN + 3, 2));
            o("ACTSSN3", og(C_SSN + 5, 4));
            o("ACSTFCO", og(C_FICO, 3));
            o("DOBYEAR", og(C_DOB, 4));
            o("DOBMON", og(C_DOB + 4, 2));
            o("DOBDAY", og(C_DOB + 6, 2));
            o("ACSFNAM", og(C_FN, 25));
            o("ACSMNAM", og(C_MN, 25));
            o("ACSLNAM", og(C_LN, 25));
            o("ACSADL1", og(C_A1, 50));
            o("ACSADL2", og(C_A2, 50));
            o("ACSCITY", og(C_A3, 50));
            o("ACSSTTE", og(C_ST, 2));
            o("ACSZIPC", og(C_ZIP, 10));
            o("ACSCTRY", og(C_CTRY, 3));
            o("ACSPH1A", og(C_PH1 + 1, 3));
            o("ACSPH1B", og(C_PH1 + 5, 3));
            o("ACSPH1C", og(C_PH1 + 9, 4));
            o("ACSPH2A", og(C_PH2 + 1, 3));
            o("ACSPH2B", og(C_PH2 + 5, 3));
            o("ACSPH2C", og(C_PH2 + 9, 4));
            o("ACSGOVT", og(C_GOVT, 20));
            o("ACSEFTC", og(C_EFT, 10));
            o("ACSPFLG", og(C_PRI, 1));
        }
    }

    // COBOL: 3203-SHOW-UPDATED-VALUES
    private void p3203ShowUpdatedValues() {
        o("ACSTTUS", ng(A_STATUS, 1));

        if (nk[F_CRED] == '\0') o("ACRDLIM", fmtCurrency(zg(pg, NEW + A_CRED)));
        else o("ACRDLIM", newCreditLimitX);

        if (nk[F_CASH] == '\0') o("ACSHLIM", fmtCurrency(zg(pg, NEW + A_CASH)));
        else o("ACSHLIM", newCashCreditLimitX);

        if (nk[F_BAL] == '\0') o("ACURBAL", fmtCurrency(zg(pg, NEW + A_BAL)));
        else o("ACURBAL", newCurrBalX);

        if (nk[F_CYCCR] == '\0') o("ACRCYCR", fmtCurrency(zg(pg, NEW + A_CYCCR)));
        else o("ACRCYCR", newCycCreditX);

        if (nk[F_CYCDB] == '\0') o("ACRCYDB", fmtCurrency(zg(pg, NEW + A_CYCDB)));
        else o("ACRCYDB", newCycDebitX);

        o("OPNYEAR", ng(A_OPEN, 4));
        o("OPNMON", ng(A_OPEN + 4, 2));
        o("OPNDAY", ng(A_OPEN + 6, 2));
        o("EXPYEAR", ng(A_EXP, 4));
        o("EXPMON", ng(A_EXP + 4, 2));
        o("EXPDAY", ng(A_EXP + 6, 2));
        o("RISYEAR", ng(A_REIS, 4));
        o("RISMON", ng(A_REIS + 4, 2));
        o("RISDAY", ng(A_REIS + 6, 2));
        o("AADDGRP", ng(A_GROUP, 10));
        o("ACSTNUM", ng(C_ID, 9));
        o("ACTSSN1", ng(C_SSN, 3));
        o("ACTSSN2", ng(C_SSN + 3, 2));
        o("ACTSSN3", ng(C_SSN + 5, 4));
        o("ACSTFCO", ng(C_FICO, 3));
        o("DOBYEAR", ng(C_DOB, 4));
        o("DOBMON", ng(C_DOB + 4, 2));
        o("DOBDAY", ng(C_DOB + 6, 2));
        o("ACSFNAM", ng(C_FN, 25));
        o("ACSMNAM", ng(C_MN, 25));
        o("ACSLNAM", ng(C_LN, 25));
        o("ACSADL1", ng(C_A1, 50));
        o("ACSADL2", ng(C_A2, 50));
        o("ACSCITY", ng(C_A3, 50));
        o("ACSSTTE", ng(C_ST, 2));
        o("ACSZIPC", ng(C_ZIP, 10));
        o("ACSCTRY", ng(C_CTRY, 3));
        o("ACSPH1A", ng(C_PH1 + 1, 3));
        o("ACSPH1B", ng(C_PH1 + 5, 3));
        o("ACSPH1C", ng(C_PH1 + 9, 4));
        o("ACSPH2A", ng(C_PH2 + 1, 3));
        o("ACSPH2B", ng(C_PH2 + 5, 3));
        o("ACSPH2C", ng(C_PH2 + 9, 4));
        o("ACSGOVT", ng(C_GOVT, 20));
        o("ACSEFTC", ng(C_EFT, 10));
        o("ACSPFLG", ng(C_PRI, 1));
    }

    // COBOL: 3250-SETUP-INFOMSG
    private void p3250SetupInfomsg() {
        if (pgmEnter()) {
            infoMsg = pad(MSG_PROMPT_KEYS, 40);
        } else if (notFetched()) {
            infoMsg = pad(MSG_PROMPT_KEYS, 40);
        } else if (showDetails()) {
            infoMsg = pad(MSG_PROMPT_CHANGES, 40);
        } else if (changesNotOk()) {
            infoMsg = pad(MSG_PROMPT_CHANGES, 40);
        } else if (okNotConfirmed()) {
            infoMsg = pad(MSG_PROMPT_CONFIRM, 40);
        } else if (okayedAndDone()) {
            infoMsg = pad(MSG_CONFIRM_SUCCESS, 40);
        } else if (lockError()) {
            infoMsg = pad(MSG_INFORM_FAILURE, 40);
        } else if (butFailed()) {
            infoMsg = pad(MSG_INFORM_FAILURE, 40);
        } else if (isAllSpaces(infoMsg) || isAllLow(infoMsg)) {
            infoMsg = pad(MSG_PROMPT_KEYS, 40);
        }
        o("INFOMSG", infoMsg);
        o("ERRMSG", retMsg);
    }

    // COBOL: 3300-SETUP-SCREEN-ATTRS
    private void p3300SetupScreenAttrs() {
        p3310ProtectAllAttrs();

        if (notFetched()) {
            setAttr("ACCTSID", DFHBMFSE);
        } else if (showDetails() || changesNotOk()) {
            p3320UnprotectFewAttrs();
        } else if (okNotConfirmed() || okayedAndDone()) {
            // CONTINUE
        } else {
            setAttr("ACCTSID", DFHBMFSE);
        }

        // cursor positioning
        if (eq(infoMsg, MSG_FOUND) || noChangesDetected()) {
            cursor = "ACSTTUS";
        } else if (acctFilter == '0' || acctFilter == ' ') {
            cursor = "ACCTSID";
        } else {
            int[] order = {F_STATUS, F_OPEN, F_OPEN + 1, F_OPEN + 2, F_CRED, F_EXP, F_EXP + 1, F_EXP + 2, F_CASH,
                F_REIS, F_REIS + 1, F_REIS + 2, F_BAL, F_CYCCR, F_CYCDB, 100, 101, 102,
                F_DOB, F_DOB + 1, F_DOB + 2, F_FICO, F_FIRST, F_MIDDLE, F_LAST, F_ADDR1, F_STATE, F_ZIP,
                F_CITY, F_COUNTRY, F_PH1, F_PH1 + 1, F_PH1 + 2, F_PH2, F_PH2 + 1, F_PH2 + 2, F_EFT, F_PRI};
            cursor = "ACCTSID";
            for (int i : order) {
                if (i >= 100) {
                    char fl = ssnFlg[i - 100];
                    if (fl == '0' || fl == 'B') {
                        cursor = SSN_FIELD[i - 100];
                        break;
                    }
                } else if (i == F_MIDDLE) {
                    if (nk[i] == '0') {
                        cursor = NK_FIELD[i];
                        break;
                    }
                } else if (bad(i)) {
                    cursor = NK_FIELD[i];
                    break;
                }
            }
        }

        // colours
        if (cdStr(153, 7).equals(LIT_CCLISTMAPSET)) setColor("ACCTSID", DFHDFCOL);
        if (acctFilter == '0') setColor("ACCTSID", DFHRED);
        if (acctFilter == ' ' && pgmReenter()) {
            o("ACCTSID", "*");
            setColor("ACCTSID", DFHRED);
        }

        if (notFetched() || acctFilter == ' ' || acctFilter == '0') return;

        // COPY CSSETATY for every edited field
        for (int i = 0; i < F_NK; i++) {
            if (bad(i) && pgmReenter()) {
                setColor(NK_FIELD[i], DFHRED);
                if (nk[i] == 'B') o(NK_FIELD[i], "*");
            }
        }
        for (int i = 0; i < 3; i++) {
            if ((ssnFlg[i] == '0' || ssnFlg[i] == 'B') && pgmReenter()) {
                setColor(SSN_FIELD[i], DFHRED);
                if (ssnFlg[i] == 'B') o(SSN_FIELD[i], "*");
            }
        }
    }

    private static final String[] ALL_FIELDS = {"ACCTSID", "ACSTTUS", "ACRDLIM", "ACSHLIM", "ACURBAL", "ACRCYCR",
        "ACRCYDB", "OPNYEAR", "OPNMON", "OPNDAY", "EXPYEAR", "EXPMON", "EXPDAY", "RISYEAR", "RISMON", "RISDAY",
        "AADDGRP", "ACSTNUM", "ACTSSN1", "ACTSSN2", "ACTSSN3", "ACSTFCO", "DOBYEAR", "DOBMON", "DOBDAY",
        "ACSFNAM", "ACSMNAM", "ACSLNAM", "ACSADL1", "ACSADL2", "ACSCITY", "ACSSTTE", "ACSZIPC", "ACSCTRY",
        "ACSPH1A", "ACSPH1B", "ACSPH1C", "ACSPH2A", "ACSPH2B", "ACSPH2C", "ACSGOVT", "ACSEFTC", "ACSPFLG",
        "INFOMSG"};

    // COBOL: 3310-PROTECT-ALL-ATTRS
    private void p3310ProtectAllAttrs() {
        for (String f : ALL_FIELDS) setAttr(f, DFHBMPRF);
    }

    // COBOL: 3320-UNPROTECT-FEW-ATTRS
    private void p3320UnprotectFewAttrs() {
        String[] fse = {"ACSTTUS", "ACRDLIM", "ACSHLIM", "ACURBAL", "ACRCYCR", "ACRCYDB", "OPNYEAR", "OPNMON",
            "OPNDAY", "EXPYEAR", "EXPMON", "EXPDAY", "RISYEAR", "RISMON", "RISDAY", "DOBYEAR", "DOBMON", "DOBDAY",
            "AADDGRP", "ACTSSN1", "ACTSSN2", "ACTSSN3", "ACSTFCO", "ACSFNAM", "ACSMNAM", "ACSLNAM", "ACSADL1",
            "ACSADL2", "ACSCITY", "ACSSTTE", "ACSZIPC", "ACSPH1A", "ACSPH1B", "ACSPH1C", "ACSPH2A", "ACSPH2B",
            "ACSPH2C", "ACSGOVT", "ACSEFTC", "ACSPFLG"};
        for (String f : fse) setAttr(f, DFHBMFSE);
        setAttr("ACSTNUM", DFHBMPRF);
        setAttr("ACSCTRY", DFHBMPRF);
        setAttr("INFOMSG", DFHBMPRF);
    }

    // COBOL: 3390-SETUP-INFOMSG-ATTRS
    private void p3390SetupInfomsgAttrs() {
        if (isAllSpaces(infoMsg) || isAllLow(infoMsg)) setAttr("INFOMSG", DFHBMDAR);
        else setAttr("INFOMSG", DFHBMASB);

        if (changesMade() && !okayedAndDone()) setAttr("FKEY12", DFHBMASB);

        if (eq(infoMsg, MSG_PROMPT_CONFIRM)) {
            setAttr("FKEY05", DFHBMASB);
            setAttr("FKEY12", DFHBMASB);
        }
    }

    // COBOL: 3400-SEND-SCREEN
    private void p3400SendScreen() {
        ccardNextMapset = pad(LIT_THISMAPSET, 7);
        ccardNextMap = pad(LIT_THISMAP, 7);
        Map<String, String> fields = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : out.entrySet()) {
            if (!isAllLow(e.getValue())) fields.put(e.getKey(), e.getValue());
        }
        cics.sendMap(trimSp(ccardNextMap), trimSp(ccardNextMapset), fields, true);
    }

    // ------------------------------------------------------------------
    // File access
    // ------------------------------------------------------------------
    // COBOL: 9000-READ-ACCT
    private void p9000ReadAcct() {
        fillRec(pg, OLD, 436, " ");
        infoMsg = sp(40);
        os(A_ID, 11, ccAcctId);
        ridAcctX = ccAcctId;

        p9200GetCardXrefByAcct();

        if (acctFilter == '0') return;

        p9300GetAcctDataByAcct();

        if (eq(retMsg, MSG_NOFIND_ACCTDAT)) return;

        ridCustX = cdStr(34, 9);

        p9400GetCustDataByCust();

        if (eq(retMsg, MSG_NOFIND_CUSTDAT)) return;

        p9500StoreFetchedData();
    }

    private String fileErrorMessage(String file) {
        String full = pad("File Error: ", 12) + pad("READ", 8) + " on " + pad(file, 9) + " returned RESP "
            + zeroFmt(respCd) + ",RESP2 " + zeroFmt(reasCd) + sp(5);
        return pad(full, 75);
    }

    // COBOL: 9200-GETCARDXREF-BYACCT
    private void p9200GetCardXrefByAcct() {
        respCd = cics.read(LIT_CARDXREFNAME_ACCT_PATH, latin(ridAcctX), xref.bytes(), false);
        reasCd = 0;

        if (respCd == CicsContext.NORMAL) {
            cdPut(34, 9, xref.getAlpha(16, 9));
            cdPut(130, 16, xref.getAlpha(0, 16));
        } else if (respCd == CicsContext.NOTFND) {
            inputError();
            acctFilter = '0';
            if (retOff()) {
                retMsg = pad("Account:" + ridAcctX + " not found in" + " Cross ref file.  Resp:" + zeroFmt(respCd)
                    + " Reas:" + zeroFmt(reasCd), 75);
            }
        } else {
            inputError();
            acctFilter = '0';
            retMsg = fileErrorMessage(LIT_CARDXREFNAME_ACCT_PATH);
        }
    }

    // COBOL: 9300-GETACCTDATA-BYACCT
    private void p9300GetAcctDataByAcct() {
        respCd = cics.read(LIT_ACCTFILENAME, latin(ridAcctX), acct.bytes(), false);
        reasCd = 0;

        if (respCd == CicsContext.NORMAL) {
            foundAcct = '1';
        } else if (respCd == CicsContext.NOTFND) {
            inputError();
            acctFilter = '0';
            if (retOff()) {
                retMsg = pad("Account:" + ridAcctX + " not found in" + " Acct Master file.Resp:" + zeroFmt(respCd)
                    + " Reas:" + zeroFmt(reasCd), 75);
            }
        } else {
            inputError();
            acctFilter = '0';
            retMsg = fileErrorMessage(LIT_ACCTFILENAME);
        }
    }

    // COBOL: 9400-GETCUSTDATA-BYCUST
    private void p9400GetCustDataByCust() {
        respCd = cics.read(LIT_CUSTFILENAME, latin(ridCustX), cust.bytes(), false);
        reasCd = 0;

        if (respCd == CicsContext.NORMAL) {
            foundCust = '1';
        } else if (respCd == CicsContext.NOTFND) {
            inputError();
            custFilter = '0';
            if (retOff()) {
                retMsg = pad("CustId:" + ridCustX + " not found" + " in customer master.Resp: " + zeroFmt(respCd)
                    + " REAS:" + zeroFmt(reasCd), 75);
            }
        } else {
            inputError();
            custFilter = '0';
            retMsg = fileErrorMessage(LIT_CUSTFILENAME);
        }
    }

    // COBOL: 9500-STORE-FETCHED-DATA
    private void p9500StoreFetchedData() {
        cdPut(118, 11, acct.getAlpha(R_ID, 11));
        cdPut(34, 9, cust.getAlpha(K_ID, 9));
        cdPut(43, 25, cust.getAlpha(K_FN, 25));
        cdPut(68, 25, cust.getAlpha(K_MN, 25));
        cdPut(93, 25, cust.getAlpha(K_LN, 25));
        cdPut(129, 1, acct.getAlpha(R_STATUS, 1));
        cdPut(130, 16, xref.getAlpha(0, 16));

        fillRec(pg, OLD, 436, " ");

        os(A_ID, 11, acct.getAlpha(R_ID, 11));
        os(A_STATUS, 1, acct.getAlpha(R_STATUS, 1));
        pg.putZoned(OLD + A_BAL, 12, 2, true, zg(acct, R_BAL));
        pg.putZoned(OLD + A_CRED, 12, 2, true, zg(acct, R_CRED));
        pg.putZoned(OLD + A_CASH, 12, 2, true, zg(acct, R_CASH));
        pg.putZoned(OLD + A_CYCCR, 12, 2, true, zg(acct, R_CYCCR));
        pg.putZoned(OLD + A_CYCDB, 12, 2, true, zg(acct, R_CYCDB));
        os(A_OPEN, 4, acct.getAlpha(R_OPEN, 4));
        os(A_OPEN + 4, 2, acct.getAlpha(R_OPEN + 5, 2));
        os(A_OPEN + 6, 2, acct.getAlpha(R_OPEN + 8, 2));
        os(A_EXP, 4, acct.getAlpha(R_EXP, 4));
        os(A_EXP + 4, 2, acct.getAlpha(R_EXP + 5, 2));
        os(A_EXP + 6, 2, acct.getAlpha(R_EXP + 8, 2));
        os(A_REIS, 4, acct.getAlpha(R_REIS, 4));
        os(A_REIS + 4, 2, acct.getAlpha(R_REIS + 5, 2));
        os(A_REIS + 6, 2, acct.getAlpha(R_REIS + 8, 2));
        os(A_GROUP, 10, acct.getAlpha(R_GROUP, 10));

        os(C_ID, 9, cust.getAlpha(K_ID, 9));
        os(C_SSN, 9, cust.getAlpha(K_SSN, 9));
        os(C_DOB, 4, cust.getAlpha(K_DOB, 4));
        os(C_DOB + 4, 2, cust.getAlpha(K_DOB + 5, 2));
        os(C_DOB + 6, 2, cust.getAlpha(K_DOB + 8, 2));
        os(C_FICO, 3, cust.getAlpha(K_FICO, 3));
        os(C_FN, 25, cust.getAlpha(K_FN, 25));
        os(C_MN, 25, cust.getAlpha(K_MN, 25));
        os(C_LN, 25, cust.getAlpha(K_LN, 25));
        os(C_A1, 50, cust.getAlpha(K_A1, 50));
        os(C_A2, 50, cust.getAlpha(K_A2, 50));
        os(C_A3, 50, cust.getAlpha(K_A3, 50));
        os(C_ST, 2, cust.getAlpha(K_ST, 2));
        os(C_CTRY, 3, cust.getAlpha(K_CTRY, 3));
        os(C_ZIP, 10, cust.getAlpha(K_ZIP, 10));
        os(C_PH1, 15, cust.getAlpha(K_PH1, 15));
        os(C_PH2, 15, cust.getAlpha(K_PH2, 15));
        os(C_GOVT, 20, cust.getAlpha(K_GOVT, 20));
        os(C_EFT, 10, cust.getAlpha(K_EFT, 10));
        os(C_PRI, 1, cust.getAlpha(K_PRI, 1));
    }

    // COBOL: 9600-WRITE-PROCESSING
    private void p9600WriteProcessing() {
        ridAcctX = ccAcctId;

        respCd = cics.read(LIT_ACCTFILENAME, latin(ridAcctX), acct.bytes(), true);
        reasCd = 0;
        if (respCd != CicsContext.NORMAL) {
            inputError();
            msgIfOff(MSG_LOCK_ACCT);
            return;
        }

        ridCustX = cdStr(34, 9);

        respCd = cics.read(LIT_CUSTFILENAME, latin(ridCustX), cust.bytes(), true);
        reasCd = 0;
        if (respCd != CicsContext.NORMAL) {
            inputError();
            msgIfOff(MSG_LOCK_CUST);
            return;
        }

        p9700CheckChangeInRec();

        if (eq(retMsg, MSG_DATA_CHANGED)) return;

        // INITIALIZE ACCT-UPDATE-RECORD
        CobRecord au = new CobRecord(300);
        fillRec(au, 0, 300, " ");
        fillRec(au, 0, 11, "0");
        fillRec(au, 12, 12, "0");
        fillRec(au, 24, 12, "0");
        fillRec(au, 36, 12, "0");
        fillRec(au, 78, 12, "0");
        fillRec(au, 90, 12, "0");

        au.putAlpha(0, 11, ng(A_ID, 11));
        au.putAlpha(11, 1, ng(A_STATUS, 1));
        au.putZoned(12, 12, 2, true, zg(pg, NEW + A_BAL));
        au.putZoned(24, 12, 2, true, zg(pg, NEW + A_CRED));
        au.putZoned(36, 12, 2, true, zg(pg, NEW + A_CASH));
        au.putZoned(78, 12, 2, true, zg(pg, NEW + A_CYCCR));
        au.putZoned(90, 12, 2, true, zg(pg, NEW + A_CYCDB));
        au.putAlpha(48, 10, ng(A_OPEN, 4) + "-" + ng(A_OPEN + 4, 2) + "-" + ng(A_OPEN + 6, 2));
        au.putAlpha(58, 10, ng(A_EXP, 4) + "-" + ng(A_EXP + 4, 2) + "-" + ng(A_EXP + 6, 2));
        au.putAlpha(68, 10, acct.getAlpha(R_REIS, 10));
        au.putAlpha(68, 10, ng(A_REIS, 4) + "-" + ng(A_REIS + 4, 2) + "-" + ng(A_REIS + 6, 2));
        au.putAlpha(U_GROUP, 10, ng(A_GROUP, 10));

        // INITIALIZE CUST-UPDATE-RECORD
        CobRecord cu = new CobRecord(500);
        fillRec(cu, 0, 500, " ");
        fillRec(cu, K_ID, 9, "0");
        fillRec(cu, K_SSN, 9, "0");
        fillRec(cu, K_FICO, 3, "0");

        cu.putAlpha(K_ID, 9, ng(C_ID, 9));
        cu.putAlpha(K_FN, 25, ng(C_FN, 25));
        cu.putAlpha(K_MN, 25, ng(C_MN, 25));
        cu.putAlpha(K_LN, 25, ng(C_LN, 25));
        cu.putAlpha(K_A1, 50, ng(C_A1, 50));
        cu.putAlpha(K_A2, 50, ng(C_A2, 50));
        cu.putAlpha(K_A3, 50, ng(C_A3, 50));
        cu.putAlpha(K_ST, 2, ng(C_ST, 2));
        cu.putAlpha(K_CTRY, 3, ng(C_CTRY, 3));
        cu.putAlpha(K_ZIP, 10, ng(C_ZIP, 10));
        cu.putAlpha(K_PH1, 13, "(" + ng(C_PH1 + 1, 3) + ")" + ng(C_PH1 + 5, 3) + "-" + ng(C_PH1 + 9, 4));
        cu.putAlpha(K_PH2, 13, "(" + ng(C_PH2 + 1, 3) + ")" + ng(C_PH2 + 5, 3) + "-" + ng(C_PH2 + 9, 4));
        cu.putAlpha(K_SSN, 9, ng(C_SSN, 9));
        cu.putAlpha(K_GOVT, 20, ng(C_GOVT, 20));
        cu.putAlpha(K_DOB, 10, ng(C_DOB, 4) + "-" + ng(C_DOB + 4, 2) + "-" + ng(C_DOB + 6, 2));
        cu.putAlpha(K_EFT, 10, ng(C_EFT, 10));
        cu.putAlpha(K_PRI, 1, ng(C_PRI, 1));
        cu.putAlpha(K_FICO, 3, ng(C_FICO, 3));

        respCd = cics.rewrite(LIT_ACCTFILENAME, au.copyOut());
        reasCd = 0;
        if (respCd != CicsContext.NORMAL) {
            retMsg = pad(MSG_UPD_FAILED, 75);
            return;
        }

        respCd = cics.rewrite(LIT_CUSTFILENAME, cu.copyOut());
        reasCd = 0;
        if (respCd != CicsContext.NORMAL) {
            retMsg = pad(MSG_UPD_FAILED, 75);
            cics.syncpoint(true);
        }
    }

    // COBOL: 9700-CHECK-CHANGE-IN-REC
    private void p9700CheckChangeInRec() {
        boolean same = acct.getAlpha(R_STATUS, 1).equals(og(A_STATUS, 1))
            && zg(acct, R_BAL).compareTo(zg(pg, OLD + A_BAL)) == 0
            && zg(acct, R_CRED).compareTo(zg(pg, OLD + A_CRED)) == 0
            && zg(acct, R_CASH).compareTo(zg(pg, OLD + A_CASH)) == 0
            && zg(acct, R_CYCCR).compareTo(zg(pg, OLD + A_CYCCR)) == 0
            && zg(acct, R_CYCDB).compareTo(zg(pg, OLD + A_CYCDB)) == 0
            && acct.getAlpha(R_OPEN, 4).equals(og(A_OPEN, 4))
            && acct.getAlpha(R_OPEN + 5, 2).equals(og(A_OPEN + 4, 2))
            && acct.getAlpha(R_OPEN + 8, 2).equals(og(A_OPEN + 6, 2))
            && acct.getAlpha(R_EXP, 4).equals(og(A_EXP, 4))
            && acct.getAlpha(R_EXP + 5, 2).equals(og(A_EXP + 4, 2))
            && acct.getAlpha(R_EXP + 8, 2).equals(og(A_EXP + 6, 2))
            && acct.getAlpha(R_REIS, 4).equals(og(A_REIS, 4))
            && acct.getAlpha(R_REIS + 5, 2).equals(og(A_REIS + 4, 2))
            && acct.getAlpha(R_REIS + 8, 2).equals(og(A_REIS + 6, 2))
            && cobEq(lower(acct.getAlpha(R_GROUP, 10)), lower(og(A_GROUP, 10)));
        if (!same) {
            retMsg = pad(MSG_DATA_CHANGED, 75);
            return;
        }

        same = cobEq(upper(cust.getAlpha(K_FN, 25)), upper(og(C_FN, 25)))
            && cobEq(upper(cust.getAlpha(K_MN, 25)), upper(og(C_MN, 25)))
            && cobEq(upper(cust.getAlpha(K_LN, 25)), upper(og(C_LN, 25)))
            && cobEq(upper(cust.getAlpha(K_A1, 50)), upper(og(C_A1, 50)))
            && cobEq(upper(cust.getAlpha(K_A2, 50)), upper(og(C_A2, 50)))
            && cobEq(upper(cust.getAlpha(K_A3, 50)), upper(og(C_A3, 50)))
            && cobEq(upper(cust.getAlpha(K_ST, 2)), upper(og(C_ST, 2)))
            && cobEq(upper(cust.getAlpha(K_CTRY, 3)), upper(og(C_CTRY, 3)))
            && cust.getAlpha(K_ZIP, 10).equals(og(C_ZIP, 10))
            && cust.getAlpha(K_PH1, 15).equals(og(C_PH1, 15))
            && cust.getAlpha(K_PH2, 15).equals(og(C_PH2, 15))
            && num(cust.getAlpha(K_SSN, 9)) == num(og(C_SSN, 9))
            && cobEq(upper(cust.getAlpha(K_GOVT, 20)), upper(og(C_GOVT, 20)))
            && cust.getAlpha(K_DOB, 4).equals(og(C_DOB, 4))
            && cust.getAlpha(K_DOB + 5, 2).equals(og(C_DOB + 4, 2))
            && cust.getAlpha(K_DOB + 8, 2).equals(og(C_DOB + 6, 2))
            && cust.getAlpha(K_EFT, 10).equals(og(C_EFT, 10))
            && cust.getAlpha(K_PRI, 1).equals(og(C_PRI, 1))
            && num(cust.getAlpha(K_FICO, 3)) == num(og(C_FICO, 3));
        if (!same) {
            retMsg = pad(MSG_DATA_CHANGED, 75);
        }
    }

    // COBOL: ABEND-ROUTINE
    private void abendRoutine() {
        if (isAllLow(abendMsg)) abendMsg = pad("UNEXPECTED ABEND OCCURRED.", 72);
        abendCulprit = pad(LIT_THISPGM, 8);
        cics.sendText(pad(abendCode, 4) + abendCulprit + pad(abendReason, 50) + pad(abendMsg, 72));
        cics.abend("9999");
        ended = true;
    }
}
