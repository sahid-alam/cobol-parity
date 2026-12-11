# 05 - LLMs and AI agents in the COBOL/FORTRAN -> Java/Go pipeline

Research date: 2026-12-11. Lane: models, context strategy, agent architecture, guardrails, testing, rule extraction, cost/privacy, fine-tuning.
Convention: **UNVERIFIED** = single vendor/aggregator/blog claim or I could not read the primary source. "MY ESTIMATE" = my arithmetic, not a sourced number.

---

## 0. Executive summary (read this first)

1. No published benchmark measures the current frontier models (Claude Fable/Opus 5.x, GPT-6, Gemini 4) on COBOL. The only open COBOL benchmarks (COBOLEval, COBOL-JavaTrans, MainframeBench) were run on older or open models. Anything claiming "model X is best at COBOL" for late 2026 is extrapolation. Plan to run our own mini-eval on the sample code the hackathon provides.
2. COBOL -> Java is much easier for LLMs than writing COBOL. General models score 85-90% Pass@1 on COBOL->Java function-sized tasks but near-zero when generating COBOL (COBOL-Coder paper). Our direction (reading COBOL, writing Java/Go) is the easy direction.
3. The winning pattern in real projects (Microsoft CAMF, Azure-Samples "Starforge", AWS Transform, IBM WCA4Z) is the same: deterministic parser/graph first, LLM in narrow steps, compile + test gates, human review. LLM output is never trusted on its own.
4. Context lesson from Microsoft's own project: too much context made agents lose coherence and hallucinate; shorter, graph-selected context worked better.
5. Equivalence cannot be proven by an LLM. Use the legacy program (built with GnuCOBOL) as a test oracle: differential/parity testing with LLM-assisted input generation. This is the strongest differentiator we can demo.

---

## 1. Which LLMs for COBOL (as of Dec 2026)

### 1.1 Frontier (API) models - what is actually verified

Anthropic official model table (primary source, fetched 2026-12-11): https://platform.claude.com/docs/en/models/overview

| Model | API ID | Context | Price per MTok in/out | Note |
|---|---|---|---|---|
| Claude Fable 5.2 | `claude-fable-5-2` | 1M | $8 / $40 | Anthropic: "demanding reasoning and long-horizon agentic work" |
| Claude Opus 5.5 | `claude-opus-5-5` | 1M | $4 / $20 | Anthropic's suggested default |
| Claude Sonnet 5.5 | `claude-sonnet-5-5` | 1M | $2 / $10 | speed/intelligence balance |
| Claude Haiku 5.5 | `claude-haiku-5-5` | 1M | from $0.10 / $0.50 | classification/extraction/routing |

Batch API is 50% off; prompt-cache reads are 5% of base input price on Opus/Sonnet 5.5 and 2.5% on Fable 5.2 (same page). Mythos models exist but are limited availability (security-verified orgs only).

OpenAI and Google: names seen in aggregator pages are "GPT-6 Astra", "GPT-6.1 Sol", "Gemini 4 Neon", "Gemini 4 Carbon". I did NOT verify them against OpenAI/Google primary docs. **UNVERIFIED** names and numbers. Source of the names: https://www.morphllm.com/best-ai-model-for-coding (search snippet only; page returned 429 on fetch), https://benchlm.ai/benchmarks/frontierswev2 (snippet: 2026-12-09 snapshot, Claude Fable 5.2 69.9%, GPT-6 Astra 65.5%, Gemini 4 Neon 62.4% on FrontierSWE v2; aggregator, UNVERIFIED). Google DeepMind page lists Gemini 4 Carbon as available: https://deepmind.google/models/gemini/ .

General coding rank (aggregators agree loosely): Claude Fable 5.x > GPT-6 > Gemini 4. This is general SWE ability, not COBOL. Check each vendor's docs before the demo.

### 1.2 COBOL-specific evidence that does exist

Primary paper: COBOL-Coder, arXiv 2604.03986 (Apr 2026) https://arxiv.org/html/2604.03986v1 (I read the tables).

