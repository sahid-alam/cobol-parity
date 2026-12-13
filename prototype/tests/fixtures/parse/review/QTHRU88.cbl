       IDENTIFICATION DIVISION.
       PROGRAM-ID. QTHRU88.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-FLAG PIC X VALUE 'C'.
           88  FLAG-LOW VALUE 'A' THRU 'M'.
       PROCEDURE DIVISION.
           PERFORM UNTIL WS-FLAG = 'X'
              IF FLAG-LOW
                 DISPLAY 'THEN REACHED'
                 MOVE 'X' TO WS-FLAG
              END-IF
           END-PERFORM
           STOP RUN.
