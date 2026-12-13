"""Shared data types (CONTRACTS.md section 5). Owned by the lead."""

from __future__ import annotations

from dataclasses import dataclass, field
from pathlib import Path


class ParityError(Exception):
    """Any expected failure a command should report cleanly (bad input, build failure, ...)."""


@dataclass
class RunResult:
    program: str
    dataset: str
    side: str  # "cobol" or "java:<impl>"
    rc: int
    seconds: float
    run_dir: Path
    outputs: dict[str, Path]  # spec file name -> fixed-record output file
    stdout: Path


@dataclass
class FieldDiff:
    file: str
    record: int  # 0-based record index
    field: str
    offset: int
    length: int
    cobol: str
    java: str


@dataclass
class FileStats:
    records_cobol: int
    records_java: int
    records_equal: int


@dataclass
class Comparison:
    program: str
    dataset: str
    impl: str
    files: dict[str, FileStats] = field(default_factory=dict)
    stdout_equal: bool = True
    rc_cobol: int = 0
    rc_java: int = 0
    diffs: list[FieldDiff] = field(default_factory=list)

    @property
    def ok(self) -> bool:
        return (
            self.stdout_equal
            and self.rc_cobol == self.rc_java
            and not self.diffs
            and all(
                s.records_cobol == s.records_java == s.records_equal for s in self.files.values()
            )
        )


@dataclass
class Fault:
    """A typical AI translation mistake, planted into the reference Java to prove it is caught."""

    id: str  # "F1"
    title: str  # "ROUNDED added to the interest COMPUTE"
    category: str  # "rounding", "floating-point", "quirk-fixed", ...
    description: str = ""


@dataclass
class FaultResult:
    fault: Fault
    caught: bool
    first_diff: FieldDiff | None = None
    detail: str = ""  # e.g. "stdout differs" or "record count 5 vs 4" when there is no field diff


@dataclass
class Translation:
    source: Path  # generated Java source
    cached: bool
    seconds: float
    provider: str  # "claude", "cache"
    model: str = ""
    note: str = ""  # "live", "exact cache hit", or "fallback to last verified translation"
