       IDENTIFICATION DIVISION.
       PROGRAM-ID. SIZES.
      * Every USAGE/SIGN form layout.py sizes; tests/test_layout.py
      * measures each item with GnuCOBOL (ADDRESS OF / BYTE-LENGTH).
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  S1.
           05  D1   PIC S9(5)V9(3).
           05  D2   PIC X(3).
           05  P1   PIC S9(5)V9(3) COMP-3.
           05  P2   PIC 9(4) PACKED-DECIMAL.
           05  P3   PIC S9(1) COMP-3.
           05  B1   PIC S9(4) COMP.
           05  B2   PIC S9(9) BINARY.
           05  B3   PIC 9(10) COMP-4.
           05  B4   PIC S9(18) COMPUTATIONAL.
           05  C1   PIC 9(2) COMP-5.
           05  C2   PIC 9(4) COMP-5.
           05  C3   PIC S9(5) COMP-5.
           05  C4   PIC 9(9) COMP-5.
           05  C5   PIC S9(10) COMP-5.
           05  C6   PIC 9(18) COMP-5.
           05  L1   PIC S9(5) SIGN LEADING SEPARATE.
           05  T1   PIC S9(3) TRAILING SEPARATE.
           05  L2   PIC S9(4) SIGN IS LEADING.
           05  F1   COMP-1.
           05  F2   COMP-2.
           05  PT   USAGE POINTER.
           05  IX   USAGE INDEX.
           05  E1   PIC ZZ,ZZ9.99-.
           05  E2   PIC $$$,$$9.99CR.
           05  G1.
               10  G1A  PIC X(2).
               10  G1B  REDEFINES G1A PIC 9(2).
               10  G1C  PIC 9 OCCURS 3.
           05  G2 USAGE COMP-3.
               10  G2A  PIC S9(7)V99.
               10  G2B  PIC 9(3).
           05  Z1   PIC X.
       01  S2 PIC X(7).
       01  S3 REDEFINES S2.
           05  S3A PIC 9(3).
           05  S3B PIC X(4).
       PROCEDURE DIVISION.
           STOP RUN.
