# 03 - Academic Research Papers: LLM-based COBOL/FORTRAN modernization

Lane: academic papers. Compiled 2026-12-11 for CodeRed'26 / Unisys PS 01.

Verification policy: every number below was read from the arXiv/ACL/EASE abstract page (WebFetch) or a search snippet. Items marked **[snippet only]** were not opened. Anything not stated in an abstract is marked "not verified". Numbers are the authors' own claims unless noted. Several 2026 arXiv IDs appear here; I fetched their abstract pages in this session, but treat 2026 preprints as not yet peer reviewed.

---

## A. COBOL / mainframe specific

### A1. Code Reborn: AI-Driven Legacy Systems Modernization from COBOL to Java
- Bandarupalli (single author). arXiv 2504.11335, Apr 2025, cs.SE. https://arxiv.org/abs/2504.11335
- Method: Java parser + AI component suggesting upgrades + React front end visualising results. Corpus: "Legacy COBOL 2024 Corpus", 50,000 COBOL files.
- Claimed: 93% accuracy; complexity 18 -> 11.7 (-35%); coupling 8 -> 5.4 (-33%); beats manual (75%) and rule-based tools (82%).
- Limitations: the abstract does not define "accuracy", name the models, or explain how baselines were measured. Single author, no peer-reviewed venue found. **Treat 93% as unverified marketing-grade; do NOT cite it as evidence. Do not copy its metric.**
- Borrow: nothing technical; only the idea of reporting complexity/coupling deltas as a secondary metric (and define them properly).

### A2. XMainframe / MainframeBench
- Dau, Dao, Nguyen, Tran, Nguyen, Bui (FPT Software AI Center). arXiv 2408.04660, Aug 2024. https://arxiv.org/abs/2408.04660
- Method: LLM (built on DeepSeek-Coder 7B, 7B and 10.5B variants per project README) trained on a mainframe/COBOL data-collection pipeline. MainframeBench = multiple-choice questions, QA, COBOL code summarization.
- Claimed: +30% accuracy vs DeepSeek-Coder on MCQ; 2x BLEU vs Mixtral-Instruct 8x7B on QA; 6x GPT-3.5 on COBOL summarization.
- Limitations: it is a comprehension/summarization model, not a translator; BLEU for summarization is a weak metric; relative multipliers with no absolute numbers in the abstract.
- Borrow: MainframeBench (on Hugging Face) as a cheap sanity set for our code-comprehension step; data-collection ideas for COBOL knowledge (JCL, copybooks, mainframe docs).

### A3. COBOLEval + mAInframer (Bloop, 2023-24; not a paper)
- GitHub BloopAI/COBOLEval. 146 HumanEval problems converted to COBOL, ~6 tests each, GnuCOBOL to compile. mAInframer = CodeLlama-based COBOL fine-tunes. https://github.com/BloopAI/COBOLEval
- Use: de-facto COBOL generation benchmark (used by A4/A5). Reported numbers for mAInframer come second-hand via A4/A5 (mAInframer-34B best compile rate but weak functional correctness). Original blog numbers not verified.
- Borrow: GnuCOBOL as the compile/run oracle for our pipeline (open source, runs on a laptop).

### A4. COBOL-Coder: Domain-Adapted LLMs for COBOL Code Generation and Translation
- Dau, Tan, Yang, Bui, Nguyen. arXiv 2604.03986, Apr 2026. https://arxiv.org/abs/2604.03986
- Method: compiler-guided validation + multi-stage similarity filtering to curate COBOL training data; fine-tune; evaluate on COBOLEval, COBOLCodeBench, and new COBOL-JavaTrans (bidirectional COBOL<->Java).
- Result (abstract): up to 73.95% compilation success (CSR) and 49.33 Pass@1 on COBOLEval vs 41.8% / 16.4 for GPT-4o. Java->COBOL Pass@1 34.93, general LLMs "near zero". Search snippet separately quoted 72.95% CSR for the 14B model: **minor inconsistency across sources; use the abstract's 73.95**. Another snippet reported 97.9% CSR and up to 83.91 Pass@1 for COBOL->Java **[snippet only, not verified]**.
- Metric definitions: CSR = fraction of generated programs that compile; Pass@1 = fraction passing unit tests on first sample.
- Limitations: abstract omits model size, survey size, baseline configs. Direction relevant to us is COBOL->Java; check COBOL-JavaTrans numbers in the full paper before quoting.
- Borrow: **evidence that fine-tuning on curated COBOL beats prompting a frontier model on COBOL generation**; compiler-in-the-loop data filtering; COBOL-JavaTrans as a possible benchmark.

