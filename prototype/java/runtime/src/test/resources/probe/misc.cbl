      *> Probe: DISPLAY formats, MOVE, STRING and zoned store bytes.
      *> Every line is LABEL:payload. MiscProbeTest checks each label.
      *> Raw bytes are shown by DISPLAYing a group (G-...) around a field.
       IDENTIFICATION DIVISION.
       PROGRAM-ID. MISC.
       DATA DIVISION.
       WORKING-STORAGE SECTION.
       01 S92     PIC S9(9)V99.
       01 S42     PIC S9(4)V99.
       01 S31     PIC S9(3)V9.
       01 U11     PIC 9(11).
       01 U6      PIC 9(6).
       01 U52     PIC 9(5)V99.
       01 B9      PIC S9(9) COMP.
       01 B4      PIC S9(4) COMP.
       01 UB4     PIC 9(4) BINARY.
       01 B18     PIC S9(18) COMP.
       01 UB18    PIC 9(18) COMP.
       01 B2      PIC S9(2) COMP.
       01 UB9     PIC 9(9) COMP.
       01 G-MIX.
          05 FILLER  PIC X(3) VALUE 'AB'.
          05 GM-N    PIC S9(4)V99 VALUE -12.34.
          05 GM-LOW  PIC X(2) VALUE LOW-VALUES.
       01 G-S42.
          05 Z42     PIC S9(4)V99.
       01 G-S92.
          05 Z92     PIC S9(9)V99.
       01 G-S31.
          05 Z31     PIC S9(3)V9.
       01 G-U3.
          05 ZU3     PIC 9(3).
       01 G-U52.
          05 ZU52    PIC 9(5)V99.
       01 G-U6.
          05 ZU6     PIC 9(6).
       01 G-X10      PIC X(10) VALUE LOW-VALUES.
       01 G-X5       PIC X(5).
       01 G-X4       PIC X(4) VALUE 'abcd'.
       01 G-X11      PIC X(11).
       01 G-X6       PIC X(6).
       01 U4         PIC 9(4) VALUE 5.
       01 PARM-DATE  PIC X(10) VALUE '2022071800'.
       01 SUFFIX     PIC 9(6) VALUE 1.
       01 ACCT-ID    PIC 9(11) VALUE 1.
       01 T16        PIC X(16) VALUE LOW-VALUES.
       01 T30        PIC X(30) VALUE LOW-VALUES.
       01 T15        PIC X(15) VALUE ALL 'x'.
       01 T10        PIC X(10) VALUE ALL 'x'.
       01 T5         PIC X(5)  VALUE ALL 'x'.
       01 OVF        PIC X.
       01 OA         PIC S9(9)V99 VALUE 1.
       01 OB         PIC S9(4)V99 VALUE 1.
       01 OC3        PIC S9(5) VALUE 3.
       01 OC         PIC S9(5) VALUE 7000.
       01 G-R3.
          05 Z3      PIC S9(9)V999.
       01 G-R4.
          05 Z4      PIC S9(9)V9999.
       01 SRC        PIC X(12).
       01 LBL        PIC X(5).
       01 G-N4.
          05 N4      PIC 9(4).
       01 G-N42.
          05 N42     PIC S9(4)V99.
       01 G-V0.
          05 V0      PIC S9(4)V99 VALUE -0.
       PROCEDURE DIVISION.
      *> DISPLAY of elementary numeric DISPLAY items
           MOVE -19.53 TO S92
           DISPLAY 'DZ1:' S92
           MOVE 1953 TO S92
           DISPLAY 'DZ2:' S92
           MOVE 0 TO S92
           DISPLAY 'DZ3:' S92
           MOVE -12.34 TO S42
           DISPLAY 'DZ4:' S42
           MOVE 42 TO U11
           DISPLAY 'DZ5:' U11
           MOVE 7 TO U6
           DISPLAY 'DZ6:' U6
           COMPUTE S31 = -1000
           DISPLAY 'DZ7:' S31
           MOVE 12.5 TO U52
           DISPLAY 'DZ8:' U52
      *> DISPLAY of binary items
           MOVE 999 TO B9
           DISPLAY 'DB1:' B9
           MOVE -5 TO B9
           DISPLAY 'DB2:' B9
           MOVE 0 TO B9
           DISPLAY 'DB3:' B9
           MOVE -5 TO B4
           DISPLAY 'DB4:' B4
           MOVE 9999 TO B4
           DISPLAY 'DB5:' B4
           MOVE 65 TO UB4
           DISPLAY 'DB6:' UB4
           MOVE -123456789012345678 TO B18
           DISPLAY 'DB7:' B18
           MOVE 123 TO UB18
           DISPLAY 'DB8:' UB18
           MOVE 7 TO B2
           DISPLAY 'DB9:' B2
           MOVE 12345 TO UB9
           DISPLAY 'DB10:' UB9
           MOVE -999999999 TO B9
           DISPLAY 'DB11:' B9
      *> DISPLAY of a group: raw bytes; several items concatenated
           DISPLAY 'DG1:' G-MIX
           DISPLAY 'DL1:' 'ACCOUNT NOT FOUND: ' U11 '|' S42 '|'
      *> MOVE into zoned fields (raw bytes)
           MOVE -12.34 TO Z42
           DISPLAY 'MZ1:' G-S42
           MOVE 19.536 TO Z92
           DISPLAY 'MZ2:' G-S92
           MOVE -24.6912 TO Z92
           DISPLAY 'MZ3:' G-S92
           MOVE 123456.789 TO Z42
           DISPLAY 'MZ4:' G-S42
           MOVE -5 TO ZU3
           DISPLAY 'MZ5:' G-U3
           MOVE -19.53 TO S92
           MOVE S92 TO ZU52
           DISPLAY 'MZ6:' G-U52
           MOVE -0.001 TO Z42
           DISPLAY 'MZ7:' G-S42
           MOVE -1000 TO S92
           MOVE S92 TO Z31
           DISPLAY 'MZ8:' G-S31
           COMPUTE Z31 = -1000
           DISPLAY 'MZ9:' G-S31
           COMPUTE Z31 = -0.04
           DISPLAY 'MZ10:' G-S31
           COMPUTE Z31 ROUNDED = -0.05
           DISPLAY 'MZ11:' G-S31
           MOVE -12.34 TO S42
           MOVE S42 TO Z92
           DISPLAY 'MZ12:' G-S92
           MOVE 0 TO Z92
           DISPLAY 'MZ13:' G-S92
           MOVE -19.53 TO S92
           MOVE S92 TO Z42
           DISPLAY 'MZ14:' G-S42
           MOVE 987654.32 TO S92
           MOVE S92 TO Z31
           DISPLAY 'MZ15:' G-S31
      *> ADD 1 to an unsigned counter, with wrap-around at the top
           MOVE 999998 TO ZU6
           ADD 1 TO ZU6
           DISPLAY 'AU1:' G-U6
           ADD 1 TO ZU6
           DISPLAY 'AU2:' G-U6
      *> MOVE into alphanumeric fields
           MOVE 'DEFAULT' TO G-X10
           DISPLAY 'MA1:' G-X10
           MOVE 'ABCDEFGHIJKL' TO G-X5
           DISPLAY 'MA2:' G-X5
           MOVE SPACES TO G-X4
           DISPLAY 'MA3:' G-X4
           MOVE U11 TO G-X11
           DISPLAY 'MA4:' G-X11
           MOVE U4 TO G-X6
           DISPLAY 'MA5:' G-X6
      *> STRING ... DELIMITED BY SIZE
           STRING PARM-DATE, SUFFIX DELIMITED BY SIZE INTO T16
           DISPLAY 'SS1:' T16
           STRING 'Int. for a/c ', ACCT-ID DELIMITED BY SIZE INTO T30
           DISPLAY 'SS2:' T30
           MOVE 'N' TO OVF
           STRING 'ABCDEFGHIJ' 'KLMNOPQRST' DELIMITED BY SIZE INTO T15
               ON OVERFLOW MOVE 'Y' TO OVF
           END-STRING
           DISPLAY 'SS3:' T15 OVF
           MOVE 'N' TO OVF
           STRING 'AB' 'CD' DELIMITED BY SIZE INTO T10
               ON OVERFLOW MOVE 'Y' TO OVF
           END-STRING
           DISPLAY 'SS4:' T10 OVF
           MOVE 'N' TO OVF
           STRING 'ABCDE' DELIMITED BY SIZE INTO T5
               ON OVERFLOW MOVE 'Y' TO OVF
           END-STRING
           DISPLAY 'SS5:' T5 OVF
           MOVE ALL 'x' TO T5
           MOVE 'N' TO OVF
           STRING 'ABCDE' 'F' DELIMITED BY SIZE INTO T5
               ON OVERFLOW MOVE 'Y' TO OVF
           END-STRING
           DISPLAY 'SS6:' T5 OVF
      *> ARITHMETIC-OSVS intermediate alignment at other scales
      *> MD1: dmax 4 (target) -> 1/3 kept as 0.3333
           COMPUTE Z4 = OA / OC3 * OC3
           DISPLAY 'MD1:' G-R4
      *> MD2: (A*B) has scale 4 > dmax 3 -> quotient kept to 4 decimals
           COMPUTE Z3 = (OA * OB) / OC * OC
           DISPLAY 'MD2:' G-R3
      *> MD3: dmax 3 (target) -> 1/7000 kept as 0.000
           COMPUTE Z3 = OA / OC * OC
           DISPLAY 'MD3:' G-R3
      *> MOVE alphanumeric field (X(12), space padded) TO numeric
           MOVE 'MX1' TO LBL MOVE '42' TO SRC PERFORM MOVE-X
           MOVE 'MX2' TO LBL MOVE '1234567' TO SRC PERFORM MOVE-X
           MOVE 'MX3' TO LBL MOVE ' 12 ' TO SRC PERFORM MOVE-X
           MOVE 'MX4' TO LBL MOVE 'AB12' TO SRC PERFORM MOVE-X
           MOVE 'MX5' TO LBL MOVE '05' TO SRC PERFORM MOVE-X
           MOVE 'MX6' TO LBL MOVE ' ' TO SRC PERFORM MOVE-X
           MOVE 'MX7' TO LBL MOVE '-12' TO SRC PERFORM MOVE-X
           MOVE 'MX8' TO LBL MOVE '+12' TO SRC PERFORM MOVE-X
           MOVE 'MX9' TO LBL MOVE '1.5' TO SRC PERFORM MOVE-X
           MOVE 'MX10' TO LBL MOVE '12.34.5' TO SRC PERFORM MOVE-X
           MOVE 'MX11' TO LBL MOVE '1,234' TO SRC PERFORM MOVE-X
           MOVE 'MX12' TO LBL MOVE '-0' TO SRC PERFORM MOVE-X
           MOVE 'MX13' TO LBL MOVE '  -7.25' TO SRC PERFORM MOVE-X
           MOVE 'MX14' TO LBL MOVE '9876.54321' TO SRC PERFORM MOVE-X
           MOVE 'MX15' TO LBL MOVE '12 34' TO SRC PERFORM MOVE-X
           MOVE 'MX16' TO LBL MOVE '1-2' TO SRC PERFORM MOVE-X
           MOVE 'MX17' TO LBL MOVE '.5' TO SRC PERFORM MOVE-X
           MOVE 'MX18' TO LBL MOVE '-' TO SRC PERFORM MOVE-X
           MOVE 'MX19' TO LBL MOVE '123456789012' TO SRC PERFORM MOVE-X
           MOVE LOW-VALUES TO SRC MOVE 'MX0' TO LBL PERFORM MOVE-X
      *> MOVE alphanumeric literal TO numeric
           MOVE '05' TO N4 MOVE '05' TO N42
           DISPLAY 'ML1:' G-N4 '|' G-N42
           MOVE '1234567' TO N4 MOVE '1234567' TO N42
           DISPLAY 'ML2:' G-N4 '|' G-N42
           MOVE ' 12 ' TO N4 MOVE ' 12 ' TO N42
           DISPLAY 'ML3:' G-N4 '|' G-N42
      *> MOVE -0 and VALUE -0
           MOVE -0 TO N42
           DISPLAY 'MN1:' G-N42
           DISPLAY 'MN2:' G-V0
           STOP RUN.
       MOVE-X.
           MOVE SRC TO N4
           MOVE SRC TO N42
           DISPLAY LBL ':' G-N4 '|' G-N42.
