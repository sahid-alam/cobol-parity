"""Planted faults: typical AI translation mistakes, patched into the reference Java to prove the
datasets catch them (CONTRACTS.md sections 6, 9).

Each fault is a few exact text replacements on the reference `Cbact04c.java`. An anchor must
occur exactly once, so a fault can never silently stop applying when the reference changes.
`apply` writes the patched source to `out/<P>/impl/fault-<id>/` and compiles it, so
`parity verify --impl fault-<id>` works too. `run_faults` verifies every fault against the
non-abend datasets (COBOL runs once per dataset) and records the first difference.
"""

from __future__ import annotations

from pathlib import Path

from parity import cobol, compare, javarun, paths
from parity.model import Fault, FaultResult, FieldDiff, ParityError

PROGRAM = "CBACT04C"

# The reference statement R7, reused by faults that rewrite it.
_COMPUTE = (
    "wsMonthlyInt.store(Num.div(tranCatBal.value().multiply(disIntRate.value()), TWELVE_HUNDRED));"
)
_QUOTIENT = "Num.div(tranCatBal.value().multiply(disIntRate.value()), TWELVE_HUNDRED)"

# id -> (fault, [(anchor, replacement), ...])
_SUITE: dict[str, tuple[Fault, list[tuple[str, str]]]] = {
    f.id: (f, patches)
    for f, patches in [
        (
            Fault(
                "F1",
                "Interest rounded half-up instead of truncated",
                "rounding",
                "COMPUTE without ROUNDED truncates; the AI rounds the monthly interest with"
                " RoundingMode.HALF_UP (19.5369 -> 19.54 instead of 19.53).",
            ),
            [
                (
                    _COMPUTE,
                    f"wsMonthlyInt.store({_QUOTIENT}.setScale(2, java.math.RoundingMode.HALF_UP));",
                )
            ],
        ),
        (
            Fault(
                "F2",
                "Interest computed in binary floating point",
                "floating-point",
                "The AI computes bal * rate / 1200 in double: exact-cent results such as 6.33"
                " come out as 6.3299.. and truncate a cent low.",
            ),
            [
                (
                    _COMPUTE,
                    "wsMonthlyInt.store(BigDecimal.valueOf(tranCatBal.value().doubleValue()"
                    " * disIntRate.value().doubleValue() / 1200));",
                )
            ],
        ),
        (
            Fault(
                "F3",
                "Last-account quirk 'fixed'",
                "quirk-fixed",
                "The COBOL never updates the last account (fact 6). The AI adds the 'missing'"
                " final update after the loop, so the last account's balance changes.",
            ),
            [
                (
                    "    tcatbalfClose();\n",
                    '    if (!wsFirstTime.text().equals("Y")) {\n      updateAccount();\n    }\n'
                    "    tcatbalfClose();\n",
                )
            ],
        ),
        (
            Fault(
                "F4",
                "No DEFAULT disclosure-group fallback",
                "fallback",
                "On status 23 the COBOL rereads the rate with group DEFAULT; the AI treats a"
                " missing rate as 0, so no interest is charged.",
            ),
            [("      getDefaultIntRate();\n", '      disIntRate.moveLiteral("0");\n')],
        ),
        (
            Fault(
                "F5",
                "Cycle credit/debit not reset",
                "state-reset",
                "1050-UPDATE-ACCOUNT zeroes ACCT-CURR-CYC-CREDIT and -DEBIT; the AI only adds"
                " the interest to the balance.",
            ),
            [
                (
                    '    acctCurrCycCredit.moveLiteral("0");\n'
                    '    acctCurrCycDebit.moveLiteral("0");\n',
                    "",
                )
            ],
        ),
        (
            Fault(
                "F6",
                "High-order truncation dropped (BigDecimal accumulator)",
                "overflow",
                "The AI keeps the interest total in an unbounded BigDecimal (setScale only), so"
                " the S9(9)V99 overflow of WS-TOTAL-INT never happens and the balance differs.",
            ),
            [
                (
                    "  private final CobRecord wsMiscVars = new CobRecord(34);\n",
                    "  private BigDecimal totalInt = BigDecimal.ZERO;\n"
                    "  private final CobRecord wsMiscVars = new CobRecord(34);\n",
                ),
                (
                    '            wsTotalInt.moveLiteral("0");\n',
                    '            wsTotalInt.moveLiteral("0");\n'
                    "            totalInt = BigDecimal.ZERO;\n",
                ),
                (
                    "wsTotalInt.store(wsTotalInt.value().add(wsMonthlyInt.value()));",
                    f"totalInt = totalInt.add({_QUOTIENT}"
                    ".setScale(2, java.math.RoundingMode.DOWN));",
                ),
                (
                    "acctCurrBal.store(acctCurrBal.value().add(wsTotalInt.value()));",
                    "acctCurrBal.store(acctCurrBal.value().add(totalInt));",
                ),
            ],
        ),
        (
            Fault(
                "F7",
                "TRAN-DESC padded with spaces",
                "low-values",
                "STRING leaves the rest of TRAN-DESC as low-values (fact 5); the AI builds the"
                " text and MOVEs it, which pads with spaces.",
            ),
            [
                (
                    'tranDesc.string("Int. for a/c ", acctId.text());',
                    'tranDesc.moveAlpha("Int. for a/c " + acctId.text());',
                )
            ],
        ),
        (
            Fault(
                "F8",
                "Negative zero lost on MOVE to TRAN-AMT",
                "sign",
                "MOVE copies the sign as stored (fact 14); the AI decodes WS-MONTHLY-INT to a"
                " BigDecimal and encodes it again, turning 0000000000p into 00000000000.",
            ),
            [("tranAmt.moveZoned(wsMonthlyInt);", "tranAmt.store(wsMonthlyInt.value());")],
        ),
        (
            Fault(
                "F9",
                "TRAN-AMT written unsigned",
                "sign",
                "The AI misreads PIC S9(09)V99 as unsigned: negative interest is written as a"
                " positive amount.",
            ),
            [
                (
                    "tranAmt.moveZoned(wsMonthlyInt);",
                    "tranRecord.putZoned(132, 11, 2, false, wsMonthlyInt.value());",
                )
            ],
        ),
        (
            Fault(
                "F10",
                "Zero-rate test with BigDecimal.equals",
                "comparison",
                "IF DIS-INT-RATE NOT = 0 is numeric; the AI writes !rate.equals(ZERO), which is"
                " true for 0.00 (scale 2), so zero-rate rows write transactions.",
            ),
            [
                (
                    "if (disIntRate.value().signum() != 0) {",
                    "if (!disIntRate.value().equals(BigDecimal.ZERO)) {",
                )
            ],
        ),
        (
            Fault(
                "F11",
                "TRAN-ID suffix formatted 5 digits wide",
                "formatting",
                "WS-TRANID-SUFFIX is PIC 9(06); the AI formats it with %05d, so TRAN-ID is one"
                " byte short and its last byte keeps stale content.",
            ),
            [
                (
                    "tranId.string(parmDate.text(), wsTranidSuffix.text());",
                    'tranId.string(parmDate.text(), String.format("%05d",'
                    " wsTranidSuffix.value().intValue()));",
                )
            ],
        ),
        (
            Fault(
                "F12",
                "Monthly interest added to the total before its S9(9)V99 fit",
                "overflow",
                "The AI keeps the monthly interest as a local BigDecimal (setScale only) and"
                " adds that to WS-TOTAL-INT; only TRAN-AMT gets the overflow truncation. Same-sign"
                " overflows hide it, mixed signs do not.",
            ),
            [
                (
                    "wsTotalInt.store(wsTotalInt.value().add(wsMonthlyInt.value()));",
                    f"wsTotalInt.store(wsTotalInt.value().add({_QUOTIENT}"
                    ".setScale(2, java.math.RoundingMode.DOWN)));",
                )
            ],
        ),
    ]
}