### A5. COBOLAssist: Analyzing and Fixing Compilation Errors for LLM-Powered COBOL Code Generation
- Dau, Tan, Yang, Bui, Nguyen. arXiv 2604.03978, Apr 2026. https://arxiv.org/abs/2604.03978
- Method: taxonomy of compile errors in LLM COBOL (incomplete code, syntax, type-related), plus iterative repair using compiler feedback.
- Result: GPT-4o-mini CSR 29.5% -> 64.38%; GPT-4o CSR 41.8% -> 95.89%; GPT-4 pass@1 9.1 -> 22.6; mAInframer-34B highest CSR but limited functional correctness. Evaluated on 146 COBOL tasks.
- Limitations: note the large CSR gain translates to only a modest pass@1 gain (compiles != correct).
- Borrow: **compile-error feedback loop works and is cheap**; same lesson applies on the Java side (javac/Maven errors as repair signal). Error taxonomy useful for prompt hints.

### A6. Quality Evaluation of COBOL to Java Code Transformation (IBM watsonx Code Assistant for Z)
- Froimovich, Gal, Ibraheem, Ziv (IBM Research). arXiv 2507.23356, Jul 2025, submitted to ASE 2025. https://arxiv.org/abs/2507.23356
- Method: automated evaluation system for WCA4Z output combining analytic checkers with LLM-as-a-judge (LaaJ); CI-friendly, large-scale benchmarking, reports for developers and PMs. WCA4Z translates COBOL paragraphs to object-oriented Java, with a "Class Designer" step proposing class structure first.
- Result: abstract has no quantitative results. Not verified beyond that.
- Borrow: **two-layer quality gate (static analytic checks + LLM judge)**; paragraph-level translation unit; a class-design pass before code generation; reporting designed for non-engineers.

### A7. Automated Testing of COBOL to Java Transformation (IBM Research)
- Hans, Kumar, Yasue, Ono, Krishnan, Sondhi, Satoh, Mitchell, Kumar, Saha. arXiv 2504.10548, Apr 2025. https://arxiv.org/abs/2504.10548
- Method: **symbolic execution on the COBOL** generates unit tests; external calls (CICS/IMS/Db2) mocked; tests converted to JUnit and run on translated Java to check equivalence. Discrepancies feed back to improve the model.
- Result: abstract has no numbers. Search snippet cites a concrete bug: a COBOL `PERFORM UNTIL` loop rendered as a Java `while`, changing runtime behaviour (loop-condition inversion / test-before vs test-after semantics) **[snippet only]**.
- Limitations: depends on a COBOL symbolic executor and on faithful mocks.
- Borrow: **this is the closest published template to our "automated equivalence testing" requirement.** Generate tests from the COBOL side, run on both, mock I/O boundaries.

### A8. Agentic Method for Deterministic Validation of Legacy Code Migration ("Locksmith Loop")
- Ferenczi, Docherty, Bessonov, Findlay, Lingamneni. arXiv 2607.28271, 2026. https://arxiv.org/abs/2607.28271
- Method: run COBOL and generated Java off-mainframe with mocks; agentic "Witness Search" over input mocks to hit branches, parity-preserving mutations; "Locked Paragraph" analyzer finds conditions blocking deeper exploration. COBOL treated as deterministic oracle.
- Result: three case studies (430 to 4,114 source lines); near-complete coverage on two open-source programs, 91.90% branch coverage on an internal program; Java matched COBOL on all accepted tests.
- Limitations: only three programs, one internal; parity only vs the reference; relies on mocks.
- Borrow: **coverage-directed LLM test synthesis with the legacy program as oracle**; report branch coverage of the COBOL as the test-adequacy metric; "locked paragraph" diagnosis is demo-friendly.

