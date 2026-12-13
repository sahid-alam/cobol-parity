"""Compare a COBOL run with a Java run, and verify an implementation on every dataset
(CONTRACTS.md sections 4-6, 9).

Every output file in the spec is compared record by record, byte for byte, with the spec's masks
blanked out. Each differing record gives one FieldDiff per differing field of the record layout
(package C); bytes no field covers are reported as "bytes a-b". Values are the raw field text
(ISO-8859-1), so the report can show the bytes and decode zoned numbers itself. The masked bytes
are not compared, but the Java side must still put a well-formed DB2 timestamp (fact 8) wherever
the COBOL side has one. stdout is compared line by line.
"""

from __future__ import annotations

import json
import re
from datetime import datetime
from itertools import pairwise

from parity import cobol, javarun, layout, paths
from parity.model import Comparison, FieldDiff, FileStats, ParityError, RunResult

# Fact 8: FUNCTION CURRENT-DATE moved into YYYY-MM-DD-HH.MM.SS.cc0000 (26 bytes).
TIMESTAMP = re.compile(rb"(\d{4}-\d\d-\d\d-\d\d\.\d\d\.\d\d\.)\d\d0000")


def _text(b: bytes) -> str:
    return b.decode("latin-1")


def _records(data: bytes, length: int) -> list[bytes]:
    """Fixed-length records; a short tail counts as a (short, so differing) record."""
    return [data[i : i + length] for i in range(0, len(data), length)]


def _fields(program: str, file: str) -> list | None:
    try:
        return layout.record_layout(program, file)
    except ParityError:  # ponytail: no usable layout -> byte ranges only
        return None


def _valid_timestamp(b: bytes) -> bool:
    m = TIMESTAMP.fullmatch(b)
    if not m:
        return False
    try:
        datetime.strptime(m.group(1).decode(), "%Y-%m-%d-%H.%M.%S.")
    except ValueError:
        return False
    return True


def _record_diffs(
    file: str, index: int, cob: bytes, jav: bytes, masks: list, fields: list | None
) -> list[FieldDiff]:
    masked = {i for a, b, _ in masks for i in range(a, b)}
    bad = {
        i
        for i in range(max(len(cob), len(jav)))
        if i not in masked and cob[i : i + 1] != jav[i : i + 1]
    }
    for a, b, _ in masks:  # masked, but the Java timestamps must still be well formed ...
        stamps = [(a + m.start(), a + m.end()) for m in TIMESTAMP.finditer(cob[a:b])]
        for lo, hi in stamps:
            if not _valid_timestamp(jav[lo:hi]):
                bad.update(range(lo, hi))
        # ... and equal where COBOL's are (one clock reading, moved to both fields)
        for (lo1, hi1), (lo2, hi2) in pairwise(stamps):
            if cob[lo1:hi1] == cob[lo2:hi2] and jav[lo1:hi1] != jav[lo2:hi2]:
                bad.update(range(lo2, hi2))
    out = []
    for f in fields or []:
        span = set(range(f.offset, f.offset + f.length))
        if span & bad:
            out.append(
                FieldDiff(
                    file,
                    index,
                    f.name,
                    f.offset,
                    f.length,
                    _text(cob[f.offset : f.offset + f.length]),
                    _text(jav[f.offset : f.offset + f.length]),
                )
            )
            bad -= span
    runs: list[list[int]] = []  # bytes no field covers: contiguous [start, end) runs
    for i in sorted(bad):
        if runs and runs[-1][1] == i:
            runs[-1][1] = i + 1
        else:
            runs.append([i, i + 1])
    for lo, hi in runs:
        out.append(
            FieldDiff(
                file,
                index,
                f"bytes {lo}-{hi - 1}",
                lo,
                hi - lo,
                _text(cob[lo:hi]),
                _text(jav[lo:hi]),
            )
        )
    return sorted(out, key=lambda d: d.offset)


