       IDENTIFICATION DIVISION.
       PROGRAM-ID. QGRPV.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-G VALUE 'B'.
           05  WS-FLAG PIC X.
       PROCEDURE DIVISION.
           PERFORM UNTIL WS-FLAG = 'X'
              IF WS-FLAG = 'B'
                 DISPLAY 'THEN REACHED'
              END-IF
              MOVE 'X' TO WS-FLAG
           END-PERFORM
           STOP RUN.