### A9. IRONPROOF: COBOL-to-Python with SMT-Based Equivalence Checking
- Blain (single author). arXiv 2610.11073, 2026. https://arxiv.org/abs/2610.11073
- Method: COBOL -> IR -> Python; both encoded as Z3 formulas over shared inputs; UNSAT = certificate, SAT = counterexample.
- Result: 2,345 COBOL files; 782 entered checking; 606 (77.5%) proved equivalent, 101 partially verified, 0 refuted, 75 failed in pipeline. Independent programs: 52.6% (153/291) vs 92.3% on authors' own programs. Only 14 of 606 proofs quantify over an input a proved output depends on. 24 of 49 executable independent proofs disagreed with GnuCOBOL runtime. LLM-only baseline failed 54 of 94 independent programs. PIC-bounded overflow flagged in 22.1% of analyzable programs (upper bound).
- Limitations (author-stated): proves equivalence to the IR's semantics of COBOL, not to real COBOL runtime; many proofs are weak; encoder did not model any program end to end on AWS CardDemo or IBM GenApp.
- Borrow: **cautionary tale: formal "proofs" can be vacuous; always cross-check against a real COBOL runtime (GnuCOBOL)**. Idea: model PIC clause bounds/overflow explicitly (flag out-of-range outputs). Do not promise formal verification in the demo.

### A10. Deterministic vs LLM-Controlled Orchestration for COBOL-to-Python
- Lwin, Kumar. arXiv 2605.09894, May 2026. https://arxiv.org/abs/2605.09894
- Method: same models/prompts/tools, vary only control: LLM decides each step vs fixed deterministic policy.
- Result: comparable accuracy; better worst-case robustness and lower run-to-run variance; token use reduced "by up to 3.5x". Models not named in abstract.
- Borrow: **a fixed pipeline (parse -> chunk -> translate -> compile -> test -> repair) with LLM only inside steps** is cheaper and more reproducible than a free-roaming agent. Matches the 6-stage brief.

### A11. AgentModernize: Preserving Business Logic with Multi-Agent LLMs and Behavioral Specification Graphs
- Ahmed, Galib. arXiv 2605.17535 (v2 Aug 2026). https://arxiv.org/abs/2605.17535
- Method: four agents (extract, specify, generate, validate); intermediate Behavioral Specification Graph (BSG) / Business Rule Inventory (explicit vs implicit rules, with confidence) before code generation.
- Result (LegacyModernize-8: 8 synthetic telecom/banking scenarios, GPT-4o-mini): mean BER 23.0% with feedback, 23.8% without; single-prompt SP-LLM 12.4%; chain-of-thought CoT-LLM 4.5%. BSG captures 92.3% of gold-standard rules at 90.2% precision. BER = behavioral-equivalence rate (exact definition not given in abstract; **not verified**). Benefit inversely correlated with model strength (GPT-4o vs GPT-5.3-codex).
- Limitations (from abstract): synthetic only, tiny (8), one main model, feedback loop can regress; code generation not extraction is the bottleneck.
- Borrow: **explicit business-rule inventory as a reviewable trust boundary between extraction and codegen** (also gives traceability). But absolute BER of ~23% is a warning about how hard behavior preservation is.

