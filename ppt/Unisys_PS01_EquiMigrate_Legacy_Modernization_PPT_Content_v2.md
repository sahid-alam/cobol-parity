# EquiMigrate: PPT content (v2, revised after team review)
**CODERED'26 · Unisys Exclusive · PS 01: AI-Driven Legacy Application Modernization**

> For the person building the deck: there's one section per template slide, in template order. **"On slide"** is the text that goes on the slide. Keep it short, since the template's text area is about half the slide. **"Speaker notes"** is what we say out loud. **"Visual"** is what to put in the empty right-hand area. **No extra slides.** Everything fits the 6 template slides. Deep-dives A and B at the end are only for speaker notes and Q&A, so don't make slides from them.

**What changed in v2 (team review)**

1. Dependency modernization is now a concrete, rule-based process: schema discovery, type mapping, data migration, and reconciliation.
2. "Proof" is replaced by **measured equivalence evidence**: coverage-guided tests, differential fuzzing, and mutation score, reported per business rule.
3. Scope is phased. **Round 2 prototype:** COBOL → Java batch, working end to end. **Finale (28 Dec):** the full project, with mutation testing, the evidence gate, FORTRAN → Go and the full dashboard.

---

## Slide 1: Solution Outline / Objective (title slide)

**On slide**

- **Track Name & Idea Number:** Unisys Exclusive, PS 01: AI-Driven Legacy Application Modernization
- **Team Name:** ____________
- **Team Leader Name:** ____________

**Tagline (under the title, optional)**

> EquiMigrate: COBOL → Java modernization you can **verify, not just trust**. Old and new code run side by side, test strength is measured for every business rule, and every step is traced.

**Speaker notes**
Banks, airlines and governments still run critical systems on COBOL. Translating the code is the easy part. Trusting the translation is the hard part. We built a small but complete pipeline. It analyses a COBOL batch application, extracts its business rules, migrates code and data to Java and PostgreSQL, and produces measurable evidence that behaviour is unchanged. Every step is traceable.

---

## Slide 2: Idea / Solution / Prototype & Use Cases

**On slide**

- **Problem:** AI can translate COBOL, but nobody can sign off on a translation without evidence that behaviour is unchanged.
- **Our pipeline (COBOL → Java):**
  1. **Analyse:** a parser builds the dependency graph (programs, copybooks, files, CALL/PERFORM).
  2. **Extract rules (AI):** business rules in plain English, each linked to its source lines.
  3. **Migrate code (AI):** idiomatic Java, with BigDecimal for COBOL decimals.
  4. **Migrate data (rule-based, no AI):** copybook → PostgreSQL schema by fixed type rules. Load, then reconcile with counts, checksums and a round-trip byte compare.
  5. **Verify:** same inputs into old COBOL and new Java, then compare outputs **and** final data. Each rule gets an evidence score (branch coverage + mutation score), and weak rules go to a human.
  6. **Repair:** failures go back to the AI, and humans review what stays unresolved.
  7. **Ship:** one-command build and deploy (Docker Compose).
- **Prototype demo:**
  - Upload a COBOL batch app.
  - See the equivalence report per rule (coverage %, mutation score, pass or fail).
  - Click any COBOL line to see its rule, its Java method and its tests.
- **Use cases:**
  - Unisys ClearPath / mainframe modernization.
  - Documenting undocumented legacy code.
  - Audit evidence for regulators.

**Speaker notes**

- **AI is used in only two places:** understanding rules and writing code. Everything that must be exact is deterministic code we wrote: parsing, schema mapping, data migration and comparison. AI mistakes show up as failing checks, never as silent bugs.
- **"No evidence, no merge."** A rule is marked *verified* only when its code paths are covered and the tests catch injected bugs. Otherwise it is flagged for human review.

**Visual:** a split screen. COBOL on the left, Java on the right, and in the middle a per-rule card: "BR-007 Interest calc · 100% branches · mutation score 92% · ✓ verified". The numbers are illustrative; replace them with real ones after the build.

---

## Slide 3: Technology Stack & Dependencies / Show-stoppers

