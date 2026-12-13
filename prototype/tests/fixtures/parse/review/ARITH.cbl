       IDENTIFICATION DIVISION.
       PROGRAM-ID. ARITH.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  BAL   PIC S9(09)V99.
       01  RATE  PIC S9(04)V99.
       01  MI    PIC S9(09)V99.
       01  TOT   PIC S9(09)V99.
       01  SMALL PIC S9(02)V99.
       01  U     PIC 9(3)V99.
       PROCEDURE DIVISION.
           MOVE -100.01 TO BAL MOVE 15.00 TO RATE
           COMPUTE MI = (BAL * RATE) / 1200
           DISPLAY 'MI ' MI
           MOVE 999999999.99 TO BAL MOVE 9999.99 TO RATE
           COMPUTE MI = (BAL * RATE) / 1200
           DISPLAY 'MI-OVF ' MI
           MOVE 99.99 TO SMALL
           ADD 1 TO SMALL
           DISPLAY 'ADD-OVF ' SMALL
           MOVE 99.99 TO SMALL
           ADD 1.5 TO SMALL ON SIZE ERROR DISPLAY 'SE'
           END-ADD
           DISPLAY 'ADD-SE ' SMALL
           MOVE 50 TO SMALL
           MOVE 999999.99 TO TOT
           ADD TOT TO SMALL
           DISPLAY 'ADDV-OVF ' SMALL
           COMPUTE U = -12.345
           DISPLAY 'U ' U
           STOP RUN.
