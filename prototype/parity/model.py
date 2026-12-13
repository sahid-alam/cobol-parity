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
    diffs: list[FieldDiff] = field(default_factory=list)

    @property
    def ok(self) -> bool:
        return (
            self.stdout_equal
            and not self.diffs
            and all(
                s.records_cobol == s.records_java == s.records_equal for s in self.files.values()
            )
        )
