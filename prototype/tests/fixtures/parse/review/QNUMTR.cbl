       IDENTIFICATION DIVISION.
       PROGRAM-ID. QNUMTR.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-N PIC 9 VALUE 1.
       PROCEDURE DIVISION.
           PERFORM UNTIL WS-N = 2
              IF WS-N = 0
                 DISPLAY 'THEN REACHED'
                 MOVE 2 TO WS-N
              ELSE
                 MOVE 10 TO WS-N
              END-IF
           END-PERFORM
           STOP RUN.
