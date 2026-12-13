       IDENTIFICATION DIVISION.
       PROGRAM-ID. QSECT.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-FLAG PIC X VALUE 'A'.
       PROCEDURE DIVISION.
       MAIN-SECTION SECTION.
       M1.
           PERFORM UNTIL WS-FLAG = 'X'
              PERFORM WORK-SECTION
              IF WS-FLAG = 'X'
                 DISPLAY 'THEN REACHED'
              END-IF
           END-PERFORM
           STOP RUN.
       WORK-SECTION SECTION.
       W1.
           MOVE 'X' TO WS-FLAG.
       W-EXIT.
           EXIT.
