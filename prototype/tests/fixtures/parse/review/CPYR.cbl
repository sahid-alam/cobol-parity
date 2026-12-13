       IDENTIFICATION DIVISION.
       PROGRAM-ID. CPYR.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       COPY DCPY REPLACING ==:PFX:== BY ==IN1==.
       COPY DCPY
            REPLACING ==:PFX:== BY ==OUT1==.
       01  WS-TOT PIC S9(7)V99.
       01  WS-DONE PIC X.
       PROCEDURE DIVISION.
       MAIN-PARA.
           MOVE 1 TO IN1-AMT
           COPY PCPY
              REPLACING ==:AMT:== BY ==IN1-AMT==.
           DISPLAY WS-TOT
           STOP RUN.