### A12. Business-rule / requirements extraction
- **COBRAIN** (Chiranjeevi B S, Chimalakonda; EASE 2025, Istanbul). https://conf.researchr.org/details/ease-2025/ease-2025-research-papers/57/ Few-shot LLM extraction vs rule-based COBREX (control-flow-graph based). vs COBREX as reference: precision 1.0, recall 0.746. vs manual ground truth: F1 0.73 (COBRAIN) vs 0.59 (COBREX). 28-participant comprehension study: over 80% preferred COBRAIN's rules. Limitations: small ground-truth set (size not verified). Borrow: the P/R/F1-vs-curated-ground-truth protocol, and hybrid idea (CFG tool + LLM).
- **Kalohia, "Leveraging Generative AI for Extracting Business Requirements from Legacy COBOL and PL/I Code"** (ACL 2026 Industry Track, pp 43-55). https://aclanthology.org/2026.acl-industry.4/ Deterministic grammar parsing + control/data-flow -> enriched IR -> schema-constrained (JSON) LLM generation, bidirectional traceability to code. Financial setting, 3.4M+ lines (3.2M excl. comments): 93% agreement with expert-authored rules; ~70% documentation effort reduction; ~3.2-3.3x faster analysis. Output artefacts: BRDs, rule catalogs, data lineage, CRUD matrices, field-level source-to-target mappings. Limitations: single author, industry setting, "agreement" definition not verified. **Best architectural match to our "discovery + business-rule extraction + traceability" requirement.**
- **Enhancing COBOL Code Explanations: A Multi-Agents Approach** (arXiv 2507.02182) **[snippet only]**: two agents produce function-, file- and project-level explanations; LLM-as-judge shows gains. Borrow: hierarchical summarization because a whole COBOL system does not fit in one prompt.
- **CodeConcise** (Thoughtworks / Martin Fowler article, not a paper) **[snippet only]**: LLM + knowledge graph from ASTs; comprehension pipeline walks the graph adding annotations. Borrow: the graph-as-index design.
- MITRE "legacy documentation generation" arXiv 2411.14971 **[snippet only]**: argues evaluation metrics for legacy-code documentation are inadequate.

### A13. Spec2COBOLRot (benchmarks for legacy)
- Espinasse, Khelladi, Acher et al. arXiv 2609.26835, Sep 2026, AISM 2026 workshop at ASE. https://arxiv.org/abs/2609.26835 Agentic pipeline generating realistic "degraded" COBOL from specs. Abstract: syntactically valid output but business behavior not always preserved; no numbers. Borrow: a way to synthesise additional COBOL test corpora if public data is scarce, but verify behavior.

### A14. Legacy Modernization with AI - Mainframe modernization
- Khemka, Majumdar. arXiv 2512.05375, ICIAET 2025. Conceptual overview, no results. Skip except for framing/introduction citations.

---

## B. General LLM code translation

### B1. Lost in Translation: A Study of Bugs Introduced by LLMs while Translating Code (ICSE 2024)
- Pan, Ibrahimzada, Krishna, Sankar, Wassi, Merler, Sobolev, Pavuluri, Sinha, Jabbarvand (UIUC + IBM). arXiv 2308.03109. https://arxiv.org/abs/2308.03109
- Method: 1,700 samples (3 benchmarks + 2 real projects), C/C++/Go/Java/Python, 7 LLMs; manual analysis of failures -> bug taxonomy; prompt-crafting from failure symptoms.
- Result (read from HTML Table 2): correct translations 2.1% to 47.3% overall; GPT-4 47.3% average (CodeNet 82.0%, Avatar 61.5%, EvalPlus 79.3%, Commons CLI 13.6%, Click 0.0%); StarCoder 14.5%; CodeGen 8.1%. Real-project (repo-level) translation collapses to 0-13.6%. Prompt crafting: +5.5% on average (first iteration GPT-4 +12.33%, a second iteration adds +1.7%). Dataset: 10K+ tests, 43K+ translations, 1,748 labelled bugs, 1,365 bug-fix pairs.
- Limitations: models are 2023-era; the abstract says 15 categories while the paper lists 14 sub-categories in 5 groups (the abstract count includes an "Others" group).
- Borrow: **bug taxonomy as a checklist for our validators and repair prompts; show the real-project cliff in our pitch to justify decomposition.**

### B2. AlphaTrans (FSE 2025)
- Ibrahimzada, Ke, Pawagi, Abid, Pan, Sinha, Jabbarvand. arXiv 2410.24117. https://arxiv.org/abs/2410.24117
- Method: neuro-symbolic, compositional. Program analysis splits repo into fragments; translated in reverse call order (callees first); translates tests too; multi-level validation (syntactic -> runtime -> functional).
- Result: 10 real-world projects (836 classes, 8,575 methods, 2,719 tests); 17,874 fragments; 96.40% syntactically correct; **runtime behavior validated for 27.03%, functional correctness for 25.14%**; 34 h per project; two developers fixed four projects in avg 20.1 h.
- Limitations: low validated-equivalence rate; only fragments that tests reach can be validated; long runtime; Java/Python-style OO projects (not COBOL).
- Borrow: **bottom-up (callee-first) order from the call graph; fragment-level validation levels; reporting "validated %" separately from "compiles %".** Maps directly to COBOL paragraphs/sections and `PERFORM`/`CALL` graph.

