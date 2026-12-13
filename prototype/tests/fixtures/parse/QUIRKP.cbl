000100 IDENTIFICATION DIVISION.                                         QP000100
000200 PROGRAM-ID.    QUIRKP.                                           QP000200
000300* Synthetic program for parser tests: different names from        QP000300
000400* CBACT04C, one dead ELSE (flag only ever 'A' or 'X') and one     QP000400
000500* live ELSE (a third value 'B' makes it reachable).               QP000500
000600 ENVIRONMENT DIVISION.                                            QP000600
000700 INPUT-OUTPUT SECTION.                                            QP000700
000800 FILE-CONTROL.                                                    QP000800
000900     SELECT ORDER-FILE ASSIGN TO ORDERS                           QP000900
001000            ORGANIZATION IS INDEXED                               QP001000
001100            ACCESS MODE IS DYNAMIC                                QP001100
001200            RECORD KEY IS FD-ORD-KEY                              QP001200
001300            ALTERNATE RECORD KEY IS FD-ORD-CUST WITH DUPLICATES   QP001300
001400            FILE STATUS IS ORD-STATUS.                            QP001400
001500     SELECT OUT-FILE ASSIGN TO OUTFILE                            QP001500
001600            FILE STATUS IS OUT-STATUS.                            QP001600
001700 DATA DIVISION.                                                   QP001700
001800 FILE SECTION.                                                    QP001800
001900 FD  ORDER-FILE.                                                  QP001900
002000 01  FD-ORD-REC.                                                  QP002000
002100     05 FD-ORD-KEY             PIC 9(08).                         QP002100
002200     05 FD-ORD-CUST            PIC X(06).                         QP002200
002300     05 FILLER                 PIC X(26).                         QP002300
002400 FD  OUT-FILE.                                                    QP002400
002500 01  FD-OUT-REC                PIC X(40).                         QP002500
002600 WORKING-STORAGE SECTION.                                         QP002600
002700 COPY QREC.                                                       QP002700
002800 01  ORD-STATUS                PIC XX.                            QP002800
002900 01  OUT-STATUS                PIC XX.                            QP002900
003000 01  WS-DONE                   PIC X VALUE 'A'.                   QP003000
003100 01  WS-STATE                  PIC X VALUE 'A'.                   QP003100
003200 01  WS-PREV-CUST              PIC X(06) VALUE SPACES.            QP003200
003300 01  WS-SUM                    PIC S9(7)V99 VALUE 0.              QP003300
003400 01  WS-AVG                    PIC 9(5)V9.                        QP003400
003500 01  WS-BANNER                 PIC X(70) VALUE 'ORDER SUMMARY REPOQP003500
003600-    'RT FOR CUSTOMERS'.                                          QP003600
003700 PROCEDURE DIVISION.                                              QP003700
003800     OPEN INPUT ORDER-FILE OUTPUT OUT-FILE                        QP003800
003900     PERFORM UNTIL WS-DONE = 'X'                                  QP003900
004000        IF WS-DONE = 'A'                                          QP004000
004100           PERFORM 100-NEXT                                       QP004100
004200        ELSE                                                      QP004200
004300           PERFORM 300-FINISH                                     QP004300
004400        END-IF                                                    QP004400
004500     END-PERFORM                                                  QP004500
004600     PERFORM UNTIL WS-STATE = 'X'                                 QP004600
004700        IF WS-STATE = 'A'                                         QP004700
004800           MOVE 'B' TO WS-STATE                                   QP004800
004900        ELSE                                                      QP004900
005000           MOVE 'X' TO WS-STATE                                   QP005000
005100        END-IF                                                    QP005100
005200     END-PERFORM                                                  QP005200
005300     CLOSE ORDER-FILE OUT-FILE                                    QP005300
005400     STOP RUN.                                                    QP005400
005500 100-NEXT.                                                        QP005500
005600     READ ORDER-FILE NEXT RECORD INTO ORD-REC                     QP005600
005700         AT END MOVE 'X' TO WS-DONE                               QP005700
005800     END-READ                                                     QP005800
005900     IF ORD-CUST NOT= WS-PREV-CUST                                QP005900
006000        PERFORM 200-BREAK                                         QP006000
006100        MOVE ORD-CUST TO WS-PREV-CUST                             QP006100
006200     END-IF                                                       QP006200
006300     EVALUATE ORD-TYPE                                            QP006300
006400        WHEN 'R'                                                  QP006400
006500        WHEN 'S'                                                  QP006500
006600           ADD ORD-AMT TO WS-SUM                                  QP006600
006700        WHEN OTHER                                                QP006700
006800           CONTINUE                                               QP006800
006900     END-EVALUATE.                                                QP006900
007000 200-BREAK.                                                       QP007000
007100     COMPUTE WS-AVG ROUNDED = WS-SUM / 3                          QP007100
007200         ON SIZE ERROR MOVE 0 TO WS-AVG                           QP007200
007300     END-COMPUTE                                                  QP007300
007400     MOVE WS-AVG TO OUT-AVG                                       QP007400
007500     WRITE FD-OUT-REC FROM OUT-LINE.                              QP007500
007600 300-FINISH.                                                      QP007600
007700     DISPLAY WS-BANNER.                                           QP007700
