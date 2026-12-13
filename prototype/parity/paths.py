"""Repository paths and program specs (CONTRACTS.md sections 3-4). Owned by the lead."""

from __future__ import annotations

import json
from functools import cache
from pathlib import Path

from parity.model import ParityError

PROTO = Path(__file__).resolve().parent.parent
REPO = PROTO.parent
OUT = PROTO / "out"


def resolve(rel: str) -> Path:
    """Spec paths starting with 'spike/' are repo-relative, everything else prototype-relative."""
    return (REPO if rel.startswith("spike/") else PROTO) / rel


@cache
def load_spec(program: str) -> dict:
    path = PROTO / "programs" / f"{program.upper()}.json"
    if not path.exists():
        raise ParityError(f"no program spec: {path}")
    return json.loads(path.read_text())


def spec_file(program: str, name: str) -> dict:
    for f in load_spec(program)["files"]:
        if f["name"] == name:
            return f
    raise ParityError(f"{program}: no file named {name!r} in spec")


def program_dir(program: str) -> Path:
    return OUT / program.upper()


def dataset_dir(program: str, dataset: str) -> Path:
    return program_dir(program) / "datasets" / dataset


def datasets(program: str) -> list[str]:
    root = program_dir(program) / "datasets"
    return sorted(p.name for p in root.iterdir() if p.is_dir()) if root.exists() else []


def run_dir(program: str, dataset: str, side: str) -> Path:
    return program_dir(program) / "runs" / dataset / side.replace(":", "-")
