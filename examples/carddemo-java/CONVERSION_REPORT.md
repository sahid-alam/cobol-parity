# carddemo: COBOL → Java conversion report

Source: `/home/user/cobol-parity/spike/carddemo`
Programs converted and compiling: **44/44**
(30,219 COBOL lines, 63 copybooks, 21 BMS maps, 55 JCL jobs)

| Program | Kind | Features | COBOL lines | Status | Java class | AI rounds |
|---|---|---|---|---|---|---|
| CBACT01C | batch | files, calls | 431 | ok | Cbact01c.java | 1 |
| CBACT02C | batch | files, calls | 179 | ok | Cbact02c.java | 1 |
| CBACT03C | batch | files, calls | 179 | ok | Cbact03c.java | 1 |
| CBACT04C | batch | files, calls | 653 | ok | Cbact04c.java | 1 |
| CBCUS01C | batch | files, calls | 179 | ok | Cbcus01c.java | 1 |
| CBEXPORT | batch | files, calls | 583 | ok | Cbexport.java | 1 |
| CBIMPORT | batch | files, calls | 488 | ok | Cbimport.java | 1 |
| CBPAUP0C | batch | ims | 387 | ok | Cbpaup0c.java | 1 |
| CBSTM03A | batch | files, calls | 925 | ok | Cbstm03a.java | 1 |
| CBSTM03B | subprogram | files | 231 | ok | Cbstm03b.java | 1 |
| CBTRN01C | batch | files, calls | 495 | ok | Cbtrn01c.java | 1 |
| CBTRN02C | batch | files, calls | 732 | ok | Cbtrn02c.java | 1 |
| CBTRN03C | batch | files, calls | 650 | ok | Cbtrn03c.java | 2 |
| COACCT01 | cics | cics, mq, calls | 621 | ok | Coacct01.java | 1 |
| COACTUPC | cics | cics | 4237 | ok | Coactupc.java | 1 |
| COACTVWC | cics | cics | 942 | ok | Coactvwc.java | 1 |
| COADM01C | cics | cics | 289 | ok | Coadm01c.java | 1 |
| COBIL00C | cics | cics | 573 | ok | Cobil00c.java | 2 |
| COBSWAIT | batch | calls | 42 | ok | Cobswait.java | 1 |
| COBTUPDT | batch | sql, files | 238 | ok | Cobtupdt.java | 1 |
| COCRDLIC | cics | cics | 1460 | ok | Cocrdlic.java | 1 |
| COCRDSLC | cics | cics | 888 | ok | Cocrdslc.java | 1 |
| COCRDUPC | cics | cics | 1561 | ok | Cocrdupc.java | 1 |
| CODATE01 | cics | cics, mq, calls | 525 | ok | Codate01.java | 1 |
| COMEN01C | cics | cics | 309 | ok | Comen01c.java | 1 |
| COPAUA0C | cics | cics, ims, mq, calls | 1027 | ok | Copaua0c.java | 1 |
| COPAUS0C | cics | cics, ims | 1033 | ok | Copaus0c.java | 2 |
| COPAUS1C | cics | cics, ims | 605 | ok | Copaus1c.java | 1 |
| COPAUS2C | cics | cics, sql | 245 | ok | Copaus2c.java | 1 |
| CORPT00C | cics | cics, calls | 650 | ok | Corpt00c.java | 1 |
| COSGN00C | cics | cics, files, calls | 261 | ok | Cosgn00c.java | 1 |
| COTRN00C | cics | cics | 700 | ok | Cotrn00c.java | 1 |
| COTRN01C | cics | cics | 331 | ok | Cotrn01c.java | 1 |
| COTRN02C | cics | cics, calls | 784 | ok | Cotrn02c.java | 1 |
| COTRTLIC | cics | cics, sql | 2099 | ok | Cotrtlic.java | 2 |
| COTRTUPC | cics | cics, sql | 1703 | ok | Cotrtupc.java | 1 |
| COUSR00C | cics | cics | 696 | ok | Cousr00c.java | 1 |
| COUSR01C | cics | cics | 300 | ok | Cousr01c.java | 1 |
| COUSR02C | cics | cics | 415 | ok | Cousr02c.java | 1 |
| COUSR03C | cics | cics | 360 | ok | Cousr03c.java | 1 |
| CSUTLDTC | subprogram | calls | 158 | ok | Csutldtc.java | 1 |
| DBUNLDGS | batch | ims, calls | 367 | ok | Dbunldgs.java | 1 |
| PAUDBLOD | batch | ims, files, calls | 370 | ok | Paudblod.java | 1 |
| PAUDBUNL | batch | ims, files, calls | 318 | ok | Paudbunl.java | 1 |

