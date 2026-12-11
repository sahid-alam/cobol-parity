# 01 - Commercial and startup COBOL/FORTRAN modernization tools

Research date: 2026-12-11. Method: web search plus page fetches. Most sources are vendor material, so claims are vendor-reported unless noted. Items I could not confirm are marked UNVERIFIED. Several pages were truncated or blocked on fetch; those gaps are noted.

Not covered (no useful sources found): FORTRAN-specific tools, Accenture/EY/TCS/Kyndryl/Infosys offerings, Astadia/Modern Systems product details, Zengines, Morphis. Every one of these is UNVERIFIED for this report.

---

## 1. Hyperscalers

### AWS Transform for mainframe (includes former AWS Blu Age / Blu Insights)
- **What:** Agentic service covering assessment, business-rule extraction, code conversion, testing, and deploy. Source: https://aws.amazon.com/transform/mainframe
- **Two paths:**
  - *Refactor*: deterministic, rule-based conversion, formerly Blu Age. It produces Java from COBOL/PL/I and keeps the original architecture. Sources: https://aws.amazon.com/blogs/aws/aws-transform-for-mainframe-introduces-reimagine-capabilities-and-automated-testing-functionality ; https://aws.amazon.com/about-aws/whats-new/2026/03/aws-transform-mainframe-refactor
  - *Reimagine*: reverse-engineer business rules, then forward-engineer with a coding agent. The page lists Kiro or Claude Code, and the AWS blog title also names Claude Code. Phases: Discover, Understand, Design, Build, Verify. Source: https://aws.amazon.com/transform/mainframe ; https://aws.amazon.com/blogs/migration-and-modernization/reimagining-mainframe-applications-with-aws-transform-and-claude-code/
- **Traceability (directly relevant to the brief):** "Every requirement traces back to the source code." Requirements flow to Kiro and other IDEs over MCP. Supports COBOL and PL/I on z/OS. Source: https://aws.amazon.com/about-aws/whats-new/2026/06/aws-transform-mainframe-traceable-reimagine-workflow/ . The product page also says each rule is traced to its source line and each test traces to its requirement. Source: https://aws.amazon.com/transform/mainframe
- **Testing:** AI testing agents, first release focused on batch workloads. They plan test cases, generate scripts, and compare results in a "refactor testing landing zone". AWS says testing is over 50% of project time. BMW Group reports a 75% testing-time reduction (vendor-reported). Source: https://aws.amazon.com/blogs/aws/aws-transform-for-mainframe-introduces-reimagine-capabilities-and-automated-testing-functionality (via search summary; the article body did not load on fetch).
- **Data:** Handles VSAM and Db2 conversion in the refactor path. Source: search summary of AWS blog posts above. Details UNVERIFIED because pages were truncated.
- **Quality caveat:** The FAQ says the process does not eliminate testing or QA. There is an optional "Reforge" step to improve refactored code quality. AWS claims clean, object-oriented Java output. I found no independent assessment. Sources: https://docs.aws.amazon.com/m2/latest/userguide/ba-faq.md ; https://aws.amazon.com/blogs/migration-and-modernization/aws-blu-age-code-maintainability (content not retrieved).
- **Pricing:** Code transformation at no cost since 2026-03-17. The Blu Age Runtime is billed at $0.31 per 2 vCPU-hour (no-core-metrics deployments). Sources: https://aws.amazon.com/transform/pricing ; https://aws.amazon.com/mainframe-modernization/pricing
- **Cognition integration:** Devin is embedded in AWS Transform job chats. Source: https://press.aboutamazon.com/aws/2026/12/cognition-launches-devin-in-aws-transform-to-help-enterprises-modernize-more-software-at-scale
- **Technique class:** Hybrid. Refactor is rule-based. Reimagine is LLM-driven with requirements as the intermediate artifact.

### IBM watsonx Code Assistant for Z (WCA4Z)
- **What:** COBOL explanation, business-rule discovery, COBOL-to-Java, and COBOL generation. Sources: https://www.ibm.com/products/watsonx-code-assistant-z/pricing ; https://www.ibm.com/new/announcements/ibm-watsonx-code-assistant-for-z-adds-ai-code-generation-and-assembler-support (v2.6 released 2025-06-27, business-rule discovery in private preview then).
- **Approach:** LLM augmented with program analysis. Two phases:
  1. A "Class Designer" proposes a class structure.
  2. Methods are translated one at a time, with human review.
  This is explicitly meant to avoid "JOBOL". Sources: https://arxiv.org/html/2507.23356v1 ; https://research.ibm.com/publications/enterprise-scale-cobol-to-java-translation-llms-augmented-with-program-analysis