### B3. UniTrans (FSE 2024)
- Yang et al. arXiv 2404.14646, "Exploring and Unleashing the Power of LLMs in Automated Code Translation." https://arxiv.org/abs/2404.14646
- Method: generate test cases for target program from source, augment translation with them, execute, iterative repair from failure info. Six settings among Python, Java, C++; three LLMs (GPT-3.5, LLaMA-13B, -7B per search snippet).
- Result: "substantial improvements" in computational accuracy; exact magnitudes **not verified** (not in abstract). Failure causes named: poor understanding of source program, unclear I/O types, overlooked language differences.
- Borrow: test-driven generate-execute-repair loop; metric "computational accuracy" (CA).

### B4. Towards Translating Real-World Code with LLMs: Translating to Rust (FLOURINE)
- Eniser, Zhang, David, Wang, Christakis, Paulsen, Dodds, Kroening. arXiv 2405.11514 (v3 Apr 2025). https://arxiv.org/abs/2405.11514
- Method: LLM translate -> compiler-driven repair -> **differential fuzzing** for I/O equivalence (no pre-existing tests needed) -> counterexample fed back to LLM. 5 LLMs, benchmarks from 7 open-source C and Go projects.
- Result: best LLM translates 47% of benchmarks.
- Critiques: RustAssure (2510.07604) reports only 10 of 31 compilable FLOURINE functions pass its fuzzing due to fuzzer crashes **[snippet only]**; a later study (2611.23839) says one FLOURINE artifact log rejects a file the artifact ships as success **[snippet only]**.
- Borrow: **differential fuzzing as the default equivalence oracle when no tests exist**; counterexample-as-prompt repair.

### B5. Syzygy: Dual Code-Test C to safe Rust (LLM4Code @ ICSE 2025 workshop)
- Shetty, Jain, Godbole, Seshia, Sen. arXiv 2412.14234. https://arxiv.org/abs/2412.14234
- Method: translate code and tests together; dynamic analysis (SpecMiner collects I/O + properties like types/aliasing/bounds); incremental translation in dependency order; EqTester + multi-turn repair.
- Result: Zopfli, ~3,000 LOC, 98 functions, validated for equivalence on a set of inputs, claimed largest test-validated C-to-safe-Rust translation at the time. Project page says Rust up to 3.67x slower (snippet, not verified in paper).
- Borrow: **runtime tracing of the legacy program to harvest concrete input/output pairs and invariants** used both as prompts and tests. (For COBOL: record real file/record I/O from GnuCOBOL runs.)

### B6. RepoTransBench (TSE 2026)
- DeepSoftwareAnalytics group. arXiv 2412.17744 (v2 Dec 2025). https://arxiv.org/abs/2412.17744
- v1 (Dec 2024): 100 repos; best Success@1 7.33% (Claude-3.5-Sonnet). v2: 1,897 repo samples, 13 language pairs, executable tests; RepoTransAgent best 32.8% success; dynamic->static translation much harder than reverse. (Via search results; full text not opened.)
- Borrow: shows how fast repo-level scores move with an agent loop; COBOL->Java is dynamic-ish-to-static-OO so expect the hard direction.

### B7. MatchFixAgent: Language-Agnostic Repository-Level Translation Validation and Repair
- Ibrahimzada, Paulsen, Jabbarvand, Dodds, Kroening. arXiv 2509.16187. https://arxiv.org/abs/2509.16187
- Result: verdict for 99.2% of translation pairs; same equivalence verdict as prior work on 72.8%; when they disagree, MatchFixAgent right 60.7% of the time; repairs 50.6% of inequivalent translations vs 18.5% prior.
- Limitation: LLM-based equivalence verdicts are themselves unsound; the "right 60.7%" is judged against whatever reference the authors used (not verified).
- Borrow: agent splits equivalence validation into sub-tasks (semantic analysis + tests) and combines evidence. Use LLM judgement only as a secondary signal.