FAULTS: list[Fault] = [fault for fault, _ in _SUITE.values()]


def reference_source(program: str) -> Path:
    main = paths.load_spec(program)["java_main"]
    return (
        paths.PROTO / "java" / "app" / "src" / "main" / "java" / (main.replace(".", "/") + ".java")
    )


def patched(fault_id: str, source: str) -> str:
    """The reference source with the fault's replacements; each anchor must occur exactly once."""
    if fault_id not in _SUITE:
        raise ParityError(f"unknown fault {fault_id!r} (known: {', '.join(_SUITE)})")
    for anchor, replacement in _SUITE[fault_id][1]:
        n = source.count(anchor)
        if n != 1:
            raise ParityError(f"fault {fault_id}: anchor found {n} times, expected 1: {anchor!r}")
        source = source.replace(anchor, replacement)
    return source


def apply(program: str, fault_id: str) -> Path:
    """Write the patched source to impl/fault-<id>/ and compile it to impl/fault-<id>/classes."""
    if program.upper() != PROGRAM:
        raise ParityError(f"no planted faults for {program}")
    ref = reference_source(program)
    impl = f"fault-{fault_id}"
    out = paths.program_dir(program) / "impl" / impl / ref.name
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(patched(fault_id, ref.read_text()))
    javarun.compile_candidate(program, impl, out)
    return out


def _caught(fault: Fault, c) -> FaultResult:
    """A record-count mismatch leads (shifted records make every later field look wrong)."""
    counts = [(n, s) for n, s in c.files.items() if s.records_cobol != s.records_java]
    parts = [f"{n} records {s.records_cobol} vs {s.records_java}" for n, s in counts]
    if c.diffs:
        parts.append(f"{len(c.diffs)} field difference{'s' * (len(c.diffs) != 1)}")
    if c.rc_cobol != c.rc_java:
        parts.append(f"exit code {c.rc_cobol} vs {c.rc_java}")
    if not c.stdout_equal and not c.diffs:
        parts.append("stdout differs")
    first = c.diffs[0] if c.diffs else None
    if counts:
        n, s = counts[0]
        at = min(s.records_cobol, s.records_java)
        first = FieldDiff(n, at, "record count", 0, 0, str(s.records_cobol), str(s.records_java))
    return FaultResult(fault, True, first, f"caught on {c.dataset}: {'; '.join(parts)}")


def run_faults(program: str, datasets: list[str] | None = None) -> list[FaultResult]:
    """Verify every fault on the non-abend datasets (`edge` first); a fault is caught by the first
    dataset whose comparison is not ok."""
    if program.upper() != PROGRAM:
        raise ParityError(f"no planted faults for {program}")
    names = [
        n for n in compare.dataset_names(program, datasets) if not compare.is_abend(program, n)
    ]
    if not names:
        raise ParityError(f"no non-abend datasets for {program}")
    names.sort(key=lambda n: n != "edge")
    cobol.build(program)
    javarun.build()
    cobol_runs = {}
    results = []
    for fault in FAULTS:
        apply(program, fault.id)
        result = FaultResult(fault, False, None, f"no difference on {len(names)} datasets")
        for name in names:
            if name not in cobol_runs:
                cobol_runs[name] = compare.run_cobol(program, name)
            java = javarun.run(program, name, f"fault-{fault.id}")
            c = compare.compare(program, cobol_runs[name], java)
            if not c.ok:
                result = _caught(fault, c)
                break
        results.append(result)
    return results