**On slide: tech stack (kept small on purpose)**

| Layer | Tools |
|---|---|
| Parsing & analysis | ANTLR / tree-sitter COBOL grammar, copybook resolver, NetworkX dependency graph |
| AI (2 steps only) | LLM via API (Claude / GPT class), with an **on-prem open model option (e.g. Qwen-Coder)** for banks that can't send code to the cloud |
| Legacy oracle | GnuCOBOL (with execution tracing for coverage) |
| Target | Java 21 + Maven, JDBC, BigDecimal; JUnit 5, jqwik (property tests), PIT (mutation testing) |
| Data | PostgreSQL; rule-based schema mapper + loader + reconciliation |
| Deploy | Docker Compose (app + PostgreSQL), one command |
| UI | React + React Flow (graph), Monaco (side-by-side code), traceability and evidence report |

**On slide: show-stoppers and how we handle them**

- **Tests ≠ mathematical proof.** We measure how strong the evidence is (coverage plus mutation score), report it per rule, and flag weak rules for humans.
- **COBOL dialects** (Unisys ClearPath MCP / OS 2200 vs GnuCOBOL). A dialect adapter normalises syntax before parsing. We demo on standard COBOL.
- **Online / CICS / JCL can't run in GnuCOBOL.** The demo is scoped to batch programs. Online flows are on the roadmap.
- **Decimal precision and REDEFINES.** Decimal types are mapped exactly. REDEFINES are flagged for a human decision, never guessed.
- **No real Unisys client code.** We use public sample COBOL (e.g. the AWS CardDemo batch programs, or a bank interest / payroll batch).

**Speaker notes**
We deliberately cut scope to COBOL → Java batch. A small pipeline that works end to end is more convincing than a broad one that half works. Extensibility is designed in: language front-ends and target back-ends are plug-ins. Our Round 2 prototype is COBOL → Java. FORTRAN → Go is added for the finale through the same interface.

---

## Slide 4: Novelty / Market Analysis / Revenue Model

**On slide: what's new**

- **Open, platform-neutral verification.** The legacy program is the test oracle, and equivalence is checked on outputs **and** on the final database state, on inputs the repair loop never saw.
- **Measured test strength.** Coverage-guided input generation plus mutation testing, so "all tests pass" actually means something.
- **Deterministic data migration.** Schema, types and data are mapped by rules and reconciled record by record. No AI guessing on data.
- **Traceability matrix.** COBOL line → rule → Java method → tests → evidence score. Audit-ready.
- **Private by design.** It can run fully on-prem with open-weight models.

**On slide: market and value to Unisys**

- **Who needs it:** enterprises and governments with large COBOL estates, including Unisys ClearPath Forward clients.
- **Existing tools:**
  - AWS Transform, IBM watsonx Code Assistant for Z, Google Dual Run, Mechanical Orchard and CloudFrame already use verification-heavy approaches. They are commercial, and their public material centres on IBM z/OS.
  - Microsoft's open-source migration agents translate and map code, but do no behavioural equivalence testing.
  - The big AI tools (AWS, IBM, Google, Microsoft) document IBM z/OS only. ClearPath migrations today are done by specialist service partners (e.g. Astadia, TSRI), not by an open AI pipeline.
- **Gap:** an open, platform-neutral pipeline with measured test strength, honest Verified / Partial / Assumption labels and a path to Unisys dialects, which can run on-prem.
- **Value to Unisys** (Unisys owns the IP under the PS terms):
  - An accelerator for application-modernization engagements.
  - Fewer manual analysis and testing hours.
  - Lower migration risk.
- **Possible pricing:**
  - Per-program migration fee.
  - Subscription for continuous documentation and evidence reports.
  - Bundled with Unisys modernization services.

**Speaker notes**
Clients don't fear modernization because rewriting is hard. They fear it because a silent behaviour change in a billing or banking system is a disaster. We don't claim magic proof. We give a measurable, per-rule confidence score and tell you exactly which rules still need a human. That fits Unisys's approach of modernizing step by step around the ClearPath core instead of a big-bang replacement.

