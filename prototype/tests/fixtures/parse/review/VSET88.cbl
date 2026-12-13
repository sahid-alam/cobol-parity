       IDENTIFICATION DIVISION.
       PROGRAM-ID. VSET88.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT IN-FILE ASSIGN TO 'IN.DAT'
                  ORGANIZATION LINE SEQUENTIAL.
       DATA DIVISION.
       FILE SECTION.
       FD  IN-FILE.
       01  IN-REC PIC X(2).
       WORKING-STORAGE SECTION.
       01  WS-FLAG PIC X VALUE 'A'.
           88  F-A VALUE 'A'.
           88  F-B VALUE 'B'.
           88  F-X VALUE 'X'.
       PROCEDURE DIVISION.
           PERFORM UNTIL F-X
              IF F-B
                 DISPLAY 'THEN REACHED'
                 SET F-X TO TRUE
              ELSE
                 SET F-B TO TRUE
              END-IF
           END-PERFORM
           STOP RUN.
