      *> Probe: LINE SEQUENTIAL reads and INDEXED file statuses/order.
      *> Inputs: lineseq.txt, indexed.txt (env LSFILE, IXIN, IXFILE).
      *> FilesProbeTest replays the same steps on LineSeq/IndexedFile.
       IDENTIFICATION DIVISION.
       PROGRAM-ID. FILES.
       ENVIRONMENT DIVISION.
       INPUT-OUTPUT SECTION.
       FILE-CONTROL.
           SELECT LS-FILE ASSIGN TO LSFILE
               ORGANIZATION LINE SEQUENTIAL FILE STATUS IS LS-FS.
           SELECT IN-FILE ASSIGN TO IXIN
               ORGANIZATION LINE SEQUENTIAL FILE STATUS IS IN-FS.
           SELECT IX-FILE ASSIGN TO IXFILE
               ORGANIZATION INDEXED ACCESS DYNAMIC
               RECORD KEY IS IX-K
               ALTERNATE RECORD KEY IS IX-AK WITH DUPLICATES
               FILE STATUS IS IX-FS.
           SELECT IXU-FILE ASSIGN TO IXUFILE
               ORGANIZATION INDEXED ACCESS DYNAMIC
               RECORD KEY IS IXU-K
               ALTERNATE RECORD KEY IS IXU-AK
               FILE STATUS IS IX-FS.
       DATA DIVISION.
       FILE SECTION.
       FD LS-FILE.
       01 LS-REC     PIC X(10).
       FD IN-FILE.
       01 IN-REC     PIC X(12).
       FD IX-FILE.
       01 IX-REC.
          05 IX-K    PIC X(4).
          05 IX-AK   PIC X(3).
          05 IX-D    PIC X(5).
       FD IXU-FILE.
       01 IXU-REC.
          05 IXU-K   PIC X(4).
          05 IXU-AK  PIC X(3).
          05 IXU-D   PIC X(1).
       WORKING-STORAGE SECTION.
       01 LS-FS      PIC XX.
       01 IN-FS      PIC XX.
       01 IX-FS      PIC XX.
       01 N          PIC 99 VALUE 0.
       01 W-KEY      PIC X(4).
       01 W-ALT      PIC X(3).
       01 W-REC      PIC X(12).
       PROCEDURE DIVISION.
      *> LS <status> [<record>] for every READ until status 10
           OPEN INPUT LS-FILE
           PERFORM UNTIL LS-FS = '10' OR N > 20
               ADD 1 TO N
               READ LS-FILE
               IF LS-FS = '10'
                   DISPLAY 'LS ' LS-FS
               ELSE
                   DISPLAY 'LS ' LS-FS ' [' LS-REC ']'
               END-IF
           END-PERFORM
           CLOSE LS-FILE
      *> W <status> <record> for every WRITE, in file (not key) order
           OPEN INPUT IN-FILE OUTPUT IX-FILE
           PERFORM UNTIL IN-FS = '10'
               READ IN-FILE
               IF IN-FS NOT = '10'
                   WRITE IX-REC FROM IN-REC
                   DISPLAY 'W ' IX-FS ' ' IN-REC
               END-IF
           END-PERFORM
           CLOSE IN-FILE IX-FILE
           OPEN I-O IX-FILE
           MOVE 'K003' TO W-KEY PERFORM READ-KEY
           MOVE 'K009' TO W-KEY PERFORM READ-KEY
           MOVE 'k002' TO W-KEY PERFORM READ-KEY
           MOVE X'4BE93031' TO W-KEY PERFORM READ-KEY
           MOVE 'AAA' TO W-ALT PERFORM READ-ALT
           MOVE 'BBB' TO W-ALT PERFORM READ-ALT
           MOVE 'CCC' TO W-ALT PERFORM READ-ALT
           MOVE 'ZZZ' TO W-ALT PERFORM READ-ALT
           MOVE 'K005QQQnewd1' TO W-REC PERFORM REWRITE-REC
           MOVE 'AAA' TO W-ALT PERFORM READ-ALT
           MOVE 'QQQ' TO W-ALT PERFORM READ-ALT
           MOVE 'K009XXXnope1' TO W-REC PERFORM REWRITE-REC
           MOVE 'K003AAAupd03' TO W-REC PERFORM REWRITE-REC
           MOVE 'AAA' TO W-ALT PERFORM READ-ALT
           MOVE 'K005AAAback1' TO W-REC PERFORM REWRITE-REC
           MOVE 'K003MMMupd03' TO W-REC PERFORM REWRITE-REC
           MOVE 'AAA' TO W-ALT PERFORM READ-ALT
           MOVE 'K005' TO W-KEY PERFORM READ-KEY
           CLOSE IX-FILE
      *> S <status> [<record>] for sequential READ NEXT, one past the end
           OPEN INPUT IX-FILE
           MOVE 0 TO N
           PERFORM UNTIL IX-FS = '10' OR N > 20
               ADD 1 TO N
               READ IX-FILE NEXT RECORD
               PERFORM SHOW-SEQ
           END-PERFORM
           READ IX-FILE NEXT RECORD
           PERFORM SHOW-SEQ
           CLOSE IX-FILE
      *> U... unique alternate key (no WITH DUPLICATES)
           OPEN OUTPUT IXU-FILE
           MOVE 'U001AAAa' TO IXU-REC WRITE IXU-REC
           DISPLAY 'UW ' IXU-REC ' ' IX-FS
           MOVE 'U002BBBb' TO IXU-REC WRITE IXU-REC
           DISPLAY 'UW ' IXU-REC ' ' IX-FS
           MOVE 'U003AAAc' TO IXU-REC WRITE IXU-REC
           DISPLAY 'UW ' IXU-REC ' ' IX-FS
           CLOSE IXU-FILE
           OPEN I-O IXU-FILE
           MOVE 'U002AAAx' TO IXU-REC REWRITE IXU-REC
           DISPLAY 'URW ' IXU-REC ' ' IX-FS
           MOVE 'U001AAAy' TO IXU-REC REWRITE IXU-REC
           DISPLAY 'URW ' IXU-REC ' ' IX-FS
           MOVE 'U002CCCz' TO IXU-REC REWRITE IXU-REC
           DISPLAY 'URW ' IXU-REC ' ' IX-FS
           MOVE 'U003AAAc' TO IXU-REC WRITE IXU-REC
           DISPLAY 'UW ' IXU-REC ' ' IX-FS
           MOVE 'BBB' TO IXU-AK READ IXU-FILE KEY IS IXU-AK
           DISPLAY 'URA BBB ' IX-FS
           MOVE 'AAA' TO IXU-AK READ IXU-FILE KEY IS IXU-AK
           DISPLAY 'URA AAA ' IX-FS ' ' IXU-REC
           CLOSE IXU-FILE
           STOP RUN.
       READ-KEY.
           MOVE W-KEY TO IX-K
           READ IX-FILE KEY IS IX-K
           IF IX-FS(1:1) = '0'
               DISPLAY 'RK ' W-KEY ' ' IX-FS ' ' IX-REC
           ELSE
               DISPLAY 'RK ' W-KEY ' ' IX-FS
           END-IF.
       READ-ALT.
           MOVE W-ALT TO IX-AK
           READ IX-FILE KEY IS IX-AK
           IF IX-FS(1:1) = '0'
               DISPLAY 'RA ' W-ALT ' ' IX-FS ' ' IX-REC
           ELSE
               DISPLAY 'RA ' W-ALT ' ' IX-FS
           END-IF.
       REWRITE-REC.
           MOVE W-REC TO IX-REC
           REWRITE IX-REC
           DISPLAY 'RW ' W-REC ' ' IX-FS.
       SHOW-SEQ.
           IF IX-FS(1:1) = '0'
               DISPLAY 'S ' IX-FS ' ' IX-REC
           ELSE
               DISPLAY 'S ' IX-FS
           END-IF.