COBOLEval (writing COBOL from a spec), Pass@1 (CSR = compile success rate):
- COBOL-Coder-14B 49.33 (CSR 73.95); COBOL-Coder-7B 44.70 (CSR 73.80)
- GPT-4o 16.40 (CSR 41.80); GPT-4 15.75 (CSR 24.12); gpt-oss-120B 4.11 (CSR 19.17)
- Mainframer-13B 11.64; Mainframer-7B 6.16
- Qwen2.5-Coder-14B 2.74; DeepSeek-Coder 6.7B and V2-16B 1.37; Qwen2.5-Coder-7B 0.68; CodeLlama 0.68 or 0
- CodeGemma, StarCoder2, R1-Distill-Qwen: 0

COBOL-JavaTrans (143 COBOL/Java pairs, derived from HumanEval; function-sized, file-level):
- COBOL->Java Pass@1: gpt-oss-120B 89.51 (CSR 98.60); GPT-4o 85.31 (CSR 97.20); COBOL-Coder-14B 83.91 (CSR 97.90); COBOL-Coder-7B 81.81; GPT-4 72.73
- Java->COBOL Pass@1: COBOL-Coder-14B 34.93; 7B 27.27; GPT-4o 2.18; GPT-4 1.73; gpt-oss-120B 3.93

Caveats stated by the paper itself: benchmarks are function/file-level (no copybooks, cross-file calls, JCL); validation does not fully verify semantics; paper has internal inconsistencies (14B CSR 73.95 vs 72.95; Pass@1 83.91 vs 81.11 between table and text). Claude/Gemini/Granite were not evaluated.

Takeaways: (a) reading COBOL and emitting Java is a solved-ish toy problem for general models; the real risk is cross-file context, packed decimals, REDEFINES, file I/O, GO TO flow; (b) do not plan to have the LLM write COBOL.

