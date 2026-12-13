      *> Probe: COMPUTE / ADD / SUBTRACT store semantics under -std=ibm.
      *> Reads cases.txt (env CASES), one case per line:
      *>   ID 9(4), OP X(2), A S9(9)V99, B S9(4)V99, C S9(5), T S9(10)V99
      *> and DISPLAYs the inputs plus every target as raw zoned bytes.
      *> ArithProbeTest recomputes each target with the Java runtime.
       IDENTIFICATION DIVISION.
       PROGRAM-ID. ARITH.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT CASE-FILE ASSIGN TO CASES
               ORGANIZATION LINE SEQUENTIAL FILE STATUS IS CASE-FS.
       DATA DIVISION.
       FILE SECTION.
       FD CASE-FILE.
       01 CASE-IN.
          05 IN-ID   PIC 9(4).
          05 IN-OP   PIC XX.
          05 IN-A    PIC S9(9)V99.
          05 IN-B    PIC S9(4)V99.
          05 IN-C    PIC S9(5).
          05 IN-T    PIC S9(10)V99.
       WORKING-STORAGE SECTION.
       01 CASE-FS    PIC XX.
       01 OUT-REC.
          05 C-ID    PIC 9(4).
          05 FILLER  PIC X VALUE SPACE.
          05 C-OP    PIC XX.
          05 FILLER  PIC X VALUE SPACE.
          05 C-A     PIC S9(9)V99.
          05 FILLER  PIC X VALUE SPACE.
          05 C-B     PIC S9(4)V99.
          05 FILLER  PIC X VALUE SPACE.
          05 C-C     PIC S9(5).
          05 FILLER  PIC X VALUE SPACE.
          05 C-T     PIC S9(10)V99.
          05 FILLER  PIC X(3) VALUE ' | '.
      *>  T1 truncated, T2 ROUNDED (S9(9)V99, like WS-MONTHLY-INT)
          05 T1      PIC S9(9)V99.
          05 FILLER  PIC X VALUE SPACE.
          05 T2      PIC S9(9)V99.
          05 FILLER  PIC X VALUE SPACE.
      *>  T3 truncated, T4 ROUNDED into a narrow field
          05 T3      PIC S9(3)V9.
          05 FILLER  PIC X VALUE SPACE.
          05 T4      PIC S9(3)V9.
          05 FILLER  PIC X VALUE SPACE.
      *>  T5 unsigned
          05 T5      PIC 9(5)V99.
          05 FILLER  PIC X VALUE SPACE.
      *>  T6 ON SIZE ERROR (F6 = Y when it fired; T6 then keeps T)
          05 F6      PIC X.
          05 T6      PIC S9(9)V99.
          05 FILLER  PIC X VALUE SPACE.
      *>  T7 like ACCT-CURR-BAL
          05 T7      PIC S9(10)V99.
          05 FILLER  PIC X VALUE SPACE.
      *>  T8 ROUNDED + ON SIZE ERROR (F8 = Y when it fired)
          05 F8      PIC X.
          05 T8      PIC S9(5)V99.
       PROCEDURE DIVISION.
           OPEN INPUT CASE-FILE
           PERFORM UNTIL CASE-FS NOT = '00'
               READ CASE-FILE
               IF CASE-FS = '00'
                   PERFORM ONE-CASE
               END-IF
           END-PERFORM
           CLOSE CASE-FILE
           STOP RUN.
       ONE-CASE.
           MOVE IN-ID TO C-ID
           MOVE IN-OP TO C-OP
           MOVE IN-A TO C-A
           MOVE IN-B TO C-B
           MOVE IN-C TO C-C
           MOVE IN-T TO C-T
           MOVE C-T TO T1 T2 T3 T4 T5 T6 T7 T8
           MOVE 'N' TO F6 F8
           EVALUATE C-OP
           WHEN 'D1'
               COMPUTE T1 T2 ROUNDED T3 T4 ROUNDED T5 T7
                   = (C-A * C-B) / 1200
               COMPUTE T6 = (C-A * C-B) / 1200
                   ON SIZE ERROR MOVE 'Y' TO F6
               END-COMPUTE
               COMPUTE T8 ROUNDED = (C-A * C-B) / 1200
                   ON SIZE ERROR MOVE 'Y' TO F8
               END-COMPUTE
           WHEN 'D2'
               COMPUTE T1 T2 ROUNDED T3 T4 ROUNDED T5 T7
                   = (C-A * C-B) / C-C
               COMPUTE T6 = (C-A * C-B) / C-C
                   ON SIZE ERROR MOVE 'Y' TO F6
               END-COMPUTE
               COMPUTE T8 ROUNDED = (C-A * C-B) / C-C
                   ON SIZE ERROR MOVE 'Y' TO F8
               END-COMPUTE
           WHEN 'D3'
               COMPUTE T1 T2 ROUNDED T3 T4 ROUNDED T5 T7
                   = C-A / C-C * C-C
               COMPUTE T6 = C-A / C-C * C-C
                   ON SIZE ERROR MOVE 'Y' TO F6
               END-COMPUTE
               COMPUTE T8 ROUNDED = C-A / C-C * C-C
                   ON SIZE ERROR MOVE 'Y' TO F8
               END-COMPUTE
           WHEN 'D4'
               COMPUTE T1 T2 ROUNDED T3 T4 ROUNDED T5 T7
                   = C-A / C-B * 2
               COMPUTE T6 = C-A / C-B * 2
                   ON SIZE ERROR MOVE 'Y' TO F6
               END-COMPUTE
               COMPUTE T8 ROUNDED = C-A / C-B * 2
                   ON SIZE ERROR MOVE 'Y' TO F8
               END-COMPUTE
           WHEN 'D5'
               COMPUTE T1 T2 ROUNDED T3 T4 ROUNDED T5 T7
                   = 2 * (C-A / C-B)
               COMPUTE T6 = 2 * (C-A / C-B)
                   ON SIZE ERROR MOVE 'Y' TO F6
               END-COMPUTE
               COMPUTE T8 ROUNDED = 2 * (C-A / C-B)
                   ON SIZE ERROR MOVE 'Y' TO F8
               END-COMPUTE
           WHEN 'D6'
               COMPUTE T1 T2 ROUNDED T3 T4 ROUNDED T5 T7
                   = C-A / C-C
               COMPUTE T6 = C-A / C-C
                   ON SIZE ERROR MOVE 'Y' TO F6
               END-COMPUTE
               COMPUTE T8 ROUNDED = C-A / C-C
                   ON SIZE ERROR MOVE 'Y' TO F8
               END-COMPUTE
           WHEN 'M1'
               COMPUTE T1 T2 ROUNDED T3 T4 ROUNDED T5 T7
                   = C-A * C-B
               COMPUTE T6 = C-A * C-B
                   ON SIZE ERROR MOVE 'Y' TO F6
               END-COMPUTE
               COMPUTE T8 ROUNDED = C-A * C-B
                   ON SIZE ERROR MOVE 'Y' TO F8
               END-COMPUTE
           WHEN 'S1'
               COMPUTE T1 T2 ROUNDED T3 T4 ROUNDED T5 T7
                   = C-A - C-T
               COMPUTE T6 = C-A - C-T
                   ON SIZE ERROR MOVE 'Y' TO F6
               END-COMPUTE
               COMPUTE T8 ROUNDED = C-A - C-T
                   ON SIZE ERROR MOVE 'Y' TO F8
               END-COMPUTE
           WHEN 'AD'
               ADD C-A TO T1 T2 ROUNDED T3 T4 ROUNDED T5 T7
               ADD C-A TO T6
                   ON SIZE ERROR MOVE 'Y' TO F6
               END-ADD
               ADD C-A TO T8 ROUNDED
                   ON SIZE ERROR MOVE 'Y' TO F8
               END-ADD
           WHEN 'SB'
               SUBTRACT C-A FROM T1 T2 ROUNDED T3 T4 ROUNDED T5 T7
               SUBTRACT C-A FROM T6
                   ON SIZE ERROR MOVE 'Y' TO F6
               END-SUBTRACT
               SUBTRACT C-A FROM T8 ROUNDED
                   ON SIZE ERROR MOVE 'Y' TO F8
               END-SUBTRACT
           END-EVALUATE
           DISPLAY OUT-REC.