- **Testing:**
  - IBM research: symbolic execution generates COBOL unit tests, external calls are mocked, and the tests become JUnit tests run against the Java. Source: https://arxiv.org/pdf/2504.10548.pdf ; https://conf.researchr.org/details/fse-2025/fse-2025-industry-papers/20/Automated-Testing-of-COBOL-to-Java-Transformation
  - Test Accelerator for Z reuses tests before and after transformation. Source: https://community.ibm.com/community/user/blogs/mohammad-mansoor-syed/2025/07/24/accelerate-mainframe-devops-with-ai-driven-refacto
  - IBM's own quality-evaluation paper is candid. Its checks are syntactic (Tree-sitter), semantic (variable read/write, PERFORM-to-method, middleware call alignment using Needleman-Wunsch), compile, and LLM-as-judge. The judge missed 2 of 3 injected faults and raised a spurious one. Dynamic full-program testing had the "lowest return on investment so far" because error-free full-program translation was not achieved. Source: https://arxiv.org/html/2507.23356v1
  - The same paper illustrates that 10 paragraphs at 90% accuracy each gives about a 34% chance a full program is fully correct. Source: same.
  - Error types: wrong variable mapping, middleware parameter mismatches, CICS return-code versus exception semantics. Source: same.
- **Pricing:** Contact sales; SaaS or self-hosted. Source: https://www.ibm.com/products/watsonx-code-assistant-z/pricing
- **Target:** Java. Source: same.
- **Market note:** IBM stock fell 13.2% after Anthropic's COBOL post (Reuters, as cited by ITPro). Source: https://www.itpro.com/software/development/anthropic-says-claude-code-can-help-streamline-cost-prohibitive-cobol-modernization-but-ibm-says-its-not-that-simple-decades-of-hardware-software-integration-cannot-be-replicated-by-moving-code

### Microsoft: Legacy Modernization Agents / "Project Starforge" (open source, MIT)
- **Repo:** https://github.com/Azure-Samples/Legacy-Modernization-Agents . MIT License, copyright Microsoft. It states it was "developed to demonstrate AI Agents capabilities".
- **Framework:** The current README says it uses Microsoft Agent Framework on .NET 10, not Semantic Kernel. The July 2025 blog describes the earlier Semantic Kernel design (the "COBOL Agentic Migration Factory", targeting Java Quarkus) with analyzer, dependency-mapper, and converter agents. Source: https://devblogs.microsoft.com/all-things-azure/how-we-use-ai-agents-for-cobol-migration-and-mainframe-modernization/
- **Architecture (worth copying):**
  - Own parser for COBOL, copybooks, BMS, JCL, and Db2 DDL, stored in a Neo4j graph.
  - Clusters and migration waves.
  - Agents: CobolAnalyzer, BusinessLogicExtractor, DependencyMapper, JavaConverter or CSharpConverter, CompileRepair, ParityRepair, and ParserTeach (proposes parser rules for site-specific syntax).
  - Compile gate (`mvn compile`).
  - A deterministic "parity check" compares procedures, fields, calls, and SQL against the COBOL, with per-axis coverage and a threshold.
  - `// ASSUMPTION:` comments mark unknown behavior, and such runs are never reported as Verified.
  - Source: https://github.com/Azure-Samples/Legacy-Modernization-Agents
- **Equivalence:** Structural parity only. The README does not describe behavioral equivalence testing. Source: same.
- **Targets:** Java (Quarkus or Spring Boot) or C#. Source: same.
- **Also relevant:** GitHub's blog on Copilot and agents for legacy systems: https://github.blog/ai-and-ml/github-copilot/how-github-copilot-and-ai-agents-are-saving-legacy-systems/ (not read in detail).

