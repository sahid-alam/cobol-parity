       IDENTIFICATION DIVISION.
       PROGRAM-ID. DRV04.
      * JCL-style driver: PARM-DATE comes from the command line
      * (parity.cobol passes the spec's parm_date).
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 PARMS.
          05 PLEN PIC S9(4) COMP VALUE 10.
          05 PDATE PIC X(10).
       PROCEDURE DIVISION.
           ACCEPT PDATE FROM COMMAND-LINE
           CALL 'CBACT04C' USING PARMS
           STOP RUN.
