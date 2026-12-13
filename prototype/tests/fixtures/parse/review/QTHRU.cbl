       IDENTIFICATION DIVISION.
       PROGRAM-ID. QTHRU.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-FLAG PIC X VALUE 'A'.
       PROCEDURE DIVISION.
           PERFORM UNTIL WS-FLAG = 'X'
              PERFORM P1 THRU P3
              IF WS-FLAG = 'X'
                 DISPLAY 'THEN REACHED'
              END-IF
           END-PERFORM
           STOP RUN.
       P1.
           CONTINUE.
       P2.
           MOVE 'X' TO WS-FLAG.
       P3.
           EXIT.