Other numbers:
- Study of 326 open-source programs ("Towards Fully Automated COBOL-to-Java Translation", ACM, 2026; https://dl.acm.org/doi/pdf/10.1145/3843775.3844547, returned 403, numbers via search summary only - **UNVERIFIED**): COBOL4J rule-based 86.4% functional correctness but verbose output; XMAiNframe-7B 55.2%; Qwen2.5-Coder-7B 22.4%; authors recommend hybrid.
- SEDCoT (arXiv 2607.04092, https://arxiv.org/abs/2607.04092): LLM translation + symbolic execution-generated tests + delta debugging to shrink counterexamples for repair; COBOL->C, beats baselines by >=12% (only number in abstract).
- MainframeBench / XMainframe (arXiv 2408.04660, https://arxiv.org/html/2408.04660v2): MainframeBench has multiple-choice (1,931 test), QA (2,598 test), COBOL summarization (2,523 test). XMainframe-Instruct 10.5B (DeepSeek-Coder 7B depth-upscaled, ~236M tokens of COBOL/docs) MCQ accuracy 77.89% vs GPT-4 73.90%, GPT-3.5 74.56%. Summarization BLEU-4 62.58 vs GPT-4 7.42 (the paper itself looks suspicious/inconsistent; treat as weak evidence). This benchmark predates current models.

### 1.3 Open-weight / on-prem options

| Option | Evidence | Verdict |
|---|---|---|
| gpt-oss-120b (Apache 2.0, 117B/5.1B active, 131k ctx) | Best open number on COBOL->Java above (89.51 Pass@1 on COBOL-JavaTrans). On-prem guide: https://eurokommerz.at/blog/cobol-modernisation-with-a-local-llm/ (1x RTX PRO 6000 96GB ~ 9 sessions at 64k; guide's own estimates, not measured) | Best default open model for translation. Weak at writing COBOL (CSR 19%). |
| COBOL-Coder 7B/14B (Qwen2.5-Coder base) | Best at generating COBOL; 14B weights unpublished as of 2026-11-23, only 7B on HF (same eurokommerz page) | Only useful if we need to generate COBOL (e.g. test fixtures). Skip. |
| XMainframe / XMAiNframe (FSoft-AI4Code, https://github.com/FSoft-AI4Code/XMainframe) | 7B, 10.5B; 55.2% in the 326-program study (UNVERIFIED) | Research baseline; not needed. |
| IBM watsonx Code Assistant for Z (Granite-based, ~20B, tuned on COBOL-Java pairs; can run on-prem) | https://researcher.watson.ibm.com/blog/cobol-java-ibm-z ; IBM's own claim it beats ChatGPT (UNVERIFIED) | Commercial; not usable in a hackathon but cite as the incumbent. |
| Qwen3-Coder (480B-A35B, 30B), DeepSeek V4 (MIT, released 2026-04-24 per aggregator), Devstral 2, others | Aggregator pages only; no COBOL data | Generic coders; test locally on our samples. DeepSeek-Coder 6.7B scored 1.37 on COBOLEval, so "coder" in the name is not evidence. |
| IBM Granite 4 | Nothing found about COBOL specifically | UNVERIFIED |

---

## 2. Context strategies for huge codebases

What is evidenced:
- Microsoft CAMF (Bankdata collaboration), https://devblogs.microsoft.com/all-things-azure/how-we-use-ai-agents-for-cobol-migration-and-mainframe-modernization/ : "too much context made agents lose coherence and hallucinate; shorter context produced better output"; call-chain handling reached depth 3 but not beyond; early GPT-4 limited by token windows; they explored a Graph RAG database as pre-processing; stripped noise, translated Danish comments, added comments before running.
- Azure-Samples Starforge (https://github.com/Azure-Samples/Legacy-Modernization-Agents): a deterministic parser extracts program facts, copybooks, call signatures "without a model"; agents receive these as ground truth; Neo4j holds AST/control-flow/JCL graph; estate graph groups programs into clusters and migration waves; programs labelled Verified / Converted-with-assumptions / Blocked / Skipped before any LLM call; chunk-aware converters for large programs; reverse-engineering summaries are NOT fed to converters by default "because converters given only a summary tend to skip paragraphs".
- Thoughtworks (https://www.thoughtworks.com/en-th/insights/articles/claude-code-cobol-modernization-reality): layered mapping - chunk, summarize units locally, extract entities (tables, copybooks, transactions, jobs, screens), infer relationships, synthesize higher-level views. Models cannot ingest tens of millions of LOC at once.
- GraphRAG for legacy migration: arXiv 2507.03226 (https://arxiv.org/pdf/2507.03226) - dependency-parsing-built knowledge graph reaches 94% of LLM-built graph quality, up to +15% / +4.35% over vector retrieval on two enterprise datasets, LLM-as-judge metrics, self-reported. COBOL GraphRAG hobby projects (Neo4j + vectors): https://github.com/pritamnikam/cobol-graphrag-modernizer (no benchmarks).
- Anthropic's own recommended flow (https://claude.com/blog/how-ai-helps-break-cost-barrier-cobol-modernization): explore -> risk analysis -> plan with experts -> incremental implementation with validation per component; AI tests are "preliminary", humans judge sufficiency; discovery not exhaustive. "Quarters instead of years" is their claim, no independent data.

Recommended context recipe (my synthesis):
1. Preprocess deterministically: normalize fixed-format columns, expand COPY/COPY REPLACING, resolve EXEC SQL/CICS blocks, flatten into a program model with a parser (ProLeap ANTLR4 https://github.com/uwol/proleap-cobol-parser gives AST + semantic graph; tree-sitter-cobol and Koopa exist but are less maintained; a regex fallback is fine for the hackathon).
2. Build a graph (NetworkX/SQLite is enough; Neo4j only if time): nodes = program, paragraph/section, copybook, data item, file, table, JCL step; edges = CALL, PERFORM, COPY, READ/WRITE, reads-field/writes-field.
3. Summaries-first hierarchy: paragraph summary -> program summary -> cluster summary. Store with source line ranges.
4. For translating a unit, give the LLM: the unit source, expanded copybook data layout (as a typed table: name, level, PIC, usage, offset, length, REDEFINES), signatures + summaries of called programs (depth 1 only, full text only on demand), and the extracted rules for that unit. Keep to a few thousand tokens where possible.
5. Chunk by PERFORM-closure (a paragraph plus the paragraphs it performs) rather than by line count; GO TO-heavy sections should be translated as a whole state machine.
6. Long context (1M on Claude 5.x) is useful for one-off exploration or a whole mid-size program, but the Microsoft finding says do not rely on stuffing. Use retrieval/graph for production, long context as a fallback.
7. Tool-using agent for exploration: expose `grep`, `get_paragraph(name)`, `get_copybook(name)`, `callers(prog)`, `callees(prog)`, `data_item_usage(field)` as tools (this is what Claude Code / opencode / Aider repo-map do generically; our version is COBOL-aware). Thoughtworks notes open-source agents like OpenCode perform comparably when paired with strong LLMs (same URL).

---

## 3. Agent architectures

### 3.1 What real projects do
- Microsoft CAMF: started on AutoGen (COBOL Expert, Java Expert, Test Expert), moved to Semantic Kernel Process Functions with COBOLAnalyzerAgent, DependencyMapperAgent, JavaConverterAgent under a workflow controller; models GPT-4.1 (called well suited to control-flow analysis); temp 0.1, top_p 0.5, 32,768 token limit, 3 retries with backoff, deterministic tests, human reviews diagrams. (Dev blog above.)
- Azure-Samples Starforge: now on Microsoft Agent Framework (successor to Semantic Kernel); 7 model-calling agents (CobolAnalyzer, BusinessLogicExtractor, DependencyMapper, Java/CSharp Converter, CompileRepair, ParityRepair, ParserTeach); everything else deterministic; output guard (reject empty/truncated/placeholder), compile gate with bounded repair rounds and rollback if worse, deterministic structural parity score (procedures, fields, calls, SQL); explicitly says parity is structural, not behavioural proof.
- AWS Transform for mainframe: extracts business rules (Given/When/Then style structured records with acceptance criteria), four-level hierarchy (line of business > function > feature > component), data lineage, data dictionary; "Refactor" = deterministic COBOL->Java, "Reimagine" = rules fed to a coding agent (Claude Code). Marketing/blog sources, unverified independently. https://aws.amazon.com/blogs/migration-and-modernization/reimagining-mainframe-applications-with-aws-transform-and-claude-code/ (body not retrievable; details from search summary).
- IBM WCA4Z: Granite-based translator plus separate testing framework: symbolic execution generates COBOL unit tests, external calls mocked, converted to JUnit against the Java (arXiv 2504.10548 https://arxiv.org/abs/2504.10548); plus analytic checkers + LLM-as-judge for quality scoring (arXiv 2507.23356 https://arxiv.org/abs/2507.23356); IBM notes program equivalence is undecidable so scoring is used.
- Agentic validation: "Locksmith Loop" (arXiv 2607.28271, https://arxiv.org/abs/2607.28271): dual COBOL/Java runtimes with mocks, agentic witness search over input mocks to push past coverage plateaus; 430-4,114 LOC programs; nearly full coverage on two open-source programs, 91.90% branch on an internal one; Java matched COBOL in all accepted tests. Small sample (3 programs).

No open-source COBOL migration project found that uses LangGraph, OpenAI Agents SDK, Claude Agent SDK, CrewAI or AG2 (search found none; the documented real-world COBOL ones are AutoGen -> Semantic Kernel -> Microsoft Agent Framework). Framework choice is therefore not evidence-driven; pick on ergonomics.

### 3.2 Framework choice for us
- A migration pipeline is mostly a deterministic DAG (parse -> graph -> per-unit loop). A plain Python orchestrator (or LangGraph for explicit state/checkpoints and human-in-the-loop interrupts) beats a free-form "agent chat" framework. Microsoft abandoned chat-style AutoGen orchestration for structured processes.
- Use the vendor SDK only inside nodes that need real exploration (e.g. Claude Agent SDK or plain tool-use loop for the analyzer agent).
- Avoid CrewAI/AutoGen-style role chat for translation: harder to make deterministic and to log provenance.

### 3.3 Role split (recommended)
Analyzer (read-only, tools) -> Rule extractor (structured JSON) -> Translator (skeleton then bodies) -> Compiler-feedback repairer -> Test generator -> Differential runner (deterministic, no LLM) -> Divergence triager/repairer -> Reviewer/judge (second model, different family if possible) -> Human gate.

---

## 4. Guardrails and hallucination control

Deterministic spine, LLM in narrow steps:
- Facts (fields, PICs, call graph, copybook layouts) come from the parser, never from the LLM. Inject them as "ground truth" and have a checker reject output that references fields/calls not in the model (Starforge-style "parity" checker is the idea; we can implement: every COBOL paragraph name and data item must appear in generated code or a mapping table).
- Structured outputs: use JSON-schema / tool-use enforced output for rules, summaries, mappings. Reject and retry on schema failure.
- Output guard: reject empty, truncated, placeholder (`// TODO`, `...`) code before writing (Starforge).
- Compile gate with bounded repair rounds (3) and rollback if error count increases.
- Behavioural gate: differential tests against the GnuCOBOL-built original. This is the only real equivalence evidence.
- Explicit unknowns: when behaviour is unknown, generate a boundary interface and mark `// ASSUMPTION:` rather than inventing (Starforge pattern). Surface assumptions in the report.
- Low temperature (Microsoft used 0.1 / top_p 0.5). Note: some current Claude models restrict sampling parameters; check docs before relying on temperature. UNVERIFIED for 5.x models.
- Consistency checks: run extraction twice (or two models) and diff; disagreement -> human queue. Thoughtworks recommends tracking drift (variance across runs) as a metric.
- Numeric fidelity: COBOL PIC 9(n)V99 COMP-3, truncation on MOVE, ROUNDED, ON SIZE ERROR, signed zones, EBCDIC vs ASCII collation. Translate to `BigDecimal` with explicit scale/rounding (Java) or a decimal library (Go) via a generated, unit-tested helper library (a "COBOL runtime" shim), not ad hoc LLM code. A practitioner write-up notes output spot-checks miss fixed-point decimal edge cases (https://dev.to/vaibhav_tech4biz/ai-can-migrate-your-cobol-to-java-it-cant-prove-it-didnt-break-anything-we-built-the-part-that-4ohg, blog, UNVERIFIED).
- Provenance: store for every generated artifact: source file + line range + hash, copybook versions, prompt template ID/version, model ID, parameters, timestamp, retrieved context IDs, compile result, test results, reviewer. Requirement "traceability" = rule ID -> COBOL lines -> Java method -> test case.
- Prompt injection / data safety: comments in legacy code are data, not instructions (REA-style note; cheap to add).

Prompt patterns that work (mostly from project reports; no controlled ablations found, so label as practice, not proven):
1. Explain-then-translate: first a paragraph-by-paragraph natural-language summary and data-flow table, then code.
2. Skeleton first: generate class/method signatures and field mapping from the data division; then fill bodies paragraph by paragraph (keeps Java idiomatic, avoids "JOBOL" - Microsoft's explicit goal).
3. Few-shot with a worked example of PIC/COMP-3/REDEFINES handling and the project's runtime helper API.
4. Always include the expanded copybook layout in the prompt.
5. Idiomatic, not literal: convert PERFORM/GO TO to structured control flow, but keep a paragraph-name -> method-name map for traceability.

---

## 5. LLM-driven test generation and the oracle problem

- Oracle: the original COBOL, compiled with GnuCOBOL, on the same inputs. Differential testing: normalise non-essential fields, classify each difference (bug / intended / representation / undocumented behaviour) (https://www.freecodecamp.org/news/differential-testing-legacy-migration/ , tutorial).
- Input generation options, in cost order:
  1. Characterization: record real or provided sample inputs/outputs (golden master). If the hackathon gives data files, use them first.
  2. LLM proposes inputs from rules (boundary values per decision: equal, just above/below, max PIC value, negative, zero, spaces in numeric field). Cheap and good at semantic edge cases.
  3. Coverage-guided loop: run COBOL under GnuCOBOL with coverage (`cobc --coverage`/gcov, UNVERIFIED flag details), feed uncovered branches + code slice back to the LLM, repeat. Same shape as "Eliminating Covered Code" (arXiv 2602.21997, https://arxiv.org/abs/2602.21997) and Locksmith Loop (above).
  4. Symbolic/concolic generation (SEDCoT, IBM WCA4Z framework). Heavy to build; skip for a hackathon except as a cited roadmap item.
  5. Property-based tests (jqwik for Java, `rapid`/`testing/quick` for Go): LLM proposes properties from extracted rules (e.g. "balance never negative after posting", "output record length constant"). For equivalence the strongest property is `java(x) == cobol(x)`.
- Findings on LLM-generated tests generally: coverage drops when software changes (pass rate of new tests 66%, branch coverage 60% under semantic changes, arXiv 2603.23443 https://arxiv.org/abs/2603.23443); coverage and mutation score are imperfect measures of test quality (arXiv 2610.32548, title only). Use mutation testing (PIT) on the Java side as a sanity gauge if time.
- Anthropic and Thoughtworks both say AI-designed tests are preliminary and need human review.
- Report equivalence honestly: "N inputs, branch coverage X% of COBOL, 0 divergences" - not "proven equivalent".

---

## 6. Business-rule extraction with LLMs

- Evidence: COBRAIN (EASE 2025, https://dl.acm.org/doi/10.1145/3756681.3756982): LLM-based extractor F1 0.73 vs rule-based COBREX 0.59 against manually curated ground truth (precision 1.0, recall 0.746 on one comparison); includes user comprehension study. IBM A-COBREX (ICSE 2025 demo, https://conf.researchr.org/details/icse-2025/icse-2025-demonstrations/2/A-COBREX-A-Tool-for-Identifying-Business-Rules-in-COBOL-Programs): control-flow-based, multi-variable rules; no numbers found. EPAM claims 85% accuracy with OpenAI models (vendor, no method; UNVERIFIED) https://solutionshub.epam.com/blog/post/cobol-code . Confidence estimation paper notes legacy code often lacks ground truth (arXiv 2611.09846 https://arxiv.org/pdf/2611.09846).
- Output formats: AWS uses Given/When/Then structured records with acceptance criteria and a four-level hierarchy. I found no source evaluating DMN or decision-table output from LLMs - **no evidence**. My recommendation: JSON schema as the source of truth, rendered to Gherkin and a decision table for humans.
- Suggested rule schema (JSON): `rule_id, name, description_nl, kind (validation|calculation|routing|state-change|io), inputs[{field, pic, source}], outputs[], conditions[], actions[], exceptions, source_refs[{file, start_line, end_line, paragraph}], confidence, assumptions[], tests[]`.
- Validation: (a) schema check; (b) each source_ref must resolve and every field must exist in the parser model; (c) round-trip: have a second model reconstruct behaviour from the rule only and compare on generated tests; (d) every rule must have >=1 generated test that hits its lines (coverage mapping = traceability); (e) SME review queue sorted by low confidence.
- Known accuracy issues: LLMs miss rules hidden in GO TO flow, in numeric edge handling (truncation, ROUNDED), in implicit file-status handling, and in copybook REDEFINES. Recall is the weak side (COBRAIN recall 0.746).

---

## 7. Cost, latency, privacy

MY ESTIMATE (not sourced). Assumptions: 100k LOC COBOL ~ 1.2M input tokens (about 12 tokens/line incl. copybooks; real number varies); pipeline = analysis pass + rule extraction + translation (source + retrieved context ~2x) + test gen + ~3x repair/judge overhead -> roughly 12M input and 4M output tokens total.
- Sonnet 5.5 ($2/$10): ~$24 + ~$40 = ~$65
- Opus 5.5 ($4/$20): ~$130
- Fable 5.2 ($8/$40): ~$260
- Batch (-50%) and caching (reads 5% of input price) can cut these substantially; mixed routing (Haiku 5.5 for summaries/classification at $0.10/$0.50, Sonnet for translation, Opus/Fable only for hard repairs and judging) likely lands at a few tens of dollars.
So token cost is trivial next to human review time. Latency: translation is parallelizable per program; wall-clock is dominated by compile/test loops.
Anthropic prices source: https://platform.claude.com/docs/en/models/overview .

Privacy / on-prem (banks, government):
- Options: (a) cloud models via region-pinned endpoints (Bedrock regional endpoints "guaranteed data routing", Google Cloud, Microsoft Foundry - same Anthropic page); (b) fully on-prem open model; (c) IBM WCA4Z on-prem.
- On-prem reference: gpt-oss-120b via vLLM, OpenAI-compatible API, 96GB GPU for a small team (https://eurokommerz.at/blog/cobol-modernisation-with-a-local-llm/; sizing = guide's estimates, MLPerf figure 15,256 tok/s on 8-card server is for offline throughput with its own inputs). Smaller models trailed on translation.
- Design for model-agnosticism: single `LLMClient` interface with OpenAI-compatible and Anthropic backends so that "swap to on-prem model" is a config change. Starforge does the same (Azure OpenAI / Copilot / OpenAI).
- Redaction: replace customer names/IDs in literals and comments before sending to cloud; keep mapping locally. Log all prompts locally for audit.
- Content filters: Microsoft had to sanitize content to avoid Azure OpenAI content filtering and add retries.

---

## 8. Fine-tuning: worth it?

- Evidence for: COBOL-Coder (Qwen2.5-Coder 7B/14B, continued pretraining + instruction data: 31,492 compilable GitHub COBOL files (38.4M tokens), ~173k synthetic Java->COBOL pairs generated from The Stack v2 and filtered by compiler + LLM score, 153k Q&A from textbooks) took COBOLEval from <3 to 44-49 Pass@1 and Java->COBOL from ~0 to 27-35. Training method (LoRA vs full) not stated in the paper. Hyperparameters imply large-scale training (global batch 2048), not a hackathon job. https://arxiv.org/html/2604.03986v1
- But for our direction (COBOL->Java) the gain over general models is small or negative: COBOL-Coder-14B 83.91 vs GPT-4o 85.31 and gpt-oss-120B 89.51.
- Practitioner LoRA adapters exist (e.g. Llama-3.2 COBOL->Python QLoRA adapter on Hugging Face, self-reported, UNVERIFIED: https://huggingface.co/dhirajpatra/Llama-32-COBOL-to-Python-Financial-Modernization-Adapter).
- Data that exists: public COBOL on GitHub (small, ~40k files after cleaning), synthetic Java->COBOL via compiler-verified generation, MainframeBench/Mainframe-Instruct (53k entries), COBOL-JavaTrans (143 pairs). No large public COBOL<->Java parallel corpora with tests.
- Verdict: **do not fine-tune in a hackathon.** Spend the time on the verification loop. Mention fine-tuning on customer's own COBOL/Java pairs as a roadmap item (a site-specific dialect adapter), and the "teach parser" idea from Starforge for site-specific words.

---

## 9. Recommended AI architecture for our pipeline

Principle: deterministic where it can be, LLM where it must be, every LLM output gated by a machine check, every artifact traceable.

```
sources (COBOL/FORTRAN + copybooks + JCL + sample data)
  -> [D1] preprocess + parse (ProLeap or fallback regex) -> program model JSON
  -> [D2] graph store (NetworkX/SQLite; Neo4j optional): programs, paragraphs, copybooks, files, fields, CALL/PERFORM/COPY/READ/WRITE edges
  -> [L1] Analyzer agent (tool-use: grep, get_paragraph, get_copybook, callers/callees, field_usage) -> paragraph/program/cluster summaries (JSON, w/ line refs)
  -> [L2] Rule extractor (JSON schema; run 2x or 2 models; diff) -> rules.json -> render Gherkin + decision tables
  -> [D3] Migration planner: topological order by dependency graph, waves, eligibility labels (Verified / Assumptions / Blocked)
  -> [L3] Translator: (a) skeleton from data division + runtime shim API (BigDecimal/COMP-3 helpers, file I/O adapters; hand-written + unit tested, not LLM-generated), (b) fill paragraph bodies with explain-then-translate, context = unit + layouts + callee signatures + its rules
  -> [D4] Gates: output guard -> compile (mvn / go build) -> static checks (all paragraphs/fields/calls mapped)
  -> [L4] Repair agent (<=3 rounds, rollback if worse)
  -> [L5] Test generator: boundary inputs from rules + coverage-guided loop on GnuCOBOL build (uncovered branches fed back); property tests
  -> [D5] Differential runner: GnuCOBOL original vs Java/Go on same inputs; compare normalized outputs/files/return codes
  -> [L6] Divergence triager (minimized counterexample -> hypothesis -> patch) -> back to L4; max N loops then human queue
  -> [L7] Judge/reviewer (different model family or tier): idiomatic check, rule-to-code coverage, unresolved ASSUMPTIONs
  -> [H] Human gates: rule review (low-confidence only), assumption sign-off, final diff review
  -> [D6] Build/deploy (Maven/Gradle or go mod, Dockerfile, CI) + traceability report
```
(D = deterministic, L = LLM, H = human.)

Concrete choices:
- Orchestrator: plain Python state machine with per-unit checkpoints (SQLite), or LangGraph if the team already knows it, using its interrupt for human gates. Do not use chat-style multi-agent frameworks for the spine. Use Claude Agent SDK or a plain tool-use loop only inside L1/L6.
- Model routing (Anthropic IDs verified; swap equivalents for OpenAI/Google after checking their docs): Haiku 5.5 for per-paragraph summaries, classification, schema fixing; Sonnet 5.5 for translation, rule extraction, test generation (default workhorse); Opus 5.5 or Fable 5.2 for hard repairs, divergence triage and judge; use Batch API and prompt caching for bulk steps. On-prem fallback profile: gpt-oss-120b via vLLM behind the same client interface. Run a 1-hour bake-off on 5 provided programs before locking in; no published COBOL numbers cover these models.
- Structured outputs for: summaries, rules, mapping tables (paragraph -> method, field -> field), test cases, findings. Schema-validate; retry on failure.
- Provenance DB (SQLite) row per LLM call: input hash, context refs, prompt version, model, params, output hash, gate results. Traceability matrix: rule -> COBOL lines -> generated method -> tests -> last pass/fail.
- Idiomatic target, not literal: generate service/domain classes + a shared runtime library; keep paragraph-name comments for traceability.
- Metrics to show judges: compile success after N repair rounds, branch coverage of COBOL under generated tests, divergence count (found/fixed), rules extracted with % having tests, token cost per KLOC, number of ASSUMPTIONs flagged, human-review minutes saved.
- Honesty slide: parity/structural scores and finite test passes are evidence, not proof; list known unsupported constructs (e.g. ALTER, self-modifying code, CICS/IMS if not mocked) as Blocked, not silently translated.
- Skip: fine-tuning, Neo4j (unless time), symbolic execution, DMN, multi-framework agent zoo.

---

## Source list (primary links)
- COBOL-Coder: https://arxiv.org/html/2604.03986v1 ; https://github.com/COBOL-Coder
- XMainframe/MainframeBench: https://arxiv.org/html/2408.04660v2
- SEDCoT: https://arxiv.org/abs/2607.04092
- Locksmith Loop: https://arxiv.org/abs/2607.28271
- IBM test framework: https://arxiv.org/abs/2504.10548 ; quality eval: https://arxiv.org/abs/2507.23356
- COBRAIN: https://dl.acm.org/doi/10.1145/3756681.3756982
- GraphRAG legacy migration: https://arxiv.org/pdf/2507.03226
- Microsoft CAMF blog: https://devblogs.microsoft.com/all-things-azure/how-we-use-ai-agents-for-cobol-migration-and-mainframe-modernization/
- Azure-Samples repo: https://github.com/Azure-Samples/Legacy-Modernization-Agents
- Anthropic COBOL post: https://claude.com/blog/how-ai-helps-break-cost-barrier-cobol-modernization
- Thoughtworks critique: https://www.thoughtworks.com/en-th/insights/articles/claude-code-cobol-modernization-reality
- AWS Transform + Claude Code: https://aws.amazon.com/blogs/migration-and-modernization/reimagining-mainframe-applications-with-aws-transform-and-claude-code/
- On-prem guide: https://eurokommerz.at/blog/cobol-modernisation-with-a-local-llm/
- Claude models/pricing: https://platform.claude.com/docs/en/models/overview
- ProLeap parser: https://github.com/uwol/proleap-cobol-parser
