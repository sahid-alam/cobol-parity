       IDENTIFICATION DIVISION.
       PROGRAM-ID. LDCARDXR.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT INF ASSIGN TO INFILE ORGANIZATION LINE SEQUENTIAL.
           SELECT OUTF ASSIGN TO OUTFILE ORGANIZATION INDEXED
               ACCESS MODE SEQUENTIAL RECORD KEY IS K
               ALTERNATE RECORD KEY IS AK
               FILE STATUS IS FS.
       DATA DIVISION.
       FILE SECTION.
       FD INF.
       01 IREC PIC X(50).
       FD OUTF.
       01 OREC.
           05 K PIC X(16).
           05 GAP PIC X(9).
           05 AK PIC X(11).
           05 TAIL PIC X(14).
       WORKING-STORAGE SECTION.
       01 FS PIC XX.
       01 EOF PIC X VALUE 'N'.
       01 N PIC 9(6) VALUE 0.
       PROCEDURE DIVISION.
           OPEN INPUT INF OUTPUT OUTF
           IF FS NOT = '00'
             DISPLAY 'OPEN FS=' FS
             STOP RUN RETURNING 8
           END-IF
           PERFORM UNTIL EOF = 'Y'
             READ INF AT END MOVE 'Y' TO EOF
               NOT AT END MOVE IREC TO OREC WRITE OREC
                 IF FS NOT = '00' DISPLAY 'WRITE FS=' FS ' ' K END-IF
                 ADD 1 TO N
             END-READ
           END-PERFORM
           CLOSE INF OUTF
           DISPLAY 'loaded cardxref: ' N
           STOP RUN.