### B8. RustAssure: Differential Symbolic Testing for LLM-transpiled C-to-Rust
- Bai, Palit. arXiv 2510.07604. https://arxiv.org/abs/2510.07604
- Result: 5 real-world apps/libs; compilable Rust for 89.8% of C functions; 69.9% of those produce equivalent symbolic return values.
- Borrow: symbolic-value comparison of old vs new function; per-function reporting.

### B9. Re-Testing LLM-Based C-to-Rust Translations Against Their Original C
- Hassnain. arXiv 2611.23839, Nov 2026. https://arxiv.org/abs/2611.23839
- Result: surveyed 34 LLM C-to-Rust translators; only 1 tested its own check; 11 released runnable code; re-testing found **all 11 shipped defective translations, 160 defects (93 outright errors on ordinary inputs)**; the tools' own checks had accepted 86 of those; for 81 the check never compared the programs on an input exposing the defect.
- Borrow: **"a success rate is only as reliable as its check."** Validate on held-out inputs the repair loop never saw; compare ALL outputs; report how the checker itself was tested. Directly shapes our evaluation section.

### B10. Others noted (snippet only)
- CoTran (arXiv 2306.06755): RL with compiler + symbolic-execution feedback; notes equivalence is undecidable in general.
- "LLM-Based Code Translation Needs Formal Compositional Reasoning" (Berkeley EECS-2025-175 tech report): position paper.
- CRUST-Bench (arXiv 2504.15254), Pointer Knowledge Graphs C-to-Rust (2510.10956), ENCRUST (2604.04527): C-to-Rust adjacent, not opened.
- TransCoder / TransCoder-ST (Roziere et al.), CodeTransOcean etc.: not fetched in this run; known background only. I did not verify their numbers here.

---

## C. FORTRAN

- **Fortran2CPP** (Chen, Lei, Zhou, Lin, Liao, Ding, Jannesari). arXiv 2412.19770. https://arxiv.org/abs/2412.19770 Dataset of 11.7k multi-turn dialogues (dual-LLM Questioner-Solver) covering translation, compile, execute, unit test, fix. Fine-tuned open models: up to 3.31x CodeBLEU improvement and 92% increase in compilation success rate. Eval on HPC-Fortran-Cpp, 296 usable pairs, CodeBLEU + expert 0-5 scoring (from search snippet). Limitation: CodeBLEU is a similarity metric, not behavior. Borrow: multi-turn "translate -> compile -> run -> fix" training/prompt format.
- **LLM-Assisted Translation of Legacy FORTRAN Codes to C++: A Cross-Platform Study** (Ranasinghe et al., LANL-adjacent). arXiv 2504.15424. https://arxiv.org/abs/2504.15424 Open-weight LLMs; measured compile accuracy, similarity to human C++, output similarity Fortran vs C++ on two platforms; abstract gives no numeric results (**not verified**). Borrow: the three-metric trio (compiles / similar / same output).
- **Lei & Ding OpenMP Fortran-C++** (arXiv 2307.07686) and **CodeRosetta** (2410.20527; CodeBLEU 65.93 after fine-tuning on that data) **[snippet only]**.
- **Legacy Fortran to Portable Kokkos** (arXiv 2509.12443): LLM agents port Fortran kernels, compile and test on HPC clusters **[snippet only]**.
- **Gap**: I found no peer-reviewed or arXiv paper on LLM Fortran -> Go or -> Java. Fortran-specific risks (column-major arrays, 1-based indexing, COMMON blocks, implicit typing, EQUIVALENCE, floating-point) must be handled from first principles. Say so in the pitch rather than claiming prior art.

---

