       IDENTIFICATION DIVISION.
       PROGRAM-ID. QINIT.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-FLAG PIC X.
       PROCEDURE DIVISION.
           PERFORM UNTIL WS-FLAG = 'X'
              IF WS-FLAG = SPACE
                 DISPLAY 'THEN REACHED'
              END-IF
              MOVE 'X' TO WS-FLAG
           END-PERFORM
           STOP RUN.
