       IDENTIFICATION DIVISION.
       PROGRAM-ID. NEGOR.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT IN-FILE ASSIGN TO 'IN.DAT'
                  ORGANIZATION LINE SEQUENTIAL.
           SELECT OUT-FILE ASSIGN TO 'OUT.DAT'
                  ORGANIZATION LINE SEQUENTIAL.
       DATA DIVISION.
       FILE SECTION.
       FD  IN-FILE.
       01  IN-REC.
           05 IN-CODE PIC X.
           05 IN-AMT  PIC 9(5).
       FD  OUT-FILE.
       01  OUT-REC.
           05 OUT-AMT PIC 9(5).
       WORKING-STORAGE SECTION.
       01  WS-EOF PIC X VALUE 'N'.
       PROCEDURE DIVISION.
           OPEN INPUT IN-FILE OUTPUT OUT-FILE
           PERFORM UNTIL WS-EOF = 'Y'
              READ IN-FILE AT END MOVE 'Y' TO WS-EOF
              NOT AT END
                 IF IN-CODE NOT = 'A' OR 'B'
                    MOVE IN-AMT TO OUT-AMT
                    WRITE OUT-REC
                 END-IF
                 IF IN-CODE NOT = 'C'
                    MOVE IN-AMT TO OUT-AMT
                    WRITE OUT-REC
                 END-IF
              END-READ
           END-PERFORM
           CLOSE IN-FILE OUT-FILE
           STOP RUN.
