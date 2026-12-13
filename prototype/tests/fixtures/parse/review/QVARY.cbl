       IDENTIFICATION DIVISION.
       PROGRAM-ID. QVARY.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-N PIC 9 VALUE 0.
       PROCEDURE DIVISION.
           PERFORM UNTIL WS-N = 9
              IF WS-N = 0
                 PERFORM VARYING WS-N FROM 1 BY 1 UNTIL WS-N > 3
                    CONTINUE
                 END-PERFORM
              ELSE
                 DISPLAY 'ELSE REACHED'
                 MOVE 9 TO WS-N
              END-IF
           END-PERFORM
           STOP RUN.
