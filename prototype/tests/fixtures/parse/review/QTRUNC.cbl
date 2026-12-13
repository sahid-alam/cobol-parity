       IDENTIFICATION DIVISION.
       PROGRAM-ID. QTRUNC.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-FLAG PIC X VALUE 'A'.
       PROCEDURE DIVISION.
           PERFORM UNTIL WS-FLAG = 'X'
              IF WS-FLAG = 'B'
                 DISPLAY 'THEN REACHED'
                 MOVE 'X' TO WS-FLAG
              ELSE
                 MOVE 'BX' TO WS-FLAG
              END-IF
           END-PERFORM
           STOP RUN.