---

## Slide 5: Process Flow / Block Diagram

**Visual: blocks to draw, top to bottom; three lanes after step 3**

```
[COBOL source + copybooks + data files]
        │
        ▼
[1. Analyse]  parse → dependency graph · file layouts (FD + copybooks)
        │
        ▼
[2. Extract rules (AI)]  BR-001…  ⇄ linked to source lines
        │
        ├──────────────────────────┬──────────────────────────────────┐
        ▼                          ▼                                  ▼
[3a. Code migration (AI)]   [3b. Data migration (rules)]     [3c. Test generation]
 COBOL → Java + JDBC         copybook → PostgreSQL DDL         PIC-based boundaries
                             load records → reconcile          coverage-guided inputs
                             (counts · checksums ·             differential fuzzing
                              round-trip byte compare)
        └──────────────────────────┴──────────────────┬───────────────┘
                                                      ▼
                     [4. Differential run]  same inputs →
                      GnuCOBOL on files   vs   Java on PostgreSQL
                      compare: outputs + final data state
                                                      │
                                                      ▼
                     [5. Evidence gate]  per rule: branch coverage · mutation score (PIT)
                         │ weak / failing                     │ verified
                         ▼                                    ▼
             [Repair (AI) → back to 3a/3c]           [6. Docker Compose deploy]
              human review if still stuck
                                                      │
                                                      ▼
            [Traceability & Evidence Dashboard]  graph · side-by-side code · rule ↔ code ↔ test ↔ score
```

**Caption under the diagram (on slide, 2 lines)**

> Data: copybook → schema by fixed rules · reconciled by counts, checksums, round-trip byte compare.
> Evidence gate: a rule is verified only with full branch coverage, zero diffs and a strong mutation score. Otherwise a human reviews it.

**Speaker notes**
Walk the arrow. Understand, then three parallel tracks (code, data, tests), then run old and new side by side, then the evidence gate decides. Weak evidence goes back for repair or to a human. Only verified code ships.

---

## Slide 6: Team Details

**On slide**

- Team Leader Name: ____________
- Member 1 Name: ____________
- Member 2 Name: ____________
- Member 3 Name: ____________
- Phone Number: ____________
- Email ID: ____________

---

## Deep-dive A (speaker notes / Q&A only, not a slide): how dependency (data) modernization works

**Points to say**

1. **Discover schema.** Parse each file's SELECT/FD plus its copybook to get every field: name, PIC, USAGE, OCCURS, REDEFINES and byte offset. RECORD KEY becomes the primary key, and ALTERNATE KEY becomes an index.
2. **Map types by fixed rules**, not AI:
   - `PIC S9(7)V99 COMP-3` → `NUMERIC(9,2)`
   - `PIC X(30)` → `CHAR(30)`
   - `PIC S9(4) COMP` → `SMALLINT`
   - OCCURS → child table
   - REDEFINES → flagged for a human
3. **Generate the access layer.** COBOL file verbs map to SQL with the same semantics:
   - READ KEY → select by key
   - READ NEXT → ordered cursor
   - WRITE / REWRITE / DELETE → insert / update / delete
   - File-status codes → the same status values in Java
4. **Migrate the data.** Decode fixed-width records (packed decimals, EBCDIC if present) and bulk-load them into PostgreSQL.
5. **Reconcile the data:**
   - Row counts match.
   - Per-column sums and checksums match.
   - **Round-trip:** export from PostgreSQL back to the original record format and byte-compare it with the source file.
6. **Verify behaviour:**
   - Run COBOL on the files and Java on PostgreSQL with the same transactions.
   - Compare the reports **and** the final data. The end-state table is exported back to file format and diffed against COBOL's output file.

**Speaker notes**
AI only suggests readable column names. Every type, key and byte offset comes from the copybook through fixed rules, so the mapping is repeatable and auditable. The round-trip byte compare is our strongest data check: if converting to PostgreSQL and back reproduces the exact original file, nothing was lost. Embedded SQL (EXEC SQL) migration is on the roadmap.

---