### Google Cloud: Mainframe Assessment Tool, Gemini rewrite, Dual Run
- **Assessment:** Mainframe Assessment Tool uses Gemini to produce summaries, technical specs, and business rules from source. Source: https://docs.cloud.google.com/mainframe-assessment-tool/docs/mainframe-modernization-overview
- **Rewrite:** Forward engineering through Gemini CLI or Antigravity, using assessment outputs. Source: https://docs.cloud.google.com/mainframe-assessment-tool/docs/modernize-validate . Earlier Google blog listed "Mainframe Rewrite" as Preview, so current status is UNVERIFIED. Source: https://cloud.google.com/blog/products/infrastructure-modernization/accelerate-mainframe-modernization-with-google-cloud-ai
- **Dual Run (parallel-run product):** Runs the workload on the mainframe and on Google Cloud at once and compares outputs "from a single pane of glass". Automation replays live production events from the mainframe onto the modernized app. It compares outputs such as daily reports and database snapshots, and gathers data on functional equivalence, performance, and stability. Once satisfied, you move production and decommission the mainframe. Batch is supported. Online transactions are in preview. Sources: https://docs.cloud.google.com/mainframe-dual-run/docs/dual-run-overview.md.txt ; https://docs.cloud.google.com/mainframe-assessment-tool/docs/modernize-validate
- **Not documented on the pages I read:** how input data is replicated, and how mismatches are classified. Pricing UNVERIFIED.
- **Technique class:** LLM for analysis and rewrite. Parallel run for equivalence.

---

## 2. AI-lab and agent-vendor approaches

### Anthropic / Claude Code
- **Blog (2026-02-23):** "COBOL Modernization with AI". Four phases:
  1. Automated exploration and discovery.
  2. Risk analysis and opportunity mapping.
  3. Strategic planning with expert oversight.
  4. Incremental implementation with continuous validation, running old and new side by side behind API wrappers.
  Validation is planned before code changes. AI drafts function tests that check "migrated code produces identical outputs to legacy COBOL". Engineers decide if tests are sufficient. It warns that implicit dependencies (shared data, file operations, initialization sequences) "don't show up in static analysis". It offers no quantitative evidence for "quarters instead of years". Source: https://claude.com/blog/how-ai-helps-break-cost-barrier-cobol-modernization