## D. Equivalence verification and test adequacy (summary)
- Differential testing / fuzzing: FLOURINE (B4), Locksmith (A8).
- Symbolic-execution-generated tests from the legacy side: IBM COBOL->Java (A7), RustAssure (B8, symbolic return values).
- SMT-based translation validation: IRONPROOF (A9) with strong caveats.
- Dynamic-trace-derived tests: Syzygy (B5).
- LLM-as-judge equivalence: MatchFixAgent (B7), WCA4Z LaaJ (A6).
- Reality check on checkers: 2611.23839 (B9).
- Mutation testing for test adequacy: no paper found that does it for translation validation specifically. Adjacent evidence: Meta ACH (arXiv 2501.12862): of 571 generated tests, 277 would have been discarded under a line-coverage criterion alone (snippet); MutGen reports a HumanEval-Java case with 100% line and branch coverage but only 4% mutation score (snippet). Coverage-only adequacy is therefore weak. Not opened; verify before quoting.
- Property-based testing of translated code: no relevant paper found in this pass (gap).

---

## E. Fine-tuning vs prompting for COBOL
- Evidence for fine-tuning: COBOL-Coder (A4): 49.33 vs 16.4 Pass@1, 73.95% vs 41.8% CSR against GPT-4o on COBOLEval; general LLMs near zero on Java->COBOL. mAInframer (A3) similar direction. XMainframe (A2) for comprehension.
- Evidence for prompting + feedback: COBOLAssist (A5): GPT-4o CSR 41.8% -> 95.89% with compiler-guided repair, no fine-tuning (but pass@1 only 9.1 -> 22.6 for GPT-4).
- Caveat: both fine-tuning papers target COBOL *generation*, not COBOL *reading*. For COBOL->Java, the source is read, and frontier models read COBOL much better than they write it; I found no paper that cleanly compares fine-tuned vs prompted models on COBOL->Java Pass@1 (only the snippet-level 83.91 claim). For a hackathon, fine-tuning is infeasible anyway; use frontier model + parser + compiler feedback.

---

# Synthesis

## 1. State-of-the-art methodology (what the evidence says works best)
1. **Decompose, do not translate whole programs.** Single-shot repo-level accuracy collapses (Lost in Translation: Commons CLI 13.6%, Click 0%; RepoTransBench v1 best 7.33%). Compositional, dependency-ordered translation (AlphaTrans callee-first; Syzygy; WCA4Z paragraph-level + Class Designer) is the consistent winner.
2. **Deterministic front end, LLM in the middle.** Parse COBOL (grammar, copybooks, control/data flow) into an IR, then LLM generation over the IR with schema-constrained output (Kalohia: 93% agreement with experts on 3.4M LOC). Fixed pipeline orchestration beats free-form agent control on variance and token cost (A10: up to 3.5x fewer tokens).
3. **Extract business rules into an explicit, reviewable artifact before codegen** (BSG in A11; rule catalogs in Kalohia; COBRAIN F1 0.73). Doubles as the traceability matrix (rule -> COBOL paragraph -> Java method -> test).
4. **Closed loops with real tools.** Compiler feedback (COBOLAssist: GPT-4o 41.8% -> 95.89% compile), test feedback (UniTrans), counterexample feedback (FLOURINE). Repair loops raise compile rate much more than semantic correctness, so compile rate must never be the headline.
5. **Tests from the legacy side as oracle**, run on both programs: symbolic-execution-generated tests (IBM), coverage-directed agentic test synthesis (Locksmith), traced concrete I/O (Syzygy), differential fuzzing (FLOURINE). GnuCOBOL gives a laptop-runnable oracle.
6. **Layered validation**: syntactic -> compile -> runtime -> functional (AlphaTrans), plus LLM-judge as a soft signal only.
7. **Be modest about formal proof.** IRONPROOF's headline 77.5% proved is undermined by its own disclosures (proofs relative to an IR that disagreed with GnuCOBOL on 24/49 checks).
8. **Domain fine-tuning helps COBOL generation** but is not required for COBOL->Java; unverified for that direction.

