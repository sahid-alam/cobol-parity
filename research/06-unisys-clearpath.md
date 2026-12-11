# 06 – Unisys ClearPath: technical environment and business context

Research date: 2026-12-11. Lane: Unisys-specific environment for a COBOL/FORTRAN -> Java/Go AI modernization pipeline (CodeRed'26, PS 01).
Legend: **[V]** = read on the cited page; **[S]** = only seen in a search snippet/summary (not opened); **UNVERIFIED** = not confirmed.

Important access caveat: Unisys Product Support docs (support.unisys.com) are **no longer public** (login needed; "Public access to the Product Support Website is no longer permitted") [V] https://www.support.unisys.com/aseries/docs/ClearPath-MCP-20.0/88077144-024/section-000068097.html . Real manual text therefore has to come from old public scans (bitsavers / archive.org / fourmilab), which is what the syntax examples below use.

---

## 1. Platforms and business context

### Two product lines (very different)
| | ClearPath MCP (Libra; ex Burroughs A-Series/B5000 lineage) | ClearPath OS 2200 (Dorado; ex Sperry/UNIVAC 1100) |
|---|---|---|
| Word | 48-bit tagged words (UNVERIFIED in sources I opened; well-known architecture fact) | 36-bit words, 6-bit Fieldata chars, optional 9-bit ASCII chars, ones' complement [V] https://en.wikipedia.org/wiki/Unisys_2200_Series_system_architecture |
| Languages | COBOL74, COBOL85, ALGOL (incl. DCALGOL, BDMSALGOL, DMALGOL), NEWP, C, Pascal, Fortran77, RPG; job control WFL; no assembler [V] https://en.wikipedia.org/wiki/Unisys_MCP_programming_languages | COBOL, FORTRAN, C, PLUS (Pascal-like), MASM assembler, ECL job control, plus full Java/J2EE (Tomcat/JBoss) [V] https://en.wikipedia.org/wiki/Unisys_OS_2200_programming_languages |
| DB | DMSII (+ Relational Database Server on top of DMSII) | DMS 2200 (CODASYL network), RDMS 2200 |
| TP | COMS, TPS, SDF forms | TIP (Transaction Interface Package), HVTIP, DPS screens |
| Latest rel. seen | MCP 22.0 (supported by AB Suite 10, Mar 2026) | OS 2200 21.0 |

Sources: https://www.unisys.com/announcements-and-updates/ecs/ab-suite-10-introduces-new-developer-security-and-modernization-capabilities/ [V]; https://en.wikipedia.org/wiki/OS_2200 [V] (TIP developed with United Airlines, later Air Canada; closed source, most source to licensed clients).

### Hardware / cloud (current)
- Hardware production ended early 2010s; both OSes run on x86 under emulation (Libra/Dorado now Intel-based; Software Series runs on VMware etc.) [V] https://en.wikipedia.org/wiki/OS_2200 and https://en.wikipedia.org/wiki/Burroughs_MCP.
- MCP on Azure (already by Aug 2023); **OS 2200 on Azure announced 2023-08-16**, "lift and shift ... no modification, refactoring or recompilation" [V] https://www.unisys.com/announcements-and-updates/ecs/new-capability-released-allowing-clearpath-os-2200/
- MCP on AWS (Sept 2024) [S] https://unisys.com/announcements-and-updates/ecs/clearpath-ecosystems-are-now-deployable-on-amazon-web-services ; OS 2200 Software Series on AWS plus "Titanium" tier (June 2025) [S] https://wwwqa.unisys.com/announcements-and-updates/ecs/clearpath-os-2200-software-series-breaks-new-ground-with-aws-deployment/
- Roadmap: only a 2024 deck (expired 2024-12-31) found; mentions Software Series 4.0 with native AWS 4Q 2025 [S] https://www.unisys.com/siteassets/microsites/clearpath-future-matters/group-2-clearpath-os-2200-roadmap-vision-24.pdf . No public dated 2026 roadmap found. Unisys internal horizon: "ClearPath Forward 2050" (CEO on Q4'25 call) [V] https://www.fool.com/earnings/call-transcripts/2026/02/25/unisys-uis-q4-2025-earnings-call-transcript/

### Customers / industries
- Unisys Investor Day-era commentary: ClearPath ~20% of revenue (~$400M/yr expected next two years); clients in ~120 countries; banking/financial services, state/municipal and foreign governments, some pharma; decades-long relationships; "data gravity, data sovereignty and security" make customers sticky [V] https://www.investing.com/news/transcripts/unisys-at-southwest-ideas-conference-ai-push-meets-balancesheet-repair-93CH-5037084
- Q4'25 call: key clients are financial services, government agencies, health care, travel/transportation. ECS segment FY25 $629M; license & support $428M, guided ~$415M 2026, ~$400M/yr 2027-28 [V] fool.com link above.
- Named on unisys.com: Job Service North Dakota, OTP Bank, The Co-operative Bank, DETRAN/BA, Lar Cooperativa Agroindustrial, Carnival (5.6B transactions/yr) [V] https://www.unisys.com/offerings/clearpath-forward
- Other (Wikipedia, unverified quality): Bank of China, MASkargo, Philippine Statistics Authority [S] https://en.wikipedia.com/wiki/Unisys
- Lotteries: **no source found** -> UNVERIFIED.
- Federal Reserve customized MCP historically [V] https://en.wikipedia.org/wiki/Burroughs_MCP
- US Air Force SBSS (1.2M lines COBOL on Unisys 2200, ~20,000 users, ~500k tx/day) converted to Java: see section 4 [V] https://besplaybook.github.io/BESPlaybook/modern/10-appendix-b

---

## 2. Languages and dialect traps (what breaks a standard parser)

### 2.1 MCP COBOL74 (ANSI X3.23-1974 + Unisys extensions)
Verified from the A Series COBOL ANSI-74 manuals (1991 scans; current equivalents are 86000296-211 Vol1 and 86000130-307 Vol2, gated):
- Vol 1: https://archive.org/details/bitsavers_burroughsA6000ASeriesCOBOLANSI74ProgrammingReferen_35061778
- Vol 2: https://archive.org/details/bitsavers_burroughsA0000ASeriesCOBOLANSI74ProgrammingReferen_23406784 (I downloaded the OCR text from archive.org and grepped it.)

Concrete extensions found [V]:
1. **Native character set is EBCDIC**, with `ASCII`/`NATIVE`/`EBCDIC` alphabet phrases and Unisys EBCDIC<->ASCII translation tables (Vol1 PROGRAM COLLATING SEQUENCE section, Appendix C).
2. **"Undigit" literals** (Unisys extension): hex pairs delimited by `@`, e.g. `@25@` = LF, a literal that standard lexers will mis-tokenize (Vol1 sec. 2, "Undigit (Unisys Extension)").
3. **Extra USAGE types**: `USAGE IS BINARY` (Unisys ext.: <= 11 digits = 1 word, not necessarily word aligned), `USAGE IS REAL` (1 word) and `DOUBLE` (2 words) floating point, no PICTURE allowed; `COMP` digits are 4-bit nibbles ("6 DISPLAY digits or 12 COMPUTATIONAL digits" per word), and COMP items may start mid-byte; REDEFINES of such items has special rules. A forum poster lists further extensions `EVENT, LOCK, TASK` as USAGEs [S] https://groups.google.com/g/comp.sys.unisys/c/bHjjMPjy-sM .
4. **`Kanji` items**, `$SET BINARYCOMP`-style compiler control records in column 1 (the `$` option cards) [S, via the forum thread above]. Sequence area uses 6-digit numbers in cols 1-6 as in standard COBOL; examples show `023200` style numbering.
5. **DMSII verbs are first-class COBOL statements** and DATA-BASE SECTION (not EXEC SQL): `FIND`, `LOCK`/`MODIFY` (synonyms), `STORE`, `CREATE`, `DELETE`, `SET`, `SECURE`, `ASSIGN`, `OPEN`/`CLOSE`, `BEGIN-TRANSACTION`/`END-TRANSACTION`, `DMSTATUS` function; plus `INVOKE ... FROM DICTIONARY` (ADDS repository), TPS/COMS (`RECEIVE`, `SEND`) and transaction-base extensions.
6. `ON EXCEPTION` is attached to data management statements (not ON SIZE ERROR / INVALID KEY), and `CALL SYSTEM DMTERMINATE`.

Verbatim example (Vol 2, sailboat-race sample, COMS + DMSII; OCR cleanup mine):
```cobol
FIND RACE-SET AT RACE-ID = MSG-AE-RACE-ID
    ON EXCEPTION
        IF DMSTATUS (NOTFOUND)
            MOVE "RACE DOES NOT EXIST" TO MSG-STATUS
            PERFORM 900-SEND-MSG
            GO TO 300-ADD-ENTRY-EXIT
        ELSE
            CALL SYSTEM DMTERMINATE.
CREATE ENTRY.
MOVE MSG-AE-NAME TO ENTRY-BOAT-NAME.
...
BEGIN-TRANSACTION COMS-IN USING MSG-TEXT NO-AUDIT RDS
    ON EXCEPTION
        IF DMSTATUS (ABORT) GO TO 300-ADD-ENTRY-EXIT
        ELSE CALL SYSTEM DMTERMINATE.
MOVE COMS-IN-RST-LOC TO RDS-LOCATOR.
STORE ENTRY.
IF DMSTATUS (DMERROR) MOVE "STORE ERROR" TO MSG-STATUS
ELSE MOVE "RACE ADDED" TO MSG-STATUS.
END-TRANSACTION COMS-OUT AUDIT RDS ...
```
Other verbatim DMSII statements from the same manual: `LOCK STRUCTURE VENDOR-DATA.`, `LOCK FIRST EMP AT DEPT-NO = 1019 ON EXCEPTION MOVE 0 TO POP-EMP (1019).`, `MODIFY EMP AT EMP-NO = IN-SSN ON EXCEPTION ...`, `SET NAMESET TO BEGINNING.`, `FIND SI OF D1 AT A=V.` (qualification), `LOCK ENTRY-RACE-SET AT ENTRY-RACE-ID = MSG-DE-RACE-ID AND ENTRY-BOAT-ID = MSG-DE-ID`. Selection expressions are used in FIND/LOCK/MODIFY/DELETE/SECURE. A `DB DBASE.` declaration sits in DATA-BASE SECTION after FILE SECTION. Executing FIND/MODIFY/LOCK on a NULL link item raises an exception.

Migration tooling Unisys ships: a COBOL Migration Tool that filters COBOL68/74 source toward COBOL85 (needs a COBOL85 license) [V-snippet] https://www.support.unisys.com/aseries/docs/ClearPath-MCP-20.0/88077144-024/section-000068097.html . Practical implication: many sites have COBOL74 *and* COBOL85 mixed.

### 2.2 MCP ALGOL / NEWP / DMALGOL / WFL
- ALGOL is the dominant systems/app language on MCP (DCALGOL = data comms, BDMSALGOL = DMSII access sets, DMALGOL = DMSII engine; NEWP = OS language, converted from ESPOL) [V] https://en.wikipedia.org/wiki/Unisys_MCP_programming_languages and https://en.wikipedia.org/wiki/Burroughs_MCP . TSRI/Unicon list COBOL, Assembler and ALGOL as business-logic sources on ClearPath [V] https://www.uctnet.com/legacy_migration_unisys_clearpath.htm
- WFL: `BEGIN JOB`; `COMPILE X WITH ALGOL LIBRARY; ...; RUN`; conditional on `COMPILEDOK` task attribute; END JOB auto-added [S] https://support.unisys.com/aseries/docs/ClearPath-MCP-21.0/86001047-518/index.html (WFL Programming Reference Manual 8600 1047, gated; exact examples not retrieved -> UNVERIFIED syntax). Public WFL Wikipedia: https://www.Wikipedia.org/wiki/Work_Flow_Language [S].
- No public ALGOL/NEWP/DMALGOL source for current MCP found. Old B5500 ALGOL/COBOL is public (section 5).

### 2.3 OS 2200 languages
- Compilers: UCOB (Universal Compiling System COBOL, COBOL-85), ACOB (older ASCII COBOL), FORTRAN (FTN/UFTN), C, PLUS, MASM; linkers @MAP (collector) and @LINK [V partial] https://en.wikipedia.org/wiki/Unisys_OS_2200_programming_languages . Wikipedia page did not cover ECL/UCOB/ACOB detail.
- **Character/word traps [V/S]:**
  - Fieldata = 6-bit chars, 6 per 36-bit word; ASCII = 9-bit "quarter-words", 4 per word; "most significant bit in every 9-bit byte is lost" on naive ASCII FTP [V] https://en.wikipedia.org/wiki/Unisys_2200_Series_system_architecture ; https://groups.google.com/g/comp.sys.unisys/c/bHjjMPjy-sM
  - Ones' complement arithmetic: negative binary = complement of all bits, no distinct negative zero issue handling [V] forum thread above and Wikipedia link above.
  - COMP storage differs per compiler: ACOB COMP is binary sized by digits (1-2 digits=1 byte ... 16-18 digits=7 bytes; sign in MSB), UCOB COMP is stored like DISPLAY by default but a COMPAT option switches to ACOB layout [V forum, unofficial]. Official OS 2200 catalog lists data formats ASCII, Fieldata, quarter- and sixth-word binary, single/double float [S] https://www.unisys.com/siteassets/collateral/software-release-announcement/ss-78505252022-cpos220019-softwareprodcatalog.pdf
  - The ASCII COBOL compiler treats ASCII as standard data mode at source and object time [S, same catalog].
- **ECL (control language):** statements start with `@` (`@RUN`, `@ASG`, `@XQT`, `@ADD`, `@FIN`), immediate commands `@@`, file names like `PERSONNEL*EMPLOYEES(+1)`, compile call `@FOR[,options] source,object` [V] https://en.wikipedia.org/wiki/OS_2200 . Old reference manuals (1970s EXEC 8) public: https://fourmilab.ch/documents/univac/manuals/pdf/1108/UP4144_Rev2_1100_OS_Programmers_Reference_1971.pdf [S]; OS 1100 ASCII COBOL Supplementary Reference (UP-8584, 1988): https://fourmilab.ch/documents/univac/manuals/pdf/Software/UP8584.pdf [S, not opened].
- No verbatim UCOB/ACOB code sample found in public sources -> UNVERIFIED; the official UCS COBOL Programming Reference Manual is gated.

### 2.4 FORTRAN
FORTRAN on 2200 is mostly legacy engineering code (an ancient FORTRAN V compiler is still used for a 1960s application) [V] Wikipedia OS 2200 languages page. FORTRAN on MCP is Fortran77 only [V]. No concrete dialect examples found -> UNVERIFIED; plan on 36-bit REAL/DOUBLE, Fieldata Hollerith constants.

---

## 3. Data stores and migration

- **DMSII** (MCP): described by DASDL; data sets, sets (indexes), subsets, embedded structures, links (see "NULL link item" in manual), audit trail, restart data sets (RDS), COMS integration. COBOL accesses it through native verbs (section 2.1). Unisys also sells a **Relational Database Server** (SQL engine on top of DMSII) so DMSII data can be queried relationally without conversion [S] https://www.digm.com/UNITE/2017/2017-MCP-4055-Using-New-MCPSQL.pdf
- **DMS 2200** (CODASYL network DB, DML verbs in COBOL), **RDMS 2200** (relational), **TIP/HVTIP** for transactions. No public Unisys DMS 2200 manual found; closest public CODASYL COBOL DML refs are other vendors (Prime/DEC/HP) and NBSIR 74-500 [S] https://nvlpubs.nist.gov/nistpubs/Legacy/IR/nbsir74-500.pdf (DMS 2200 specifics UNVERIFIED).
- **Unisys Data Exchange**: moves DMSII (changes + bulk) to Microsoft SQL Server and other relational targets [S] https://www.support.unisys.com/aseries/docs/ClearPath-MCP-20.0/88077144-024/section-000068039.html . Investor messaging: Data Exchange + ePortal move data to support AI/analytics [V] fool.com Q4 call.
- Third parties: Unicon converts ClearPath DBs to DB2/Oracle/SQL Server/Teradata, indexed files to ISAM, program file-access logic to RDBMS optionally; batch ECL/WFL -> .bat/shell/Perl; screens TIP/DPS & COMS/SDF -> COBOL Screen Section/WinForms/ASPX [V] https://www.uctnet.com/legacy_migration_unisys_clearpath.htm . VerraDyne: MCP -> Micro Focus/Fujitsu COBOL, VB.NET, C# and SQL Server/Oracle/MySQL [S] https://verradyne.com/unisys-clearpath.html
- Real worked example (2200 DMS): USAF SBSS DMS network DB (>1M lines of DMS COBOL) was converted first to COBOL-with-SQL, then Java-with-SQL [V] https://besplaybook.github.io/BESPlaybook/modern/10-appendix-b

**Suggested relational mapping (our design inference, not a vendor source):** data set -> table; DMSII key/set -> unique/non-unique index + FK; embedded group/OCCURS -> child table (or JSONB); link item -> FK nullable; `FIND ... AT key = x` -> `SELECT ... WHERE`; `LOCK/MODIFY` -> `SELECT ... FOR UPDATE`; `STORE/CREATE` -> INSERT; `BEGIN/END-TRANSACTION` -> DB transaction (audit/RDS semantics need explicit design); `DMSTATUS(NOTFOUND)` -> empty result/exception mapping; set currency (implicit "current record" after FIND) is the hard part because SQL has no currency, so generate a repository class that holds currency state.

---

## 4. Unisys's own modernization offerings and public AI messaging

- **ClearPath Application Services**: modernization, development, AI integration; "incremental modernization" [V partial] https://www.unisys.com/offerings/clearpath-forward ; https://china.unisys.com/siteassets/collateral/solution-brief/sb-3468-7446-modernize-your-mainframe-ecosystem.pdf [S]
- **AB Suite** (Agile Business Suite; model-driven, LDL+ language, generates code): **AB Suite 10.0 announced 2026-03-18** — cleaner LDL+, auto-complete, TLS 1.3, DB encryption, code signing, REST API generation, IPv6; supports MCP 22.0, OS 2200 21.0, Windows Server 2025, .NET 8, SQL Server 2022. Explicitly **no AI features and no Java target** mentioned [V] https://www.unisys.com/announcements-and-updates/ecs/ab-suite-10-introduces-new-developer-security-and-modernization-capabilities/ . (Takeaway: Unisys' own tooling targets .NET/SQL Server, so **Java/Go output is a gap we can fill**.)
- **ePortal** ("app store for ClearPath Forward") and **Data Exchange** [V] investing.com link in section 1.
- **ClearPath Cloud Transition Services** (MCP & OS 2200 to AWS/Azure private/public cloud, lift-and-shift) [S] https://china.unisys.com/product-info-sheet/ecs/clearpath-cloud-transition-services-for-mcp-software-series/
- **ClearPath MCP Developer Studio** ("develop, modernize and maintain applications for MCP") [V] https://www.unisys.com/product-info-sheet/ecs/clearpath-mcp-developer-studio ; **Eclipse 2200 IDE** for OS 2200 [S] https://www.support.unisys.com/pub/2200/ide/Eclipse-2200-4-7-0/Eclipse-2200-IDE-Getting-Started-v4.1.pdf
- OS 2200 19.0 "ClearPath Extension Kit" makes Python and Java standard supported languages on 2200 [S, via Microsoft doc summary] https://learn.microsoft.com/en-us/azure/architecture/example-scenario/mainframe/migrate-unisys-dorado-mainframe-apps-with-astadia-micro-focus

### AI + modernization: what Unisys publicly says
- **CEO (Q4'25 call, 2026-02-25):** code refactoring is "kind of the easy part"; the hard part is running mission-critical workloads at scale/secure; AI "net-net ... a positive to drive more demand to the platform"; "the key is really access of that data. Not necessarily what code it is written in" [V] https://www.fool.com/earnings/call-transcripts/2026/02/25/unisys-uis-q4-2025-earnings-call-transcript/ . Management: "AI is driving, not replacing mainframe workloads"; AI "net tailwind"; investing in "code assistance and other AI tools" to let clients "modernize without replacing core systems" [V] https://www.investing.com/news/transcripts/unisys-at-southwest-ideas-conference-ai-push-meets-balancesheet-repair-93CH-5037084 ; 2026 Investor Day deck lists "Agentic AI + code assistants" under ClearPath momentum [S; PDF >10MB, not read] https://www.unisys.com/siteassets/investor-relations/presentations/2026-unisys-investor-day.pdf
  - The literal phrase "trusted core" was not found on unisys.com pages I read; closest is security/resilience/availability/scalability language and "modernize ... without disruption".
- **Unisys Intelligence Accelerator** (agentic platform: enterprise context, governance, orchestration) and "AI-Driven Development Maturity Assessment" [V] https://www.unisys.com/ebook/cis/breaking-legacy-chains-with-ai-augmented-application-modernization/ ; AI-augmented modernization pitch: "outdated, undocumented legacy systems" and AI to streamline documentation [V same].
- **Nationwide Insurance case study:** GenAI assistant (OpenAI Assistants/GPT-4o, Eclipse plugin, CI/CD integrated) built in 9 weeks; assessment reports, legacy-to-microservice conversion, JUnit generation, dead-code removal, side-by-side original/converted code with AI-labelled output, human review and random sampling; 90% code coverage on one app. NOTE: this is Java/Eclipse app modernization, **not ClearPath** [V] https://www.unisys.com/our-clients/ni-modernizing-apps-with-ai-power/
- No 2025-26 Unisys press release for an AI tool that reads ALGOL/COBOL74/DMSII found -> **UNVERIFIED that none exists**; seems an open white space.

### Partners / existing ClearPath -> Java/.NET migration vendors
- **Astadia + Micro Focus**: Dorado/2200 -> Azure keeping code, data model and screens (OpenMCS emulates TIP etc.) [S] https://learn.microsoft.com/en-us/azure/architecture/example-scenario/mainframe/migrate-unisys-dorado-mainframe-apps-with-astadia-micro-focus ; Astadia white paper (Unisys MCP/OS2200 to OpenShift/IBM) not readable [S] https://assets-global.website-files.com/5fc56616a48f275790d5e4c0/603e511ae5a1e274f8fb98ac_Astadia_Unisys_OpenShift_IBM_WP.pdf
- **TSRI** (JANUS Studio): automated COBOL->Java for USAF SBSS (Unisys 2200), then semi-automated refactoring to strip COBOL design patterns; "Hybrid AI" (deterministic + generative) post Nov 2025; 35+ input gateways [V] https://besplaybook.github.io/BESPlaybook/modern/10-appendix-b , https://tsri.com/tag/unisys-cobol
- **Unicon**, **VerraDyne** (section 3), **MSS** (COBOL->Java + DMSII->relational, vendor claim) [S] https://www.slideshare.net/slideshow/mss-value-proposition/7938452 . Astadia/Rocket/Modern Systems specifics for DMSII not confirmed.
- Lesson from SBSS: mechanical 1:1 conversion yields "COBOL-shaped Java"; phase-2 idiomatic refactor is the value. [V] besplaybook link.

---

## 5. Sample code and test environments

| Resource | What | Status |
|---|---|---|
| A Series COBOL ANSI-74 manuals Vol1/Vol2 (1991) | full syntax + sample programs with DMSII/COMS | Public scan. https://archive.org/details/bitsavers_burroughsA0000ASeriesCOBOLANSI74ProgrammingReferen_23406784 ; DMSII Interpretive Interface manual at https://www.bitsavers.org/pdf/burroughs/LargeSystems/A-Series/MCP_3.9/86000155-000_A_Series_DMSII_Interpretive_Interface_Programming_Reference_Manual_3.9.0_Sep91.pdf (scanned 345-page PDF; downloaded fine with curl, WebFetch got 403) |
| Current MCP/OS2200 manuals | all of them | Gated (Unisys support login) |
| retro-b5500 emulator (Paul Kimpel) | B5500 in browser (JS), MIT license; Mark XIII (1971) MCP release under Unisys educational/hobbyist license; hosted at https://phkimpel.us/B5500/ | [V] https://github.com/pkimpel/retro-b5500 . 1971 era: ALGOL/COBOL(68)/Fortran(66) only, **not** COBOL74/DMSII; useful only as a toy. Software repo https://github.com/essentialexch/B5500-software [S] |
| **ClearPath MCP Express / OS 2200 Express** | Windows PC versions of full OS, "available immediately at no cost", annual renewable license, for learning/testing (announced 2016-03-30) | [V] https://www.unisys.com/news-release/unisys-rolls-out-express-versions-of-flagship-clearpath-forward-software/ . Current availability **UNVERIFIED**: registration-gated, a 2020 poster never received the download email [V] https://classiccmp.org/pipermail/cctech/2020-July/044799.html ; 2021 forum claims no further updates [S]. |
| MCP Developer Studio Personal Edition | paid, portable dev/test; old reseller quote ~$6,000 [S] https://unisys.com/siteassets/collateral/pi-sheet/pi-01252024-clearpathmcpdeveloperstudio.pdf (Express/Personal not mentioned on product page) |
| OS 2200 free virtual Windows edition (2016) for educational use | [V] https://en.wikipedia.org/wiki/OS_2200 |
| UNIVAC 1100 emulators | Only bare-bones 1100/40 DOS emulator with no software found [S] https://sites.google.com/view/univacemulators ; no open-source OS 2200 emulator confirmed (UNVERIFIED) |
| UNIVAC/EXEC 8 historical manuals | https://fourmilab.ch/documents/univac/manuals/ , bitsavers univac/1100 | public |

Recommendation: **do not depend on a live ClearPath box.** Build the test corpus from (a) the bitsavers COBOL74 Vol2 sample programs, (b) hand-written COBOL74+DMSII and UCOB+DMS snippets modeled on the verbatim examples above, (c) a synthetic DASDL. Try the MCP Express registration early in case it still works. Also GnuCOBOL cannot compile these (DMSII verbs, undigit literals, nibble COMP), so the "golden output" needs hand-computed expectations.

---

## 6. What would make a solution credible to Unisys engineers/judges

Evidence-based pain points (Unisys/market side):
- Undocumented, 40-50 year old code, few SMEs, hard-to-hire programmers; earlier modernization attempts failed on size [V] SBSS case https://besplaybook.github.io/BESPlaybook/modern/10-appendix-b ; Unisys's own pitch on "undocumented legacy systems" [V] https://www.unisys.com/ebook/cis/breaking-legacy-chains-with-ai-augmented-application-modernization/ . General mainframe skills gap data (Kyndryl 2025: 46% say newcomers lack skills, 39% say retirees take knowledge) [S] https://www.kyndryl.com/nz/en/perspectives/articles/2024/05/mainframe-skills-gap (IBM-centric; ClearPath-specific numbers UNVERIFIED).
- Cost: mainframe hosting/maintenance "tens of millions" per year in SBSS [V]; Unisys L&S revenue ~ $400M and falling slowly, so clients feel license cost [V Q4 call].
- Compliance: banking/government data sovereignty, security, zero data loss/downtime requirement [V investing.com; SBSS].
- Unisys is *defensive* on rewriting ("does none of that" - scale/security) so frame the tool as **keeping ClearPath as system of record / data access while moving or wrapping logic**, not "kill the mainframe".

Design implications (inference):
1. **Dialect-aware front end first**: handle MCP COBOL74 DMSII verbs, undigit literals, `$` option records, EBCDIC; and 2200 UCOB/ACOB, Fieldata vs ASCII, ones' complement, quarter-word COMP. Showing a parser that survives the `FIND ... AT ... ON EXCEPTION IF DMSTATUS(...)` example above is an instant credibility signal.
2. **DMSII/DMS -> relational + repository layer** generation, with currency handling and `DMSTATUS` mapping, since that's where generic COBOL->Java tools are weakest.
3. **Behavioral equivalence tests** (numeric semantics: ones' complement, nibble COMP, truncation) and "AI-labelled, human-reviewed, side-by-side" output as Unisys itself did with Nationwide.
4. **Documentation/business-rule extraction** (Unisys's own headline AI use case) plus **WFL/ECL job -> pipeline** conversion.
5. Target Java (and Go) fills a gap vs Unisys' own .NET/SQL Server-oriented AB Suite 10.
6. Hybrid deterministic + LLM (parser/IR generates code, LLM handles naming/idioms/explanations) matches TSRI's "hybrid AI" and avoids hallucination risk.
7. Mention integration with existing Unisys offerings (Data Exchange, ePortal, ClearPath on Azure/AWS) rather than competing with them.

Not researched / UNVERIFIED: UNITE user-group content beyond one 2017 MCPSQL deck; job postings/LinkedIn (no results surfaced); Unisys Investor Day 2026 deck contents (PDF too large for the fetcher); exact OS 2200 June 2025 AWS press text (only seen via search summary).