- **Playbook:** https://claude.com/resources/guides/the-code-modernization-playbook (linked from the blog; not read).
- **Reaction:** Gartner said the post caused widespread misunderstanding and that mainframe modernization is more than code translation (https://www.gartner.com/en/documents/7501153, abstract only). IBM said "decades of hardware-software integration cannot be replicated by moving code" (ITPro link above).
- **Thoughtworks critique ("Claude Code COBOL modernization reality"):**
  - Direct translation "would restate" existing architectural constraints in another language.
  - Models cannot ingest tens of millions of lines at once, so you need layered chunk-summarize-extract-relate-synthesize pipelines.
  - Run-to-run variance and drift should be measured with evals.
  - Static and dynamic analysis should come before any AI step.
  - Delivery patterns: seams, strangler migration, data synchronization, dual runs.
  - Source: https://www.thoughtworks.com/insights/articles/claude-code-cobol-modernization-reality
- Thoughtworks case-study claims (from search summary, UNVERIFIED in detail): a 15M-line COBOL automotive system with projected 60,000 person-days saved; a financial-services project whose scope grew from 20k lines of HLASM to 160k lines of HLASM plus COBOL. Source: same.

### Cognition / Devin
- **Approach:** First build a complete map of the code (via DeepWiki), then work only on workloads where a feedback loop exists. Batch workloads (the article says 30-50% of COBOL migrations) are scheduled, offline, and deterministic. For a customs workflow, Devin wrote a Python version, ran it on a VM against known COBOL inputs and outputs, and iterated on each mismatch. Playbooks encode rules such as column limits and COMP handling. Source: https://cognition.com/blog/how-devin-is-modernizing-cobol-at-fortune-500-companies
- **Reported results (vendor):**
  - 25,000-line customs workflow moved to AWS Lambda, estimated 73% cost reduction.
  - Itaú Unibanco tax-ID refactor finished three months early with zero production errors.
  - Mercedes-Benz: more than 200,000 lines of COBOL analyzed, 8 months of estimated work done in 8 days.
  - Sources: same blog; https://press.aboutamazon.com/aws/2026/12/cognition-launches-devin-in-aws-transform-to-help-enterprises-modernize-more-software-at-scale
- **Stated limit:** Autonomous migration of live transactional systems "remains out of reach for agents today". Source: Cognition blog above.
- **Partnerships:** AWS multi-year agreement (https://press.aboutamazon.com/aws/2026/9/cognition-and-aws-sign-multi-year-collaboration-agreement), Cognizant, Synechron, Infosys, Carahsoft (links in search results; not individually read).
- **Technique class:** LLM agent plus known-output comparison, batch only.

---

## 3. Behaviour-capture and verification-first vendors (closest to a "industry-grade" design)

### Mechanical Orchard: Imogen
- **Approach:** Behavior-first. The running legacy system is the source of truth. Imogen instruments the mainframe (scheduler or real-time monitoring) and records production inputs and outputs: relational data (with or without CDC), datasets and generational files, MQ messages, and job parameters. Each recording is a "replica packet" holding everything needed for one workload execution. Source: https://mechanical-orchard.com/insights/verify-then-trust-a-closed-loop-method-for-ai-powered-legacy-modernization
- **Loop:** Generated code runs against the packets, and each packet is pass or fail. Compiler and runtime errors feed back into regeneration until all packets pass. A later stage runs new and legacy side by side in an equivalence environment. The LLM is treated as non-deterministic, so the verification loop is the trust mechanism. Source: same.
- **Scope:** COBOL, PL/I, Easytrieve, Assembler, JCL; CICS and IMS; Db2, VSAM, ISAM, IDMS. Output is Java. Source: https://mechanical-orchard.com/platform (via search snippets) and the AWS Marketplace listings https://aws.amazon.com/marketplace/pp/prodview-egcokfrnjusuc
- **Evidence:** A Thoughtworks partner page reports 149,000 lines of COBOL across 68 programs reproduced in Java, 22 of 41 critical output tables at 100% byte-for-byte equivalence, validated with 600 GB of production data. Partner marketing, not independent. Source: https://www.thoughtworks.com/en-au/about-us/partnerships/technology/mechanical-orchard
- **Limits:** The page gives no success rates and no data-masking or retention details. It checks against real data only, so uncaptured paths are not covered. Source: the Mechanical Orchard article above. Pricing UNVERIFIED.

### CloudFrame (Renovate, and Continuum launched 2026-07-13)
- **Renovate:** COBOL to Java Spring Boot Batch with claimed functional equivalence and performance. Source: https://learn.microsoft.com/azure/architecture/example-scenario/mainframe/cloudframe-renovate-mainframe-refactor . Carahsoft listing claims identical data results "GUARANTEED" (marketing). Source: https://www.carahsoft.com/learn/resource/18946-cloudframe-renovate
- **Continuum:** Builds a runtime execution record ("Runtime Truth") of the COBOL running on production-representative data before generating code, with deterministic verification and a commercial functional-equivalence guarantee. Output is Java and Spring Boot. Guarantee terms are not published. Sources: https://techintelpro.com/news/marketing/ai/cloudframe-launches-continuum-for-ai-driven-mainframe-modernization ; https://app.dealroom.co/news/feed/cloudframe-launches-continuum-mainframe-modernization-platform-with-runtime-verification-and-functional-equivalence-guarantee (fetch blocked; details from search summary only).
- **Counterpoint:** An academic paper notes test-based approaches cannot guarantee equivalence because path and data space exploration is limited. Source: https://arxiv.org/pdf/2504.10548.pdf

### Rocket Software
- Rocket Transaction Platform (launched 2026-11 per article) keeps COBOL and PL/I logic in place and replatforms it. It has AI help for understanding, documentation, and unit tests, and Rocket advises against wholesale AI-led conversion for critical systems. Source: https://itbrief.com.au/story/rocket-launches-platform-for-legacy-app-modernisation
- OpenText/Micro Focus is the replatform approach (run COBOL unchanged). Source: https://dev.to/mozzello/cobol-modernization-tools-compared-ibm-addi-cast-blu-age-and-corestory-27i9 (third-party blog; the Rocket/Micro Focus ownership relationship is UNVERIFIED here).

---

## 4. Transpiler and compiler vendors

| Vendor | Approach | Target | Notes and source |
|---|---|---|---|
| Heirloom Computing | Transpiles COBOL to Java on a JVM runtime; CTO says it also reconstructs business logic | Java | Claims 10.2M LOC "100% functionally equivalent" in 1 minute (vendor). https://heirloomcomputing.com/2025/08 ; https://www.rfp.wiki/it-security/mainframe-modernization-tools/heirloom/raincode |
| Raincode | Compiler and runtime rehost, incremental dual-run | .NET (a 2026 roundup also says JVM; UNVERIFIED) | https://www.rfp.wiki/it-security/mainframe-modernization-tools/raincode/heirloom ; https://medium.com/@RaincodeLegacy/in-legacy-mainframe-modernization-cobol-is-not-the-problem-cee231e15758 |
| TSRI (JANUS Studio) | Rule-based model-driven translation | Java, C#, C++ | Claims about 2M LOC per hour (vendor). https://tsri.com/code-modernization-focus-on-cobol/ |
| Astadia | Services; translates Unisys MCP COBOL to Micro Focus COBOL (replatform), also refactor to Java or C# | Java, C#, MF COBOL | Claims 25+ years of Unisys migration experience. https://www.astadia.com/white-papers/unisys-mainframe-to-ibm-cloud |
| SoftwareMining | COBOL-to-Java converter explicitly supporting Unisys MCP and Burroughs COBOL | Java, C# | https://softwaremining.com/cobol_dialects/unisys_cobol_To_Java.jsp (vendor page, not read in depth) |
| Mphasis | For Unisys: lift-and-shift to Micro Focus COBOL, convert to Java with partner IP, or Java intermediate code | Java | Notes follow-on effort to reach microservices. https://www.mphasis.com/content/dam/mphasis-com/global/en/home/case-study/our-approach/modernization/unisys-migration-mphasis-approach-pov.pdf |
| Modern Systems / Advanced | UNVERIFIED (no results) | | |

## 5. Startups and understanding-first tools
- **Hypercubic (YC F25, $5.3M seed reported):** HyperDocs generates docs, diagrams, and dependency graphs from COBOL, JCL, and PL/I. HyperTwin captures retiring engineers' expertise. Sources: https://www.ycombinator.com/companies/hypercubic ; https://devcuration.com/articles/hypercubic-raises-5-3m-seed-mainframe-modernization
- **Bloop (UK, founded 2021):** Blog exists on legacy modernization. Technical approach and validation UNVERIFIED (fetch timed out). Source: https://bloop.ai/blog/modernising-legacy-code
- **Swimm:** "Application Understanding Platform" combining deterministic static analysis and generative AI; output feeds coding tools. COBOL-specific depth UNVERIFIED. Source: https://swimm.io/
- **Phase Change Software (ex-ioSemantics):** "COBOL Colleague" turns COBOL into human-readable business logic using "deterministic AI". Source: https://www.g2.com/products/phase-change-software/discuss ; https://www.cbinsights.com/compare/bloop-vs-iosemantics
- **Zengines:** Directory entries describe a data-integration company, not a COBOL tool. UNVERIFIED.
- **CoreStory:** Appears in a comparison blog (https://dev.to/corestory/cobol-modernization-tools-compared-ibm-addi-cast-blu-age-and-corestory-27i9); that is the vendor's own blog, so treat as marketing.

## 6. Unisys's own offerings
- **AB Suite 10.0 (2026-03-18):** RESTful API generation, IPv6, support for ClearPath MCP 22.0, OS 2200 21.0, Windows Server 2025, .NET 8, SQL Server 2022. The page does not mention Java or .NET code generation or AI. Source: https://www.unisys.com/announcements-and-updates/ecs/ab-suite-10-introduces-new-developer-security-and-modernization-capabilities/
- **Positioning:** "Keep the trusted core, modernize around it with AI". Analyze code and uncover dependencies with GenAI, and change incrementally rather than in one cutover. Source: https://www.unisys.com/blog-post/ecs/keep-the-trusted-core-modernize-around-it-with-ai/ (via search snippet).
- **Investor materials:** AI "embedded, not bolted on", making ClearPath "a pillar of enterprise AI", and agentic AI on the application layer as the biggest cross-sell into the ClearPath base. No named agentic-modernization partner found. Sources: https://www.unisys.com/siteassets/investor-relations/presentations/2026-unisys-investor-day.pdf ; https://www.fool.com/earnings/call-transcripts/2026/05/07/unisys-uis-q1-2026-earnings-call-transcript/
- **Not found:** Any Unisys COBOL-to-Java or Go product. A named Unisys AI modernization tool. CloudForte or ClearPath Forward modernization specifics beyond platform names. All UNVERIFIED.
- **Unisys-specific migration ecosystem is thin:** Astadia, Mphasis, SoftwareMining (rows above) are the only Unisys-MCP-aware options I found. The major tools (AWS Transform, WCA4Z, Google) document COBOL/PL/I on IBM z/OS. AWS says COBOL and PL/I "on z/OS" (https://aws.amazon.com/about-aws/whats-new/2026/06/aws-transform-mainframe-traceable-reimagine-workflow/). I found no evidence they handle Unisys MCP COBOL, DMSII, or WFL. This is an inference from absence, not a verified fact.

---

## Gaps and lessons for us

### What is industry-proven
1. **Verification beats generation.** Mechanical Orchard, CloudFrame Continuum, Google Dual Run, and Cognition all anchor on recorded real inputs and outputs. The LLM is treated as untrusted and the replay or compare loop is the trust mechanism. Sources: sections 2 and 3.
2. **Deterministic parsing and graph first.** Microsoft's repo (own parser into Neo4j), Thoughtworks (static and dynamic analysis before AI), and Phase Change and Swimm (deterministic plus AI) agree. Sources: sections 1, 2, 5.
3. **Requirements as the traceable intermediate.** AWS Reimagine maps source line to rule to requirement to test to code. This matches the brief's traceability item.
4. **Two-phase design before translation** (IBM's Class Designer) is the main anti-JOBOL tactic.
5. **Compile gate plus repair agents** (Microsoft) is cheap and effective.
6. **Mark assumptions explicitly** and never report them as verified (Microsoft).
7. **Batch first.** Cognition and AWS testing agents both start with batch workloads because they are deterministic.

### What practitioners complain about
- **JOBOL:** line-by-line output that keeps COBOL structure. Sources: https://dzone.com/articles/cobol-to-jobol-a-poor-choice-for-modernization ; https://intellyx.com/?p=38586 . A counterview from Accenture's Nakano in a Japanese article says COBOL-shaped Java is easier to verify, and that "Java-ness" matters less if AI maintains the code. Source: https://atmarkit.itmedia.co.jp/ait/spv/2608/05/news019.html (secondary, non-English).
- **Direct translation preserves bad architecture** (Thoughtworks).
- **Per-paragraph errors compound** (IBM's 34% illustration).
- **LLM-as-judge is unreliable** (IBM paper).
- **Hidden coupling** through shared data, files, and initialization (Anthropic).
- **Scope growth** (Thoughtworks case, UNVERIFIED in detail).
- **"Guarantees" are marketing.** Test-based equivalence cannot be proven (arXiv 2504.10548).
- **Live transactional/online systems** are still out of reach for autonomous agents (Cognition) and are in preview at Google Dual Run.
- **No vendor publishes benchmark accuracy or failure rates.** Mechanical Orchard, CloudFrame, and AWS all give selective numbers.

### Where a new tool can differentiate (especially for Unisys ClearPath)
1. **Unisys-native front end.** The big tools target IBM z/OS. A pipeline that parses MCP COBOL74/85 dialect, DMSII, WFL, RDB/COMS, and OS 2200 would face little commercial competition beyond services firms and SoftwareMining. Pair this with Microsoft's ParserTeach idea: the LLM proposes grammar rules for unknown dialect constructs, a human approves, and the deterministic parser stays the source of truth. (Whether Unisys dialect features are covered by any of the big tools is UNVERIFIED.)
2. **Open, scriptable equivalence harness.** Capture inputs and outputs from a sample run, replay against generated Java or Go, diff at field and byte level, and report per-program pass/fail with coverage, as Imogen does. Add characterization tests and a coverage report that says which COBOL paths were never exercised, because Mechanical Orchard does not document that.
3. **Truthful reporting.** Adopt Microsoft's Verified / Partial / ASSUMPTION states and report coverage honestly. This contrasts with unverifiable "guarantee" marketing.
4. **Traceability matrix** (rule to source line to requirement to test to generated method), matching AWS's June 2026 feature but open and vendor-neutral.
5. **Idiomatic output with a mapping back.** Generate a class structure from data and paragraph analysis (IBM two-phase), keep a source-to-target map, and make the equivalence harness operate on behavior so refactored structure is still verifiable. This addresses both JOBOL and verifiability.
6. **Data layer.** Few public sources describe data modernization in depth (DMSII to relational, packed decimal and COMP semantics, EBCDIC or ASCII, fixed-width files). Treat exact decimal arithmetic and rounding as first-class, since they are the usual silent-divergence source. (This is a design suggestion, not a sourced vendor fact.)
7. **Go as a target.** None of the tools surveyed advertise Go output. Java and C# dominate. (Absence of evidence only; UNVERIFIED.)
8. **Build and deploy.** AWS and Microsoft emit code plus a compile gate; CI/CD generation is not a documented strength anywhere I read. A generated pipeline (build, test, replay-diff gate, container image) would be a visible differentiator.

### Suggested hackathon scoping
- Parse with a deterministic grammar, build a dependency graph, and have the LLM extract rules and write requirements with source-line citations.
- Generate code with a compile-and-repair loop.
- Verify with replay of recorded or synthesized inputs and a field-level diff.
- Report coverage and unverified assumptions.
- Show one batch program end to end, since batch is where vendors themselves start.
