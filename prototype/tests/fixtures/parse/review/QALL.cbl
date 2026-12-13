       IDENTIFICATION DIVISION.
       PROGRAM-ID. QALL.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-FLAG PIC X VALUE ALL '*'.
       PROCEDURE DIVISION.
           PERFORM UNTIL WS-FLAG = 'X'
              IF WS-FLAG = '*'
                 DISPLAY 'THEN REACHED'
                 MOVE 'X' TO WS-FLAG
              END-IF
           END-PERFORM
           STOP RUN.
