       IDENTIFICATION DIVISION.
       PROGRAM-ID. QUIRKL.
      * Same dead-ELSE shape as QUIRKP, but the flags can change without
      * being named (LINKAGE: set by the caller; REDEFINES: shared
      * storage), so the parser must not claim the ELSE is unreachable.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01  WS-FLAG                   PIC X VALUE 'A'.
       01  WS-FLAG-ALT REDEFINES WS-FLAG PIC X.
       LINKAGE SECTION.
       01  LK-FLAG                   PIC X.
       PROCEDURE DIVISION USING LK-FLAG.
           PERFORM UNTIL LK-FLAG = 'X'
              IF LK-FLAG = 'A'
                 MOVE 'X' TO LK-FLAG
              ELSE
                 DISPLAY 'LINKAGE ELSE'
              END-IF
           END-PERFORM
           PERFORM UNTIL WS-FLAG = 'X'
              IF WS-FLAG = 'A'
                 MOVE 'X' TO WS-FLAG
              ELSE
                 DISPLAY 'REDEFINES ELSE'
              END-IF
           END-PERFORM
           GOBACK.