## 2. Known failure modes of LLM translation
Taxonomy from Lost in Translation (ICSE'24), grouped:
- A. Language differences: A1 violating target-language requirements; A2 duplicating source syntax; A3 API behavior mismatch; A4 incorrect operators.
- B. Dependency/logic: B1 missing imports; B2 missing definitions; B3 incorrect loop/conditional statements; B4 logic added that is not in source; B5 logic removed; B6 behavior mismatch after replacing an API call.
- C. Data: C1 incorrect data type; C2 incorrect input parsing; C3 output formatting.
- D. Model-specific constraints (e.g. truncation/context limits).

COBOL-specific failure modes evidenced in the sources:
- Control-flow semantics: `PERFORM UNTIL` rendered as Java `while` changing behavior (IBM A7, snippet).
- Numeric: PIC-bounded overflow/truncation not modeled (IRONPROOF: 22.1% of analyzable programs flagged, upper bound). My inference, not from a paper: COMP-3/packed decimal and fixed-point arithmetic need BigDecimal with explicit scale and rounding, never double.
- External interactions (CICS, IMS, Db2, files) are where equivalence checking gets hard (A7).
- Compile-error classes in generated COBOL: incomplete code, syntax, type-related (A5) (relevant if we ever generate COBOL test harnesses).
- Behavior drift from structure-focused rewriting: implicit rules and edge cases dropped (A11).
- Self-reported success is unreliable: all 11 re-tested C-to-Rust tools shipped defects (B9).
- Context scale: whole systems do not fit in a prompt (A12 multi-agent explanations).

## 3. Recommended evaluation metrics for our project
Report each separately; never merge into one "accuracy".
1. **Compile/build success rate** (javac/Maven or `go build`), per translated unit and per program. Treat as a gate, not a result.
2. **Functional equivalence rate**: % of units (COBOL paragraphs/programs) whose Java output matches the COBOL (GnuCOBOL) output on all tests; define clearly (output records + return code + side-effect files). Mirror AlphaTrans levels: syntactic / runtime / functional.
3. **Held-out equivalence**: tests the repair loop never saw (per B9). Generate a second, independent input set (fuzzed + LLM + coverage-directed) and only score on that.
4. **Test adequacy of the equivalence suite**: branch/paragraph coverage on the COBOL source (Locksmith reports 91.90%) AND mutation score on the Java (coverage alone is misleading).
5. **Numeric fidelity**: count of mismatches in decimal results, rounding, truncation and overflow cases (a targeted suite for PIC/COMP-3 edge values).
6. **Business-rule recall/precision/F1** against a hand-labelled gold set (COBRAIN protocol; BSG-style 92.3%/90.2% as comparison point).
7. **Traceability coverage**: % of rules mapped to code and tests; % of Java methods mapped back to COBOL paragraphs.
8. **Repair efficiency**: iterations to green, tokens/cost per unit, human-fix hours (AlphaTrans: 20.1 h avg for 4 projects).
9. **Bug-category histogram** using the Lost-in-Translation taxonomy for remaining failures.
10. **Baselines**: single-shot LLM vs our pipeline on the same programs (A11 style), with identical models.
11. Optional: static quality deltas (cyclomatic complexity, coupling) as secondary only, defined precisely (Code Reborn's numbers are not credible without definitions).

## 4. What to borrow, ranked for a hackathon
1. IBM test-from-legacy + JUnit-on-translated-Java flow (A7) and Locksmith coverage loop (A8) for equivalence testing.
2. Kalohia IR + schema-constrained rule extraction with bidirectional traceability (A12) for discovery/rules/traceability.
3. AlphaTrans ordering and multi-level validation (B2).
4. COBOLAssist-style compile feedback (A5) and FLOURINE-style counterexample feedback (B4).
5. B9's honesty rules for the evaluation slide; avoid claims like Code Reborn's "93%".
6. GnuCOBOL as the oracle; WCA4Z-style "analytic checkers + LLM judge" quality gate (A6).

## Gaps / not verified
- Original TransCoder/TransCoder-ST numbers, Meta ACH exact stats, MainframeBench absolute scores, COBOL-JavaTrans exact figures, UniTrans exact gains, and the Fortran2CPP table values were not verified here.
- No papers found for: Fortran -> Go/Java, property-based testing of translated code, mutation testing specifically for translation validation, knowledge graphs of COBOL (only CodeConcise blog).
- Dependency modernization (library/API upgrade) was outside this search; not covered.
