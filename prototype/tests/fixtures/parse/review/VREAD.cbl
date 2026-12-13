       IDENTIFICATION DIVISION.
       PROGRAM-ID. VREAD.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT IN-FILE ASSIGN TO 'IN.DAT'
                  ORGANIZATION LINE SEQUENTIAL.
       DATA DIVISION.
       FILE SECTION.
       FD  IN-FILE.
       01  IN-REC PIC X(2).
       WORKING-STORAGE SECTION.
       01  WS-G.
           05  WS-FLAG PIC X VALUE 'A'.
           05  WS-OTHER PIC X.
       PROCEDURE DIVISION.
           OPEN INPUT IN-FILE
           PERFORM UNTIL WS-FLAG = 'X'
              IF WS-FLAG = 'B'
                 DISPLAY 'THEN REACHED'
                 MOVE 'X' TO WS-FLAG
              ELSE
                 READ IN-FILE INTO WS-G
              END-IF
           END-PERFORM
           STOP RUN.
