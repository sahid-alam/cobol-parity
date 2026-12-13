       IDENTIFICATION DIVISION.
       PROGRAM-ID. PICS.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  R1.
           05  A1   PIC S9(5)V9(3).
           05  A2   PIC 9(3)V99.
           05  A3   PIC X.
           05  A4   PIC S9(5)V9(3) COMP-3.
           05  A5   PIC 9(4) COMP-3.
           05  A6   PIC S9(4) COMP.
           05  A7   PIC S9(5) BINARY.
           05  A8   PIC 9(18) COMP-5.
           05  A9   PIC S9(5) SIGN LEADING SEPARATE.
           05  A10  PIC S9(5) SIGN IS TRAILING SEPARATE CHARACTER.
           05  A11  PIC S9(5) LEADING SEPARATE.
           05  A12  PIC S9(3) TRAILING SEPARATE.
           05  A13  PIC ZZ,ZZ9.99-.
           05  A14  PIC $$$,$$9.99CR.
           05  A15  PIC 99/99/99.
           05  A16  PIC X(3)BX(2).
           05  A17  PIC 9(3) COMP-6.
           05  A18  PIC 9(7) COMP-X.
           05  A19  COMP-1.
           05  A20  COMP-2.
           05  A21  PIC S9(4) COMP SYNC.
           05  A22  PIC X.
           05  A23  PIC S9(9) COMP SYNCHRONIZED.
           05  A24  PIC X(2) JUST RIGHT.
           05  A25  PIC 9(3)PP.
           05  A26  PIC X.
           05  A27  PIC SVPP99.
           05  A28  PIC X.
           05  A29  PIC 9(5) PACKED-DECIMAL.
           05  A30  PIC 9 OCCURS 3.
           05  A31  PIC X.
           05  A32  BINARY-LONG.
           05  A33  PIC X.
           05  A34  POINTER.
           05  A35  PIC X.
           05  A36  INDEX.
           05  A37  PIC X.
           05  A38  PIC N(3).
           05  A39  PIC X.
           05  A41  PIC X.
       01  R2.
           05  B1   PIC X(4).
           05  B2   REDEFINES B1 PIC X(6).
           05  B3   PIC X.
       01  R3.
           05  C1   PIC 9(4) COMP-5.
           05  C2   PIC 9(2) COMP-5.
           05  C3   PIC S9(10) COMP.
       PROCEDURE DIVISION.
           STOP RUN.
