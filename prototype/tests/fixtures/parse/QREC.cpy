      * Record with every layout feature the tolerant parser must size.
       01  ORD-REC.
           05  ORD-KEY                 PIC 9(08).
           05  ORD-CUST                PIC X(06).
           05  ORD-TYPE                PIC X.
               88  ORD-RETAIL          VALUE 'R'.
               88  ORD-SPECIAL         VALUES 'S' 'Z'.
           05  ORD-AMT                 PIC S9(5)V99.
           05  ORD-DATE                PIC X(08).
           05  ORD-DATE-N REDEFINES ORD-DATE.
               10  ORD-YYYY            PIC 9(04).
               10  ORD-MMDD            PIC 9(04).
           05  ORD-PACKED              PIC S9(7)V99 COMP-3.
           05  ORD-BIN                 PIC S9(4) COMP.
           05  ORD-LINES OCCURS 3 TIMES.
               10  ORD-QTY             PIC 9(03).
       01  OUT-LINE.
           05  FILLER                  PIC X(05) VALUE 'AVG: '.
           05  OUT-AVG                 PIC ZZ,ZZ9.9.
           05  FILLER                  PIC X(27) VALUE SPACES.
