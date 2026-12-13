       IDENTIFICATION DIVISION.
       PROGRAM-ID. QREN.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-G.
           05  WS-FLAG PIC X VALUE 'A'.
       66  WS-ALIAS RENAMES WS-FLAG.
       PROCEDURE DIVISION.
           PERFORM UNTIL WS-FLAG = 'X'
              IF WS-FLAG = 'B'
                 DISPLAY 'THEN REACHED'
                 MOVE 'X' TO WS-FLAG
              ELSE
                 MOVE 'B' TO WS-ALIAS
              END-IF
           END-PERFORM
           STOP RUN.
