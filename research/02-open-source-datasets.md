# 02 - Open-source tools, datasets, benchmarks, community (CodeRed'26 / Unisys PS 01)

Research date: 2026-12-11. GitHub stats (stars / last push / license) were pulled live via the GitHub API on that date unless marked UNVERIFIED. Anything I could not confirm is marked UNVERIFIED. Web-search snippets were used for papers and community discussion; I did not open every paper.

## 0. TL;DR

- Best demo app: **AWS CardDemo** (Apache-2.0, COBOL/CICS/VSAM/JCL, optional Db2/IMS/MQ). Small enough to migrate a slice in a hackathon, and realistic enough to impress. It is the app the community (Cobol-REKT, Microsoft agents repo, others) already benchmarks against.
- Fastest parser path on the JVM: **ProLeap** (MIT, ANTLR4, AST+ASG) or **Cobol-REKT** (MIT, built on a ProLeap-style/ANTLR front end, plus flowcharts, CFG, data-dependency graph, Neo4j). EXEC CICS/SQL are only extracted as text in ProLeap, so plan to parse those with a small regex/second pass or use the CICS-aware tree-sitter grammar.
- Verification runtime: **GnuCOBOL 3.2** to run the original COBOL and capture golden outputs (differential testing). Not a mainframe, but good enough for batch logic; CICS needs stubbing or a CICS emulator.
- Existing competitor-ish reference: **Azure-Samples/Legacy-Modernization-Agents ("Project Starforge")**, MIT, very active (last push 2026-12-09). It already does agents + Neo4j + portal + COBOL to Java/C#. Judges may know it. Differentiate on equivalence testing and traceability, not on "LLM translates COBOL".
- No public benchmark gives formally verified COBOL to Java pairs. Best data: COBOLEval, COBOL-JavaTrans (paper), MainframeBench (Q&A and summarization, not translation), CodeNet COBOL subset. Equivalence testing needs to be built by us, from GnuCOBOL golden runs.
- Community consensus: LLM output is a draft. Key failure areas are decimal arithmetic (COMP-3, ROUNDED, truncation), GO TO and PERFORM THRU control flow, flat non-modular Java, and non-determinism. What matters is validating behavior against the original.

## 1. COBOL parsers and front-ends

