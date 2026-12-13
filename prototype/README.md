# parity

Translate a COBOL program to Java with AI, then prove that the Java behaves the same. Both
programs run on the same input data, and their outputs, stdout and exit codes are compared
byte for byte.

The reference is GnuCOBOL 3.2 (`-std=ibm`). The first program is `CBACT04C` (AWS CardDemo
interest calculation).

## Results (CBACT04C)

| | |
|---|---|
| Business rules extracted | 11 |
| Datasets | 24 (hand-written edge cases, generated seeds, and 1 abend case checked on exit code and stdout) |
| Records compared | 2,198, all byte-identical |
| AI translation | equivalent on the first attempt, with 0 repair rounds (prompt v2, no program-specific hints) |
| Planted faults caught | 12/12 |

## Setup

You need:
- GnuCOBOL 3.2 with Berkeley DB (macOS: `brew install gnucobol`; Linux: see `.github/workflows/ci.yml`)
- Java 21 and Maven
- Python 3.12 and [uv](https://docs.astral.sh/uv/)

```sh
git clone --recurse-submodules https://github.com/sahid-alam/cobol-parity.git
cd cobol-parity/prototype
uv venv && uv pip install -e '.[dev]'
```

## Run

```sh
.venv/bin/parity demo CBACT04C        # every step below, about 30 s, offline (replays the verified AI translation)
```

Or run the steps one at a time:

| Command | What it does |
|---|---|
| `parity parse CBACT04C` | Extract the record layouts and business rules |
| `parity gen CBACT04C` | Write the edge and seed datasets |
| `parity translate CBACT04C` | AI translation (needs the `claude` CLI; `--no-cache` forces a live call) |
| `parity verify CBACT04C --impl translated` | Run COBOL and Java on every dataset and compare the outputs |
| `parity faults CBACT04C` | Plant 12 known mistakes in the Java and check that each one is caught |
| `parity report CBACT04C` | Print the scoreboard and give a verdict, written to `out/CBACT04C/report.md` |

Exit codes: 0 means OK, 1 means a mismatch, a missed fault or a verdict that is not
EQUIVALENT, and 2 means an error.

## Tests

```sh
.venv/bin/pytest -q                    # Python
(cd java && mvn -q verify)             # Java runtime and reference translation
```

`CONTRACTS.md` gives the exact rules: datasets, the field-level diff, the masking of the
timestamp bytes, and when a verdict counts as EQUIVALENT. `PLAN.md` describes how the
prototype was built.