## Deep-dive B (speaker notes / Q&A only, not a slide): how we measure equivalence (and what we don't claim)

**Points to say**

- **We don't claim mathematical proof.** Passing tests can't guarantee equivalence, so we **measure how strong the evidence is** and show it for every rule.
- **Layer 1, coverage-guided inputs.**
  - GnuCOBOL traces which paragraphs and branches each input executes.
  - New inputs are generated (AI plus the IF conditions) until every branch is hit.
  - Any branch that is never reached is listed explicitly.
- **Layer 2, boundaries and fuzzing.**
  - Edge values derived from PIC clauses: max digits, overflow and ON SIZE ERROR, zero, negative, rounding at .5, spaces in numeric fields.
  - Plus thousands of random records run through both systems (differential fuzzing).
- **Layer 3, mutation testing (PIT).**
  - We inject small bugs into the generated Java.
  - If the tests don't catch a bug, the test suite is too weak, so more tests are generated for that spot.
  - **The mutation score is our test-strength metric.**
- **Evidence gate per rule.** A rule is *verified* only if it has 100% reachable-branch coverage, zero output and data differences, and a mutation score at or above the threshold. Anything else goes to human review.
- **Roadmap:**
  - Replay real historical batch inputs (golden master).
  - Symbolic checks for critical arithmetic rules.

**Speaker notes**
Instead of a vague "all tests pass", we can say this. Rule BR-007 has every branch covered, ran 5,000 differential inputs, and our tests caught 92% of injected bugs, so it is verified. Rule BR-012 has an unreachable branch, so a human must review it. The numbers are illustrative; replace them with real results. That is the kind of answer a bank's risk team can sign off on.

---

### Build plan in two phases (for the team, not for slides)

**Phase 1: working prototype for Round 2 (online pitch on 13–14 Dec, so it must be ready by 12 Dec)**
Goal: one COBOL batch app migrated end to end, shown live. Small, but every step really works.

- One COBOL batch app (3–5 programs, sequential + indexed files).
- Parser + dependency graph + copybook → PostgreSQL schema mapper.
- AI rule extraction + Java generation + repair loop.
- Data load + reconciliation (row counts, checksums).
- Differential run: same inputs into GnuCOBOL and Java, compare outputs.
- Branch coverage from the GnuCOBOL trace.
- Basic UI: graph, side-by-side code, rule ↔ code ↔ test table.
- Docker Compose deploy (one command).

**Phase 2: full project for the finale (28–29 Dec on campus; build 15–27 Dec, polish at the venue)**
Everything from Phase 1, plus:

- Round-trip byte compare + final-data-state compare.
- PIT mutation score + per-rule evidence gate (verified / needs human).
- Differential fuzzing (thousands of random records).
- FORTRAN → Go for one routine through the same plug-in interface (shows extensibility).
- Full evidence dashboard + exportable audit report.
- CI pipeline (GitHub Actions).
- On-prem model option (Qwen-Coder).
- ClearPath dialect adapter stub.

**Roadmap (talk only, not built):**

- Online/CICS, JCL, EXEC SQL migration.
- Golden-master replay of real batch history.
- Symbolic checks for critical arithmetic.
- Parallel migration across a whole estate.

### Q&A prep (not for slides)

- **"Passing tests isn't proof."** Agreed. That's why we measure test strength (branch coverage plus mutation score) per rule and send anything below the bar to a human. We report confidence, not certainty.
- **"How do you know the database migration is correct?"** Three checks: reconciliation (counts and checksums), a round-trip byte compare against the original file, and comparing the final data state after running old and new programs on the same transactions.
- **"How is this different from asking ChatGPT to convert COBOL?"** The AI is two steps out of seven. Parsing, data mapping, testing and comparison are deterministic, and nothing ships without passing the evidence gate.
- **"Why only COBOL → Java?"** We chose depth over breadth. The front-end and back-end are plug-ins, and FORTRAN → Go uses the same interface and is part of our finale build.
- **"How does it scale to millions of lines?"** We migrate program by program in dependency-graph order, run those migrations in parallel, and track the evidence score across the estate.