| Tool | URL | Stars / last push / license | Copybooks, REPLACE | EXEC SQL / CICS | Dialects | Notes |
|---|---|---|---|---|---|---|
| ProLeap COBOL parser | https://github.com/uwol/proleap-cobol-parser | 212 / 2026-03-01 / MIT | COPY and REPLACE handled by a preprocessor (README states preprocessing; detail not read, UNVERIFIED depth) | EXEC SQL, EXEC SQLIMS, EXEC CICS extracted as text only (README) | COBOL85 and IBM-style syntax; passes the NIST suite (README claim). Last tagged release v2.4.0 was 2018, so use master/snapshot | Java, ANTLR4, produces AST and Abstract Semantic Graph (data and control flow). Best-known open parser. Its interpreter/transformer repo (proleap/proleap-cobol) is AGPL-3.0, last push 2024-03-24: avoid. |
| Cobol-REKT | https://github.com/avishek-sen-gupta/cobol-rekt | 169 / 2026-10-27 / MIT | Via its parser front end (details UNVERIFIED) | Parses CICS/SQL enough that it is run against CardDemo (README has "Running against AWS Card Demo") | Enterprise COBOL | Java 21, Maven. Flowcharts, parse trees, control-flow graph, data-dependency graph, Neo4j export, LLM-augmented summarisation, glossary and capability maps, an interpreter (SMOJOL), basic-block IR, GO TO elimination (WIP). No UI. By a Thoughtworks consultant. Author notes a newer project, red-dragon-forge, for CICS/JCL execution. Single-maintainer risk. |
| Eclipse Che4z COBOL Language Support (Broadcom) | https://github.com/eclipse-che4z/che-che4z-lsp-for-cobol | 122 / 2026-12-03 / license shows NOASSERTION (Eclipse project; EPL-2.0 expected, UNVERIFIED) | Resolves copybooks locally and remotely (via Zowe) | Supports CICS, DB2 SQL, Datacom keywords and semantic checks; IDMS via add-on | Dialect add-ons (IDMS) | LSP server (Java). Latest release 2.6.0 (2026-12-03). Useful as a language server for diagnostics and navigation. Its parser is internal to the LSP, not a documented library API: UNVERIFIED how reusable programmatically. |
| IBM Z Open Editor | https://github.com/IBM/zopeneditor-about | 66 / 2026-12-10 / Apache-2.0 (docs repo only) | Yes (LSP) | Yes | IBM Enterprise COBOL | Closed-source LSP binary; the repo is docs and issues. Not a parser building block. |
| tree-sitter-cobol (yutaro-sakamoto) | https://github.com/yutaro-sakamoto/tree-sitter-cobol | 39 / 2026-10-29 / MIT | Not a preprocessor; copybooks need a pre-pass | No typed EXEC support (UNVERIFIED) | Generic | The older Neppord and Bloop forks are stale (2020 and 2024). |
| tree-sitter-cobol-enterprise (Spantree) | https://github.com/Spantree/tree-sitter-cobol-enterprise | 8 / 2026-04-24 / MIT badge (GitHub shows "other") | Pre-pass needed (UNVERIFIED) | Yes: typed AST nodes for EXEC CICS and EXEC SQL | IBM Enterprise COBOL | Small but exactly aimed at our problem; low maturity, evaluate on CardDemo before committing. |
| Koopa | not found | UNVERIFIED | | | | I did not find a live Koopa repo. Treat as obsolete. |
| Che4z experiments (avishek-sen-gupta) | https://github.com/avishek-sen-gupta | repo not found by exact name | | | | UNVERIFIED. |
| OpenRewrite rewrite-cobol | https://mvnrepository.com/artifact/org.openrewrite/cobol-cli | UNVERIFIED | | | | Artifact exists on Maven (search hit); did not check license (OpenRewrite modules vary, some are Moderne source-available). |
| kaisawind/cobol-go | https://github.com/kaisawind/cobol-go | 4 / 2026-06-26 / MIT | | | | Go ANTLR-generated parser. Tiny; only useful if the pipeline is Go-only. |

Recommendation: parse in Java with ProLeap (or Cobol-REKT if we want CFG/graphs for free), and treat EXEC CICS and EXEC SQL via a small dedicated extractor. An LLM can fill gaps after the structural parse. The Microsoft repo makes the same point about parse gaps being a verification risk.

## 2. Runtimes and compilers