## Call graph (CALL / LINK / XCTL)
- CBACT01C → CEE3ABD, COBDATFT
- CBACT02C → CEE3ABD
- CBACT03C → CEE3ABD
- CBACT04C → CEE3ABD
- CBCUS01C → CEE3ABD
- CBEXPORT → CEE3ABD
- CBIMPORT → CEE3ABD
- CBSTM03A → CBSTM03B, CEE3ABD
- CBTRN01C → CEE3ABD
- CBTRN02C → CEE3ABD
- CBTRN03C → CEE3ABD
- COACCT01 → MQCLOSE, MQGET, MQOPEN, MQPUT
- COBSWAIT → MVSWAIT
- CODATE01 → MQCLOSE, MQGET, MQOPEN, MQPUT
- COPAUA0C → MQCLOSE, MQGET, MQOPEN, MQPUT1
- CORPT00C → CSUTLDTC
- COSGN00C → COADM01C, COMEN01C
- COTRN02C → CSUTLDTC
- CSUTLDTC → CEEDAYS
- DBUNLDGS → CBLTDLI
- PAUDBLOD → CBLTDLI
- PAUDBUNL → CBLTDLI

## JCL jobs
- CBPAUP0J: DFSRRC00
- DBPAUTP0: IEFBR14 → DFSRRC00
- LOADPADB: DFSRRC00
- UNLDGSAM: DFSRRC00
- UNLDPADB: IEFBR14 → DFSRRC00
- CREADB2: IKJEFT01 → IKJEFT01 → IEFBR14 → IKJEFT01 → IKJEFT01
- MNTTRDB2: IKJEFT01
- TRANEXTR: IEBGENER → IEBGENER → IEFBR14 → IKJEFT01 → IKJEFT01
- ACCTFILE: IDCAMS → IDCAMS → IDCAMS
- CARDFILE: SDSF → IDCAMS → IDCAMS → IDCAMS → IDCAMS → IDCAMS → IDCAMS → SDSF
- CBADMCDJ: DFHCSDUP
- CBEXPORT: IDCAMS → CBEXPORT
- CBIMPORT: CBIMPORT
- CLOSEFIL: SDSF
- COMBTRAN: SORT → IDCAMS
- CREASTMT: IDCAMS → SORT → IDCAMS → IEFBR14 → CBSTM03A
- CUSTFILE: SDSF → IDCAMS → IDCAMS → IDCAMS → SDSF
- DALYREJS: IDCAMS
- DEFCUST: IDCAMS → IDCAMS
- DEFGDGB: IDCAMS
- DEFGDGD: IDCAMS → IEBGENER → IDCAMS → IEBGENER → IDCAMS → IEBGENER
- DISCGRP: IDCAMS → IDCAMS → IDCAMS
- DUSRSECJ: IEFBR14 → IEBGENER → IDCAMS → IDCAMS
- ESDSRRDS: IEFBR14 → IEBGENER → IDCAMS → IDCAMS → IDCAMS → IDCAMS
- FTPJCLS: FTP
- INTCALC: CBACT04C
- INTRDRJ1: IDCAMS → IEBGENER
- INTRDRJ2: IDCAMS
- OPENFIL: SDSF
- POSTTRAN: CBTRN02C
- PRTCATBL: IEFBR14 → IDCAMS → SORT
- READACCT: IEFBR14 → CBACT01C
- READCARD: CBACT02C
- READCUST: CBCUS01C
- READXREF: CBACT03C
- REPTFILE: IDCAMS
- TCATBALF: IDCAMS → IDCAMS → IDCAMS
- TRANBKP: IDCAMS → IDCAMS → IDCAMS
- TRANCATG: IDCAMS → IDCAMS → IDCAMS
- TRANFILE: SDSF → IDCAMS → IDCAMS → IDCAMS → IDCAMS → IDCAMS → IDCAMS → SDSF
- TRANIDX: IDCAMS → IDCAMS → IDCAMS
- TRANREPT: IDCAMS → SORT → CBTRN03C
- TRANTYPE: IDCAMS → IDCAMS → IDCAMS
- TXT2PDF1: IKJEFT1B
- WAITSTEP: COBSWAIT
- XREFFILE: IDCAMS → IDCAMS → IDCAMS → IDCAMS → IDCAMS → IDCAMS
- CNJBATMP: IGYCRCTL → IEBGENER → HEWL
- CBLDBMS: IEBGENER → ASMA90 → HEWL → ASMA90 → IEBGENER → IEFBR14 → SDSF
- CICCMP: IGYCRCTL → IEBGENER → IEBGENER → HEWL → SDSF
- CIDBCMP: DSNHPC → DFHECP1$ → IGYCRCTL → HEWL → IKJEFT01 → IKJEFT01
- IMSMQCMP: DFHECP1$ → IGYCRCTL → IEBGENER → IEBGENER → IEBGENER → IEWL
- LISTFILS: IEFBR14 → IDCAMS
- RACFCMDS: IKJEFT01
- REPRTEST: IDCAMS
- SORTTEST: SORT

## Smoke test: JCL jobs run on the sample data

| Job | rc | Result |
|---|---|---|
| CBEXPORT | 0 | ok |
| CBIMPORT | 0 | ok |
| CREASTMT | 0 | ok |
| INTCALC | 0 | ok |
| POSTTRAN | 4 | ok |
| READACCT | 0 | ok |
| READCARD | 0 | ok |
| READCUST | 0 | ok |
| READXREF | 0 | ok |
| TRANREPT | 16 | abend |
| WAITSTEP | -1 | timeout |
