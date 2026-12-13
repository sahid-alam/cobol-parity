<div align="center">

# EquiMigrate

### Modernize the application. Preserve the business.

**AI converts a whole COBOL codebase into a running Java project, then proves, byte for byte, that the Java behaves exactly like the COBOL.**

[![CI](https://github.com/sahid-alam/cobol-parity/actions/workflows/ci.yml/badge.svg)](https://github.com/sahid-alam/cobol-parity/actions/workflows/ci.yml)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Python 3.12](https://img.shields.io/badge/Python-3.12-blue)
![GnuCOBOL 3.2](https://img.shields.io/badge/GnuCOBOL-3.2-6f42c1)
![AI: Claude](https://img.shields.io/badge/AI-Claude-d97757)

*CodeRed'26 · Unisys Problem Statement 01: AI-Driven Legacy Application Modernization · Team Trailblazers*

<img src="docs/images/hero.gif" alt="parity: the AI's Java matches COBOL on 24/24 datasets, then a planted one-cent bug is caught" width="760">

<sub>A real run: the AI's Java matches COBOL on all 24 datasets, then a planted one-cent rounding bug is caught.</sub>

</div>

---

## Why this exists

AI can translate a COBOL program into Java in seconds. Then migrations stall, because **"it compiles" is not "it behaves the same."** In banking, one cent of rounding difference repeated across millions of accounts is a regulatory incident.

EquiMigrate has two halves:

| | Tool | What it does |
|---|---|---|
| 🏗️ **Convert** | [**c2j**](c2j/README.md) | Points at a whole COBOL repo and produces a runnable Maven project: every program, the JCL jobs, the z/OS utilities and CICS screens on a console. |
| 🔬 **Prove** | [**parity**](prototype/README.md) | Runs the original COBOL and the Java on the same inputs and compares every byte of every output file. Planted bugs show that the checks are strong enough. |

## Results on AWS CardDemo

[AWS CardDemo](https://github.com/aws-samples/aws-mainframe-modernization-carddemo) is a real mainframe credit-card application: 44 COBOL programs, 30,219 lines, 63 copybooks, 21 BMS screens and 55 JCL jobs.

<table>
<tr>
<td align="center"><h2>44 / 44</h2>programs converted<br>and compiling</td>
<td align="center"><h2>11 / 11</h2>JCL jobs run<br>end to end</td>
<td align="center"><h2>24 / 24</h2>datasets byte-identical<br>to COBOL (CBACT04C)</td>
<td align="center"><h2>12 / 12</h2>planted AI bugs<br>caught</td>
</tr>
</table>

- **24,807 lines of Java**, from one command, in about 12 minutes with programs converted in parallel.
- On the interest program CBACT04C, the AI translation matches COBOL on **2,198 records, byte for byte**. It got there on the first attempt, with a prompt that holds no program-specific hints.
- The verifier caught c2j's own fast-path translation of CBACT04C: it compiles and runs, but it differs from COBOL on 23 of 24 datasets. **Compiling is not correct, and that's why the proof gate exists.**

## How it works

```mermaid
flowchart LR
    A["COBOL repo<br/>programs, copybooks,<br/>JCL, BMS, CSD"] --> B["Scan<br/>dependency graph"]
    B --> C["Translate<br/>Claude, in parallel"]
    C --> D["Compile and repair<br/>errors back to the model"]
    D --> E["Sandboxed agent<br/>Docker, no network"]
    E --> F["Run every JCL job<br/>SORT, IDCAMS, CICS"]
    F --> G{"parity<br/>COBOL vs Java<br/>byte compare"}
    G -->|equal| H["Evidence report"]
    G -->|differs| I["Field-level diff<br/>back to repair"]
```

## See it run

**1. c2j converts the codebase.** Claude translates programs in parallel and compile errors go straight back to the model.

![c2j converting programs in parallel](docs/images/c2j-convert.png)

**2. The converted mainframe application runs.** All 11 JCL jobs complete on the Java side, including the IDCAMS, SORT and IEFBR14 steps.

![11 of 11 JCL jobs passing](docs/images/c2j-jobs.png)

**3. parity proves it.** COBOL and the AI's Java run on 24 datasets, and every output file is identical.

![24 of 24 datasets equivalent](docs/images/parity-verify.png)

**4. One cent gets caught.** A planted bug rounds 19.536 up to 19.54 where COBOL truncates it to 19.53, and the verifier flags it.

![Planted rounding bug caught](docs/images/fault-f1.png)

<details>
<summary><b>All 12 planted faults, and the final scoreboard</b></summary>

![12 of 12 planted faults caught](docs/images/faults.png)

![Final scoreboard](docs/images/scoreboard.png)

</details>

🎬 **Videos:**
- [`c2j-demo/c2j-demo-full.mp4`](c2j-demo/c2j-demo-full.mp4): the full conversion (3.5 min)
- [`recordings/demo.mp4`](recordings/demo.mp4): the proof (1 min 51 s)

## Quick start

```sh
git clone --recurse-submodules https://github.com/sahid-alam/cobol-parity.git
cd cobol-parity
```

**Prove (parity).** Needs GnuCOBOL 3.2 with Berkeley DB, Java 21 with Maven, Python 3.12 and [uv](https://docs.astral.sh/uv/).

```sh
cd prototype && uv venv && uv pip install -e '.[dev]'
.venv/bin/parity demo CBACT04C          # whole proof in about 30 s, offline (replays the verified AI translation)
```

**Convert (c2j).** Needs Java 21 with Maven, plus `ANTHROPIC_API_KEY` or a logged-in `claude` CLI.

```sh
cd c2j && uv venv && uv pip install -e .
c2j scan    ../spike/carddemo
c2j convert ../spike/carddemo -o ../examples/carddemo-java --data ../spike/carddemo/app/data/ASCII
c2j run     ../examples/carddemo-java job INTCALC
```

**Check c2j's output with the proof** (after `parity demo`, which creates the datasets):

```sh
(cd examples/carddemo-java && mvn -q package)
cd prototype && .venv/bin/parity verify CBACT04C --impl c2j
```

<details>
<summary><b>All parity commands</b></summary>

| Command | What it does |
|---|---|
| `parity parse CBACT04C` | Extracts files, record layouts and 11 business rules (deterministic, no AI) |
| `parity gen CBACT04C` | Generates edge-case and seeded random datasets |
| `parity translate CBACT04C` | AI translation with a repair loop; only verified results are cached |
| `parity verify CBACT04C --impl translated\|reference\|c2j\|fault-F1` | Runs COBOL and Java and compares every byte |
| `parity faults CBACT04C` | Plants 12 typical AI mistakes and checks that each one is caught |
| `parity report CBACT04C` | Builds the scoreboard and evidence report (Markdown + JSON) |
| `parity demo CBACT04C` | Runs every step above in order |

</details>

## What makes the proof trustworthy

- **Exact COBOL arithmetic.** Truncation, not rounding; zoned-decimal signs; negative zero; high-order truncation on overflow. All in BigDecimal, never floating point, and pinned by golden tests generated from GnuCOBOL.
- **Byte-level comparison.** Output files, stdout and exit codes are compared, and only wall-clock timestamps are masked.
- **Test strength is measured.** 12 planted faults (rounding, floating point, sign, overflow, low-values, quirk "fixed", and more) must each be caught.
- **No coaching.** The translation prompt holds only general dialect rules and the parser's output, never answers. A leakage test enforces this.
- **Safe AI execution.** The repair agent runs in a no-network Docker sandbox, and every accepted result is re-checked.
- **CI on every commit.** CI builds GnuCOBOL from source, runs 260 Python tests plus the Java runtime suite, and runs the full proof.

## Roadmap

| Now ✅ | Finale 🚧 | Beyond 🚀 |
|---|---|---|
| Whole-codebase conversion (44/44) | Byte-level proof for **every** program, set up from the COBOL and the JCL | On-prem model for confidential code |
| JCL jobs and CICS screens running in Java | CICS screen-by-screen verification | Dialect adapters, starting with **Unisys MCP COBOL** |
| Self-healing repair in a sandbox | Copybooks → PostgreSQL with reconciliation | FORTRAN → Go |
| Byte-level proof on CBACT04C (24/24, 12/12) | Real **IBM z/OS** as the reference ([test kit ready](prototype/zos/)) | Insurance, airlines, government |

**Honest scope:** today the byte-level proof covers one batch program, CBACT04C, against GnuCOBOL in IBM mode. All 44 programs compile and all 11 runnable jobs complete. Passing tests are strong evidence, not a mathematical proof, which is why test strength is measured as well.

## Repository layout

```
c2j/                  whole-codebase COBOL → Java converter (Python + Java scaffold)
examples/carddemo-java/  AWS CardDemo converted by c2j (44 programs, Maven project)
prototype/            parity: parser, dataset generator, COBOL runtime in Java, verifier, faults
  ├─ parity/          Python CLI
  ├─ java/            COBOL-semantics runtime + reference translation
  ├─ cache/           verified AI translations (replayed offline)
  └─ zos/             probe kit for checking against real IBM z/OS
c2j-demo/, recordings/  demo videos and screenshots
docs/images/          README screenshots
spike/carddemo/       AWS CardDemo source (git submodule, Apache-2.0)
research/, ppt/       background research and pitch material
```

## Team Trailblazers

**Madiha Iram** (team leader) · **Luzain Sara Mansoor** · **Sahid Alam**

Built for **CodeRed'26** · Unisys Exclusive PS 01

---

<sub>AWS CardDemo is an Apache-2.0 sample application from AWS, used here as a public test codebase.</sub>
