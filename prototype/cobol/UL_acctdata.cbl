       IDENTIFICATION DIVISION.
       PROGRAM-ID. ULACCTDA.
      * Unload the indexed account master to fixed 300-byte records.
      * Any status other than 00 (or 10 at end) stops with rc 8, so a
      * bad index can never loop forever.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT INF ASSIGN TO INFILE ORGANIZATION INDEXED
               ACCESS MODE SEQUENTIAL RECORD KEY IS K
               FILE STATUS IS FS.
           SELECT OUTF ASSIGN TO OUTFILE ORGANIZATION SEQUENTIAL.
       DATA DIVISION.
       FILE SECTION.
       FD INF.
       01 IREC.
           05 K PIC X(11).
           05 FILLER PIC X(289).
       FD OUTF.
       01 OREC PIC X(300).
       WORKING-STORAGE SECTION.
       01 FS PIC XX.
       01 EOF PIC X VALUE 'N'.
       PROCEDURE DIVISION.
           OPEN INPUT INF
           IF FS NOT = '00'
             DISPLAY 'OPEN FS=' FS
             STOP RUN RETURNING 8
           END-IF
           OPEN OUTPUT OUTF
           PERFORM UNTIL EOF = 'Y'
             READ INF NEXT AT END MOVE 'Y' TO EOF
               NOT AT END WRITE OREC FROM IREC
             END-READ
             IF FS NOT = '00' AND FS NOT = '10'
               DISPLAY 'READ FS=' FS
               STOP RUN RETURNING 8
             END-IF
           END-PERFORM
           CLOSE INF OUTF
           STOP RUN.