- **GnuCOBOL** (https://gnucobol.sourceforge.io/, GPL/LGPL). 3.2 was released 2023-07-28 and supports many dialect configs. Relevant cobc flags (from the cobc man page): `-std=<dialect>` (ibm, mf, cobol85, etc. ; exact list: check `cobc --help`), `-debug` (all runtime checks), `--coverage` (gcov-style instrumentation), `-ftrace` and `-ftraceall` (paragraph/section and statement tracing). No built-in CICS or Db2; ESQL support exists via a separate project, Open-COBOL-ESQL (https://github.com/opensourcecobol/Open-COBOL-ESQL, 70 stars, 2026-03-06, LGPL-3.0). A GitHub mirror (OCamlPro/gnucobol, 72 stars, last push 2026-12-09) is where the 3.x/4.x dev work lands.
  - Use: compile original COBOL with `-std=ibm`, run with input files, capture output files and DISPLAY output as the golden record. `--coverage` and `-ftraceall` give coverage and execution traces to drive traceability and test sufficiency.
- **opensourcecobol4j** (https://github.com/opensourcecobol/opensourcecobol4j, 128 stars, 2026-11-30, GPL-3.0). Translates COBOL to Java using a runtime library. Interesting as a baseline or oracle for COBOL semantics in Java, but the generated code is not idiomatic and GPL licensing is a concern for derivative code. Not verified how complete it is.
- **Hercules / Hyperion** (https://github.com/hercules-390/hyperion). Mainframe emulator, 296 stars, last push 2024-05-07, license NOASSERTION (QPL-like). Only useful with a legal MVS distribution; too heavy for a hackathon. Skip.
- **gfortran**: part of GCC (GPL with runtime exception). Standard way to build and run FORTRAN reference behavior. Flags I know without verifying: `-ffpe-trap`, `-fcheck=all`, `-fdefault-real-8`. UNVERIFIED against current docs.
- **LFortran** (https://github.com/lfortran/lfortran, 1275 stars, active 2026-12-11, license NOASSERTION; BSD-3-Clause per project, UNVERIFIED). Modern Fortran compiler with an AST/ASR; can emit C/C++ backends (UNVERIFIED current maturity). Strongest candidate for a FORTRAN front end.
- **FORTRAN to Go/C++**: f2c (netlib; pld-linux/f2c mirror only), Beliavsky/f2cpp (1 star, partial), fortran-src (camfort/fortran-src, 61 stars, 2026-10-12, Haskell, parsing and static analysis). I found no credible Fortran-to-Go transpiler. Plan: parse with LFortran/fortran-src, LLM does the translation, equivalence via gfortran golden runs.

## 3. Data tooling (copybooks, EBCDIC, COMP-3)

| Tool | Language | Stars / last push / license | Notes |
|---|---|---|---|
| JRecord (bmTas) https://github.com/bmTas/JRecord | Java | 57 / 2026-01-30 / LGPL-3.0 | Read and write mainframe fixed-width, EBCDIC, COMP/COMP-3 files using a copybook (CobolIoProvider). Mature (older project). LGPL is fine as a dependency. |
| cb2xml (bmTas) https://github.com/bmTas/cb2xml | Java | 25 / 2026-10-01 / LGPL-2.1 | Parses copybook to XML (field names, levels, PIC, usage, offsets). Good as the schema extraction step feeding Java/Go struct generation. |
| Cobrix (AbsaOSS) https://github.com/AbsaOSS/cobrix | Scala/Spark | 170 / 2026-11-24 / Apache-2.0 | COBOL/EBCDIC to DataFrames. Heavy (Spark), good reference for REDEFINES, OCCURS DEPENDING ON. |
| cq (Tannex) https://github.com/Tannex/cq | Go | 0 / 2026-12-09 / MIT | Brand-new: parse copybook, decode fixed EBCDIC to JSON, COMP-3, COMP, REDEFINES. Zero community, so treat as reference only; very risky as a dependency. |
| go-pic (foundatn-io) https://github.com/foundatn-io/go-pic | Go | 9 / 2026-06-01 / MIT | PIC clause parsing and struct generation; no COMP-3 as far as snippet shows. |
| golang.org/x/text/encoding/charmap | Go | stdlib extension | EBCDIC code pages (e.g. CodePage037). Only for text fields; do not run COMP-3 bytes through it. |
| python-copybook (PyPI) https://pypi.org/project/python-copybook/ | Python | UNVERIFIED | Copybook model parser; roadmap items may be incomplete. |
| Google Mainframe Connector copybook reference https://docs.cloud.google.com/mainframe-connector/docs/copybook-reference | docs | n/a | Useful as a spec of which copybook features a real tool supports. |
| Java BigDecimal / Go shopspring/decimal | Java/Go | stdlib / MIT (shopspring UNVERIFIED) | Required to preserve COBOL decimal semantics. Community feedback is unanimous on this point. |

Python also has the `cobol-copybook`-style packages (UNVERIFIED names) and Python stdlib can decode cp037/cp500 via `codecs`.

## 4. Testing tools

- **COBOL Check** (https://github.com/openmainframeproject/cobol-check). Apache-2.0, 108 stars. README says the project is now **Emeritus** in the Open Mainframe Project (GitHub shows archived=true, last push 2026-05-28). Gives paragraph-level unit tests with stubs and mocks, JUnit/HTML reports. Good concept for "unit tests of COBOL paragraphs", but Java-based tooling with a dead upstream. Usable as inspiration or driver for GnuCOBOL.
- **Galasa** (https://github.com/galasa-dev/galasa). EPL-2.0, 16 stars, active (2026-12-10). Integration test framework for z/OS apps (3270, CICS, etc.). Needs a mainframe; out of scope for a hackathon.
- **zUnit** (IBM, part of IBM Developer for z/OS / Z Open Unit Test): commercial, not verified, skip.
- **COBOL coverage**: GnuCOBOL `--coverage` and `-ftraceall` are the practical open options. For Java: JaCoCo.
- **Research on equivalence testing**:
  - "Automated Testing of COBOL to Java Transformation" (IBM, arXiv 2504.10548): symbolic execution generates COBOL unit tests (mocking external calls), converted to JUnit to test equivalence of translated Java. This is the pattern to copy: generate inputs, run both sides, compare.
  - "Quality Evaluation of COBOL to Java Code Transformation" (arXiv 2507.23356): analytic checkers plus LLM-as-a-judge; notes that formal equivalence is undecidable.
  - "SEDCoT: Enhancing LLM-Based COBOL Code Translation via Symbolic Execution and Delta Debugging" (arXiv 2607.04092): found in a search snippet only; did not read.
  - Robustness benchmark for COBOL to Java LLM translation (arXiv 2511.18488), perturbation-based; did not read.

## 5. Migration projects

| Project | URL | Stars / last push / license | What it is |
|---|---|---|---|
| Project Starforge (Azure-Samples/Legacy-Modernization-Agents) | https://github.com/Azure-Samples/Legacy-Modernization-Agents | 239 / 2026-12-09 / MIT (created 2025-06-04) | COBOL to Java (Quarkus or Spring Boot) or C#. Microsoft Agent Framework; providers Azure OpenAI, GitHub Copilot, OpenAI. Deterministic parse then Neo4j graph (`rekt-full`), portal with estate view, AST explorer, "teach the parser" loop for site dialects, prompt studio, reverse-engineering report, 1:1 mapping COBOL step to Java for traceability. Demoed on the IBM Bank-of-Z sample. .NET 10 and Docker needed. Appears to build on Cobol-REKT parsing (README flowchart names `rekt-full`). Microsoft's earlier CAMF blog: https://devblogs.microsoft.com/all-things-azure/how-we-use-ai-agents-for-cobol-migration-and-mainframe-modernization/ (the blog and an article disagree on whether it was built on AutoGen or Semantic Kernel). |
| opensourcecobol4j | https://github.com/opensourcecobol/opensourcecobol4j | 128 / 2026-11-30 / GPL-3.0 | COBOL to Java through a runtime library (not idiomatic). |
| GitGalaxy | https://github.com/squid-protocol/gitgalaxy | 69 / 2026-12-11 / NOASSERTION | "Evidence-backed COBOL-to-Java translation (CICS, Db2, JCL)" per description. Very new; UNVERIFIED quality. |
| Tom-T/cardsys-modernization | https://github.com/Tom-T/cardsys-modernization | 1 / 2026-07-03 / MIT | Portfolio migration of CardDemo to Go/HTMX microservices on Kubernetes. Shows the Go route is feasible; tiny. |
| AnonJon/cobol-to-go-banking | https://github.com/AnonJon/cobol-to-go-banking | 0 / 2026-02-27 | AI-assisted COBOL banking app to Go and Postgres; tiny. |
| RustLangLatam/northwind-cobol-to-go | https://github.com/RustLangLatam/northwind-cobol-to-go | 1 / 2026-11-27 / GPL-3.0 | IBM i COBOL to Go; tiny. |
| nahisaho/cobol2java | https://github.com/nahisaho/cobol2java | 3 / 2025-12-12 | LLM-assisted; tiny. |
| Ispirer / Mecanik / "Easy COBOL Migrator" samples | https://github.com/Ispirer/COBOL-to-Java-Conversion-Samples | 23 / 2025-03-03 | Commercial tool output samples only. Useful as a style comparison; not a tool. |
| Commercial: IBM watsonx Code Assistant for Z, AWS Transform, HCL, etc. | various | | Not open source. IBM says it avoids line-by-line translation and produces object-oriented Java (https://researcher.watson.ibm.com/blog/cobol-java-ibm-z). AWS Transform is used with CardDemo (AWS Prescriptive Guidance). |

I searched for "cobol2go" and "gocobol" and found no established projects under those names. Do not claim they exist.

## 6. Sample legacy apps to demo on

### 6.1 AWS CardDemo (primary pick)
URL: https://github.com/aws-samples/aws-mainframe-modernization-carddemo. 306 stars, Apache-2.0, created 2022-08-22, last push 2025-10-16 (so stable, not fast-moving).

Contents (listed with the GitHub API):
- `app/cbl`: 31 COBOL source files. Batch: CBACT01C-04C (account), CBCUS01C, CBEXPORT/CBIMPORT, CBSTM03A/B (statements), CBTRN01C-03C (transactions, posting, reports). Online CICS: COSGN00C (sign-on), COMEN01C and COADM01C (menus), COACTVWC/COACTUPC (account view and update), COCRDLIC/COCRDSLC/COCRDUPC (cards), COTRN00C-02C (transactions), COBIL00C (bill payment), CORPT00C (reports), COUSR00C-03C (user admin), CSUTLDTC (date utility), COBSWAIT.
- `app/cpy`: 30 copybooks; `app/cpy-bms` and `app/bms` (BMS screen maps); `app/jcl`: 38 JCL members (VSAM define, load, read, posting, reports, GDG definitions, FTP); `app/proc`, `app/csd` (CICS resource definitions), `app/ctl`, `app/asm` (two Assembler utilities, MVSWAIT and COBDATFT), `app/maclib`, `app/scheduler`.
- `app/data/ASCII` and `app/data/EBCDIC`: sample data (acctdata, carddata, cardxref, custdata, dailytran, discgrp, tcatbal, trancatg, trantype). Ready-made input for equivalence tests. Data is synthetic.
- Optional modules: `app-authorization-ims-db2-mq`, `app-transaction-type-db2` (Db2 with cursors), `app-vsam-mq` (MQ).
- Technologies from README: COBOL, CICS, VSAM KSDS with AIX, JCL, RACF, Assembler; COMP, COMP-3, zoned decimal; ESDS/RRDS, GDG, PDS; VB and FBA record formats; REDEFINES, OCCURS, OCCURS DEPENDING ON. The README says it "intentionally incorporates various coding styles" to stress tooling.

Hackathon implication: batch programs (CBACT*, CBTRN*, CBSTM*) are the easy, testable slice with no CICS dependency, ideal for GnuCOBOL golden runs. CICS programs need BMS/COMMAREA/EXEC CICS mapping to REST or Spring/Go handlers, which is a stronger "dependency modernization" story. Note caveat: GnuCOBOL has no CICS or VSAM-AIX emulation, so online programs cannot be executed as-is for golden output; use a stub layer, or limit equivalence to business-logic paragraphs.

### 6.2 Other apps
- **IBM Bank-of-Z** (https://github.com/IBM/Bank-of-Z): 46 stars, Apache-2.0, active 2026-12-04. Derived from CBSA with IMS and MQ; the Microsoft repo demos on it. Docs: https://ibm.github.io/Bank-of-Z/docs/reference/repository-structure.html.
- **CICS Banking Sample Application (CBSA)** (https://github.com/cicsdev/cics-banking-sample-application-cbsa): 46 stars, archived, no license shown on GitHub (check before reuse), COBOL and BMS, Db2.
- **CICS GenApp insurance** (https://github.com/cicsdev/cics-genapp): 42 stars, EPL-2.0, insurance domain, COBOL/CICS/Db2/VSAM. Good second domain (insurance).
- **Open Mainframe Project COBOL Programming Course** (https://github.com/openmainframeproject/cobol-programming-course): 3677 stars, CC-BY-4.0, active 2026-10-15. Small learning programs; good for unit-level tests and quick smoke runs, not a "realistic app".
- Payroll-style apps: I did not find a well-known open payroll COBOL suite. UNVERIFIED. NIST COBOL85 test suite exists (referenced by ProLeap) but is conformance tests, not business apps.
- Mega-small hobby corpora: shamrice/COBOL-Examples (38 stars, MIT, 2024) and Martinfx/Cobol (109 stars, GPL-3.0, 2019).

## 7. Datasets and benchmarks

| Name | URL | Content | License / size | Fit for us |
|---|---|---|---|---|
| COBOLEval (Bloop) | https://github.com/BloopAI/COBOLEval | 146 HumanEval problems rewritten in COBOL, ~6 tests each, compiled/executed with GnuCOBOL | MIT; 45 stars; last push 2024-05-09 | Function-level COBOL generation. Useful as a smoke test, not realistic enterprise code. Includes warning that it executes untrusted generated code. |
| COBOL-JavaTrans (in COBOL-Coder paper) | https://arxiv.org/abs/2604.03986 | 143 bidirectional COBOL/Java pairs, from HumanEval-X | Dataset availability UNVERIFIED | Only identified benchmark for COBOL/Java translation. |
| CobolCodeBench | https://github.com/CobolCodeBench/CobolCodeBench-Framework | COBOL code generation benchmark (2026 paper arXiv 2604.03978) | 1 star, license none shown | Second COBOL generation benchmark; low maturity. |
| MainframeBench / XMainframe (FPT Software) | https://huggingface.co/datasets/Fsoft-AIC/MainframeBench ; paper https://arxiv.org/abs/2408.04660 | 2,598 QA, 1,931 multiple-choice, 2,523 COBOL code summarization items | MIT per search summary (verify on the card) | Source of COBOL snippets with natural-language summaries; useful to evaluate business-rule extraction. Not translation. |
| X-COBOL | https://arxiv.org/abs/2306.04892 | 84 GitHub COBOL repos, 4,420 commits, 241 PRs, 727 issues (mining dataset) | UNVERIFIED download location | Source of real-world COBOL repos; not a benchmark. |
| IBM Project CodeNet | https://arxiv.org/abs/2105.12655 | ~13.9M submissions, 55 languages, 4,053 problems, includes COBOL (metadata says OpenCOBOL 1.1.0) and FORTRAN | Apache-2.0 / CDLA (UNVERIFIED) | Small competitive-programming-style COBOL programs with test IO; a 2026 paper reports 322 COBOL programs were compilable and passing. Good for cheap automated equivalence smoke tests of the pipeline. Exact COBOL count UNVERIFIED. |
| Other 2026 papers | CoSTAR https://arxiv.org/pdf/2609.11332 ; Spec2COBOLRot https://arxiv.org/pdf/2609.26835 | COBOL summarization / synthetic corpus generation | UNVERIFIED | Mentioned for completeness; I did not read them. |
| Kaggle COBOL datasets | none found | | | I did not find a relevant Kaggle dataset. UNVERIFIED either way. |
| Papers-with-code | not searched effectively | | | Gap. |

## 8. Devpost and hackathon projects

Only thin results; WebFetch on Devpost returned HTTP 403, so details below come from search snippets.

- **CloudModern.AI: Autonomous Legacy Modernization Agent** - https://devpost.com/software/cobol-to-cloud-ai-surgeon . Pitches an agent that modernizes COBOL to cloud-native; content not read, no award info. UNVERIFIED details.
- **CodePhoenix** (Kiroween 2025, "Resurrection" category) - found via a dev.to feed (https://dev.to/feed/prajwal_sutar_f78ecf9438e). Not confirmed to target COBOL. UNVERIFIED.
- **AWS Hackathon for Good** (COBOL IDE extension and COBOL to serverless Java): https://aws.amazon.com/blogs/publicsector/improving-government-services-ide-extension-cobol-syntax-hackathon-for-good . Not read in detail.
- **HackerNoon: "I built a COBOL migration tool that outputs 6 languages with zero cloud dependencies"** - https://hackernoon.com/i-built-a-cobol-migration-tool-that-outputs-6-languages-with-zero-cloud-dependencies . Not read; a useful pattern is multi-target output and local-only operation (relevant to confidentiality).
- Judge preferences: I found no source stating what judges rewarded. Inference only, labeled as such: end-to-end demos with verifiable evidence (side-by-side outputs matching) tend to beat "LLM converts file" demos.

## 9. Community wisdom (LLM COBOL to Java)

Reddit threads were thin via search (only two ProgrammerHumor comment hits, no r/cobol or r/mainframe thread surfaced). HN content came through a mirror, not the original thread. Treat all of this as directional.

- Decimal semantics: "migration that doesn't use BigDecimal extensively is already broken" (HN mirror https://hn.nuxt.dev/item/49150773). Preserve PIC clauses, truncation, ROUNDED, and sign handling; unit test arithmetic exhaustively.
- Non-determinism and review: "AI is not deterministic ... only realistic low-error approach is incremental step-by-step migration" (same HN mirror). A DEV Community post argues for treating agent output as a patch from an unfamiliar contributor (https://dev.to/induwara_ashinsana_9e4d5b/ai-cobol-to-java-migration-the-bugs-come-with-it-32an).
- Line-by-line translation produces "COBOL in Java syntax" (Slashdot thread https://developers.slashdot.org/story/23/08/22/2037200/ibm-says-its-generative-ai-tool-can-convert-old-cobol-code-to-java ; The Register forum https://forums.theregister.com/forum/all/2023/08/22/ibm_says_genai_can_convert/). A TCS paper cited in search results says COBOL's procedural style needs real restructuring for modular Java and reports 81.99% execution accuracy for its refinement workflow (arXiv, not read).
- Validation is the bottleneck: IBM's testing paper (arXiv 2504.10548) states LLM output can't be trusted, so manual validation dominates cost.
- A Hashnode article claims a GenAI migration corrupted a production DB on the first transaction (https://hashnode.com/posts/why-generative-ai-can-t-safely-translate-cobol-to-java-alone-and-the-hybrid-fix/6a32aa9b54c1a209ae33a4b3). Unverified anecdote; the "hybrid fix" it advocates (deterministic parsing plus LLM) matches Starforge and Cobol-REKT.
- What works: hybrid pipelines (deterministic parse and graph, LLM for translation and summarization, differential testing for acceptance); incremental strangler-style migration; domain glossaries; keeping data layouts exact.
- What fails: one-shot whole-program translation; GO TO / PERFORM THRU / ALTER heavy code; REDEFINES and shared memory layouts; implicit rounding and truncation; CICS-specific behavior (pseudo-conversational state via COMMAREA); VSAM semantics (alternate indexes, key-sequenced browse).

## 10. Recommended building blocks for us

| Tool | Purpose | License | Maturity | Risk |
|---|---|---|---|---|
| AWS CardDemo | Demo and test corpus (batch + CICS + copybooks + JCL + data) | Apache-2.0 | Stable, last push 2025-10, 306 stars | Low. No CICS runtime for golden outputs, so scope to batch and business-logic paragraphs. |
| GnuCOBOL 3.2 (`-std=ibm`, `--coverage`, `-ftraceall`) | Compile and run original COBOL to produce golden outputs, coverage, traces | GPL/LGPL (tool use only) | Mature; 3.2 released 2023-07 | Medium: dialect gaps vs IBM Enterprise COBOL, no CICS/Db2. |
| ProLeap COBOL parser | Java AST and semantic graph, data/control flow | MIT | Good; 212 stars, 2026-03 push; no recent release tag | Medium: EXEC CICS/SQL not structured; copybook edge cases. |
| Cobol-REKT | CFG, flowcharts, data dependencies, GO TO analysis, Neo4j, summarisation | MIT | Active; 169 stars; single maintainer | Medium: research-grade, Java 21, learning curve. Used on CardDemo by the author. |
| tree-sitter-cobol-enterprise | Structured parsing of EXEC CICS/SQL | MIT | Early; 8 stars | High: young; use only for the CICS/SQL pass if it works on CardDemo. |
| Eclipse Che4z COBOL LS | Editor and diagnostics, copybook resolution | Eclipse (license field NOASSERTION; UNVERIFIED EPL-2.0) | Active; release 2.6.0 2026-12-03 | Medium: not a library; limited reuse for pipelines. |
| JRecord + cb2xml | Copybook to schema, EBCDIC and COMP-3 file reading/writing | LGPL | Mature; JRecord push 2026-01 | Low (JVM). For Go, regenerate structs from cb2xml XML. |
| cq (Go) | Reference for COMP-3/EBCDIC decoding in Go | MIT | Brand new, 0 stars | High: don't depend; copy ideas. Write a small packed-decimal decoder (about 30 lines) and test against JRecord. |
| BigDecimal (Java) / shopspring decimal (Go) | Preserve COBOL decimal semantics | stdlib / MIT (UNVERIFIED) | Mature | Low, but must be enforced in prompts and tests. |
| Starforge (Azure-Samples) | Reference architecture, prompts, portal ideas | MIT | Active; 239 stars | Medium: .NET-based, heavy; borrow patterns instead of integrating. Do not present as our novelty. |
| opensourcecobol4j | Alternative semantic oracle (COBOL to Java runtime) | GPL-3.0 | Active; 128 stars | Medium/high: GPL; generated code not idiomatic. |
| COBOLEval + COBOL-JavaTrans | Quick LLM quality smoke tests | MIT / UNVERIFIED | COBOLEval stale since 2024-05 | Low effort; limited realism. |
| Project CodeNet COBOL subset | Many small COBOL programs with IO tests; cheap equivalence trials | UNVERIFIED (check license) | Mature dataset | Low, but needs a download and filtering. |
| MainframeBench | Evaluate business-rule extraction/summarization | MIT per summary | Moderate | Low. |
| LFortran / fortran-src | FORTRAN parsing for the second language | NOASSERTION (BSD per project, UNVERIFIED) / other | LFortran very active (1275 stars); fortran-src 61 stars | Medium: no known FORTRAN-to-Go tool; plan on LLM translation plus gfortran golden runs. |
| JaCoCo / JUnit / Go testing | Generated-side tests and coverage | EPL / EPL / BSD | Mature | Low. |
| COBOL Check | Paragraph-level unit tests for COBOL | Apache-2.0 | Emeritus/archived | High: no support; borrow concept only. |

## 11. Suggested architecture implications (for the team's pipeline)

1. Deterministic first: parse with ProLeap or Cobol-REKT, extract copybook schema with cb2xml, build call and data graphs; let the LLM only do translation, naming, and rule narration over structured context. This is also the traceability backbone (paragraph to Java method map, rule IDs).
2. Equivalence testing: generate inputs (from CardDemo ASCII data and boundary values for numeric fields), run GnuCOBOL with `--coverage`, run the Java/Go output, diff outputs byte-for-byte (including rounding and truncation). IBM's paper uses symbolic execution for input generation; a cheaper analog is boundary and equivalence-class fuzzing per PIC clause.
3. Data layer: generate Java records or Go structs from copybooks with exact scale and sign; replace VSAM KSDS with a relational store or key-value layer; keep EBCDIC/COMP-3 import adapters for the data files in `app/data/EBCDIC`.
4. Show gaps honestly: parse-gap report (the Microsoft repo's AST Explorer idea), unverified paragraphs, coverage percentage.

## 12. Gaps and open items

- Did not verify Koopa, Kaggle datasets, Papers-with-code, or specific r/cobol and r/mainframe threads.
- Hugging Face dataset license and download details for MainframeBench and COBOL-JavaTrans not opened.
- zUnit and IBM Z Open Editor internals not verified; neither is open source in the useful sense.
- Che4z license and library reuse need a direct check if we want to depend on it.
- CardDemo copybook and program line counts not measured; clone the repo and count before scoping.
