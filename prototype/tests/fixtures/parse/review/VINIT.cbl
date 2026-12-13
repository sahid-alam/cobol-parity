       IDENTIFICATION DIVISION.
       PROGRAM-ID. VINIT.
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
       PROCEDURE DIVISION.
           PERFORM UNTIL WS-FLAG = 'X'
              IF WS-FLAG = SPACE
                 DISPLAY 'THEN REACHED'
                 MOVE 'X' TO WS-FLAG
              ELSE
                 INITIALIZE WS-G
              END-IF
           END-PERFORM
           STOP RUN.