def _lines(data: bytes) -> list[bytes]:
    """DISPLAY lines with their newline; a last line without one is kept as is."""
    parts = data.split(b"\n")
    return [p + b"\n" for p in parts[:-1]] + ([parts[-1]] if parts[-1] else [])


def _stdout_diffs(cob: bytes, jav: bytes) -> list[FieldDiff]:
    a, b = _lines(cob), _lines(jav)
    out = []
    for i in range(max(len(a), len(b))):
        x = a[i] if i < len(a) else b""  # a missing line compares as empty
        y = b[i] if i < len(b) else b""
        if x != y:
            x, y = x.removesuffix(b"\n"), y.removesuffix(b"\n")
            out.append(
                FieldDiff("stdout", i, "stdout line", 0, max(len(x), len(y)), _text(x), _text(y))
            )
    return out


def compare(program: str, cobol_run: RunResult, java_run: RunResult) -> Comparison:
    """Field-level comparison of every output file, stdout and the exit code."""
    spec = paths.load_spec(program)
    impl = java_run.side.removeprefix("java:")
    cmp = Comparison(spec["program"], cobol_run.dataset, impl)
    cmp.rc_cobol, cmp.rc_java = cobol_run.rc, java_run.rc
    # transaction-type outputs first: their first difference is usually the most telling
    outputs = sorted(
        (f for f in spec["files"] if "output" in f), key=lambda f: f["role"] != "output"
    )
    for f in outputs:
        name = f["name"]
        cob = _records(cobol_run.outputs[name].read_bytes(), f["length"])
        jav = _records(java_run.outputs[name].read_bytes(), f["length"])
        masks = f.get("mask", [])
        fields = _fields(program, name)
        equal = 0
        for i, (c, j) in enumerate(zip(cob, jav, strict=False)):
            diffs = _record_diffs(name, i, c, j, masks, fields)
            cmp.diffs += diffs
            equal += not diffs
        cmp.files[name] = FileStats(len(cob), len(jav), equal)
    cob_out, jav_out = cobol_run.stdout.read_bytes(), java_run.stdout.read_bytes()
    cmp.stdout_equal = cob_out == jav_out
    cmp.diffs += _stdout_diffs(cob_out, jav_out)
    return cmp


def is_abend(program: str, dataset: str) -> bool:
    """Datasets tagged abend-* deliberately abend; they stay out of match statistics (§4)."""
    meta = paths.dataset_dir(program, dataset) / "meta.json"
    tags = json.loads(meta.read_text()).get("tags", []) if meta.is_file() else []
    return any(t.startswith("abend") for t in tags)


def dataset_names(program: str, datasets: list[str] | None = None) -> list[str]:
    """The datasets to run, non-abend ones first."""
    names = paths.datasets(program)
    if not names:
        raise ParityError(f"no datasets for {program}: run `parity gen {program}` first")
    if datasets:
        unknown = sorted(set(datasets) - set(names))
        if unknown:
            raise ParityError(f"unknown dataset(s): {', '.join(unknown)}")
        names = [n for n in names if n in datasets]
    return sorted(names, key=lambda n: is_abend(program, n))


def verify(
    program: str, impl: str = "reference", datasets: list[str] | None = None
) -> list[Comparison]:
    """Run COBOL and Java (`impl`, already compiled unless reference) on every dataset.

    The library entry point (package F's repair loop); `parity verify` runs the same steps."""
    names = dataset_names(program, datasets)
    cobol.build(program)
    javarun.build()
    return [compare(program, run_cobol(program, n), javarun.run(program, n, impl)) for n in names]


def run_cobol(program: str, dataset: str) -> RunResult:
    """cobol.run, guarded: the run must leave the dataset's files unchanged."""
    before = javarun.dataset_digest(program, dataset)
    result = cobol.run(program, dataset)
    javarun.check_unchanged(program, dataset, before, "the COBOL run")
    return result
