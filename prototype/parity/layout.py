"""COBOL source reading and record layouts (CONTRACTS.md section 6, package C).

The fixed-format details (sequence area, column-7 indicators, comment lines, continuation
lines, COPY expansion) are left to GnuCOBOL's preprocessor (`cobc -E`). This module turns its
output into tokens that remember the original file and line, parses DATA DIVISION entries
into a tree, and computes byte offsets. `parity.parse` builds on the same functions.
"""

from __future__ import annotations

import re
import shutil
import subprocess
from dataclasses import dataclass, field, replace
from functools import cache
from pathlib import Path

from parity.model import ParityError
from parity.paths import load_spec, resolve, spec_file

DEFAULT_FLAGS = ("-std=ibm",)


# --------------------------------------------------------------------------- preprocessing


@dataclass(frozen=True, slots=True)
class SrcLine:
    file: str  # path as cobc reports it
    line: int  # line number inside `file`
    src_line: int  # line in the main source (the COPY line for copybook text)
    text: str
    area_a: bool  # the line starts in area A (cobc marks it with '#area_a')


def _cobc(args: list[str]) -> subprocess.CompletedProcess:
    exe = shutil.which("cobc")
    if exe is None:
        raise ParityError("cobc (GnuCOBOL) not found on PATH")
    return subprocess.run([exe, *args], capture_output=True, text=True, check=False)


def preprocess(
    path: Path,
    copybooks: Path | None = None,
    flags: tuple[str, ...] | list[str] = DEFAULT_FLAGS,
    syntax_check: bool = False,
) -> list[SrcLine]:
    """Run `cobc -E` and map every output line back to its original file and line."""
    path = Path(path).resolve()
    if not path.exists():
        raise ParityError(f"source not found: {path}")
    inc = ["-I", str(Path(copybooks).resolve())] if copybooks else []
    if syntax_check:
        res = _cobc(["-fsyntax-only", *flags, *inc, str(path)])
        if res.returncode != 0:
            first = next((ln for ln in res.stderr.splitlines() if "error" in ln), res.stderr)
            raise ParityError(f"{path.name} does not compile under cobc: {first.strip()}")
    res = _cobc(["-E", *flags, *inc, str(path)])
    if res.returncode != 0:
        raise ParityError(f"cobc -E failed for {path.name}: {res.stderr.strip()[:300]}")
    return map_lines(res.stdout)


_LINE_DIRECTIVE = re.compile(r'#line\s+(\d+)\s+"(.*)"')


@cache
def _source_lines(path: str) -> list[str]:
    try:
        return Path(path).read_text(errors="replace").splitlines()
    except OSError:
        return []


def _copy_start(path: str, end: int) -> int:
    """Line of the COPY word for a COPY statement ending on line `end` (else `end`)."""
    lines = _source_lines(path)
    for n in range(min(end, len(lines)), max(end - 20, 0), -1):
        text = lines[n - 1]
        if text[6:7] not in ("*", "/") and re.search(r"\bCOPY\b", text, re.IGNORECASE):
            return n
    return end


def map_lines(text: str) -> list[SrcLine]:
    """`#line N "f"` sets the next line's number, `#area_a` marks the next non-blank line as
    starting in area A, every other line (blank ones too) is one source line. Copybook text
    gets the main-source line where its COPY statement starts. cobc resumes the main file
    (`#line N "main"`) at the line where the COPY statement ends; its blank padding before
    the switch is not reliable, so the start is found by looking back in the source."""
    out: list[SrcLine] = []
    main: str | None = None
    cur_file, cur_line = "", 1
    pending: list[int] = []  # indexes of copybook lines waiting for their COPY line
    area_a = False
    for raw in text.splitlines():
        if raw.startswith("#"):
            m = _LINE_DIRECTIVE.match(raw)
            if m:
                cur_line, cur_file = int(m.group(1)), m.group(2)
                main = main or cur_file
                if cur_file == main and pending:
                    start = _copy_start(main, cur_line)
                    for k in pending:
                        out[k] = replace(out[k], src_line=start)
                    pending = []
            elif raw.startswith("#area_a"):
                area_a = True
            continue
        if raw.strip():
            if cur_file != main:
                pending.append(len(out))
            out.append(SrcLine(cur_file, cur_line, cur_line, raw, area_a))
            area_a = False
        cur_line += 1
    return out


# --------------------------------------------------------------------------- tokens


@dataclass(frozen=True, slots=True)
class Token:
    text: str
    file: str
    line: int
    src_line: int
    area_a: bool = False  # first token of an area-A line

    @property
    def u(self) -> str:
        return self.text.upper()

    @property
    def is_literal(self) -> bool:
        return is_literal(self.text)


def is_literal(text: str) -> bool:
    if text[:1] in "'\"" or (len(text) > 1 and text[0] in "XxNnZzGgBb" and text[1] in "'\""):
        return True
    return bool(re.fullmatch(r"[+-]?(\d+\.?\d*|\.\d+)", text))


def tokenize(lines: list[SrcLine]) -> list[Token]:
    """Words separated by blanks; quoted literals kept whole; a period, comma or semicolon
    followed by a blank (or the line end) is a separator. Periods are kept as '.' tokens."""
    toks: list[Token] = []
    for sl in lines:
        s, i, n, first = sl.text, 0, len(sl.text), True
        while i < n:
            if s[i].isspace():
                i += 1
                continue
            j = i
            while j < n and not s[j].isspace():
                if s[j] in "'\"":  # literal (optionally prefixed, e.g. X'00')
                    q = s[j]
                    j += 1
                    while j < n:
                        if s[j] == q and j + 1 < n and s[j + 1] == q:
                            j += 2
                        elif s[j] == q:
                            break
                        else:
                            j += 1
                    j += 1
                    break
                j += 1
            word = s[i:j]
            seps = ""
            while word and word[-1] in ".,;" and (j >= n or s[j].isspace()) and len(word) > 1:
                seps = word[-1] + seps
                word = word[:-1]
            if word in (",", ";"):
                word = ""
            if word == "." or word:
                toks.append(Token(word, sl.file, sl.line, sl.src_line, sl.area_a and first))
                first = False
            for c in seps:
                if c == ".":
                    toks.append(Token(".", sl.file, sl.line, sl.src_line))
            i = j
    return toks


def sentences(toks: list[Token]) -> list[list[Token]]:
    """Split on '.' separators (the period itself is dropped)."""
    out, cur = [], []
    for t in toks:
        if t.text == ".":
            if cur:
                out.append(cur)
            cur = []
        else:
            cur.append(t)
    if cur:
        out.append(cur)
    return out


# --------------------------------------------------------------------------- PIC strings


_USAGES = {
    "DISPLAY": "DISPLAY",
    "COMP": "COMP",
    "COMPUTATIONAL": "COMP",
    "BINARY": "COMP",
    "COMP-4": "COMP",
    "COMPUTATIONAL-4": "COMP",
    "COMP-5": "COMP-5",
    "COMPUTATIONAL-5": "COMP-5",
    "COMP-3": "COMP-3",
    "COMPUTATIONAL-3": "COMP-3",
    "PACKED-DECIMAL": "COMP-3",
    "COMP-1": "COMP-1",
    "COMPUTATIONAL-1": "COMP-1",
    "COMP-2": "COMP-2",
    "COMPUTATIONAL-2": "COMP-2",
    "INDEX": "INDEX",
    "POINTER": "POINTER",
}
# Usages GnuCOBOL accepts that this module does not size (COMP-6, COMP-X, BINARY-LONG, ...).
_OTHER_USAGE = re.compile(
    r"(COMP|COMPUTATIONAL|BINARY|FLOAT|PROGRAM|FUNCTION)-[A-Z0-9-]+|NATIONAL|BIT"
)


def _usage_word(w: str) -> str | None:
    if w in _USAGES:
        return _USAGES[w]
    return w if _OTHER_USAGE.fullmatch(w) else None


@dataclass(frozen=True)
class Pic:
    category: str  # "alpha" | "numeric" | "edited"
    int_digits: int
    scale: int
    signed: bool
    size: int  # display size in characters


def expand_pic(pic: str) -> str:
    return re.sub(r"(.)\((\d+)\)", lambda m: m.group(1) * int(m.group(2)), pic.upper())


def parse_pic(pic: str) -> Pic:
    s = expand_pic(pic)
    if not s or "(" in s or ")" in s:
        raise ParityError(f"cannot parse PIC {pic!r}")
    if "N" in s:
        raise ParityError(f"PIC {pic!r}: national (N) is not supported")
    if "P" in s:
        raise ParityError(f"PIC {pic!r}: scaling position 'P' is not supported")
    if set(s) <= set("XA9") and set(s) & set("XA"):
        return Pic("alpha", 0, 0, False, len(s))
    if set(s) <= set("S9V") and "9" in s:
        whole, _, frac = s.lstrip("S").partition("V")
        return Pic("numeric", whole.count("9"), frac.count("9"), s.startswith("S"), s.count("9"))
    return Pic("edited", 0, 0, False, len(s.replace("V", "")))


_FIXED_SIZES = {"COMP-1": 4, "COMP-2": 8, "INDEX": 4, "POINTER": 8}


def storage_size(pic: Pic, usage: str, sign_separate: bool = False) -> int:
    """Bytes GnuCOBOL allocates (sizes checked against cobc in tests/test_layout.py)."""
    digits = pic.int_digits + pic.scale
    if usage == "DISPLAY":
        return pic.size + (1 if sign_separate else 0)
    if usage == "COMP-3":
        return digits // 2 + 1
    if usage == "COMP-5" and digits <= 2:
        return 1  # measured: cobc -std=ibm gives COMP-5 1-2 digits one byte
    if usage in ("COMP", "COMP-5"):
        return 2 if digits <= 4 else 4 if digits <= 9 else 8
    if usage in _FIXED_SIZES:
        return _FIXED_SIZES[usage]
    raise ParityError(f"USAGE {usage} is not supported")


# --------------------------------------------------------------------------- data entries


@dataclass(eq=False)
class DataItem:
    level: int
    name: str
    file: str
    line: int
    src_line: int
    pic: str | None = None
    usage: str = "DISPLAY"
    usage_explicit: bool = False
    redefines: str | None = None
    occurs: int | None = None
    sign: str | None = None  # "LEADING" / "TRAILING" when a SIGN clause is present
    sign_separate: bool = False
    sync: bool = False
    external: bool = False  # EXTERNAL or GLOBAL: other programs may change it
    aliased: bool = False  # the program has a level-66 RENAMES somewhere
    values: list[str] = field(default_factory=list)
    children: list[DataItem] = field(default_factory=list)
    conditions: list[tuple[str, list[str]]] = field(default_factory=list)  # 88-levels
    parent: DataItem | None = None
    section: str = ""
    fd: str | None = None  # FD (file) name for FILE SECTION records
    offset: int = 0
    length: int = 0  # size of one occurrence
    notes: list[str] = field(default_factory=list)
    problems: list[str] = field(default_factory=list)  # why offsets may be wrong

    def walk(self):
        yield self
        for c in self.children:
            yield from c.walk()

    @property
    def elementary(self) -> bool:
        return not self.children


_DATA_KEYWORDS = {
    "PIC",
    "PICTURE",
    "USAGE",
    "VALUE",
    "VALUES",
    "REDEFINES",
    "OCCURS",
    "SIGN",
    "LEADING",
    "TRAILING",
    "SYNC",
    "SYNCHRONIZED",
    "JUST",
    "JUSTIFIED",
    "BLANK",
    "GLOBAL",
    "EXTERNAL",
    "IS",
    "RENAMES",
    *_USAGES,
}


def parse_entry(sent: list[Token], section: str = "", fd: str | None = None) -> DataItem:
    """One data description entry (a sentence starting with a level number)."""
    level = int(sent[0].text)
    rest = sent[1:]
    if rest and rest[0].u not in _DATA_KEYWORDS:
        name, rest = rest[0].text.upper(), rest[1:]
    else:
        name = "FILLER"
    it = DataItem(level, name, sent[0].file, sent[0].line, sent[0].src_line, section=section, fd=fd)
    i = 0
    while i < len(rest):
        w = rest[i].u
        nxt = rest[i + 1].u if i + 1 < len(rest) else ""
        if w in ("PIC", "PICTURE"):
            i += 2 if nxt == "IS" else 1
            it.pic = rest[i].text if i < len(rest) else None
        elif w == "USAGE":
            i += 2 if nxt == "IS" else 1
            u = _usage_word(rest[i].u) if i < len(rest) else None
            if u:
                it.usage, it.usage_explicit = u, True
        elif _usage_word(w):
            it.usage, it.usage_explicit = _usage_word(w), True
        elif w == "REDEFINES":
            i += 1
            it.redefines = rest[i].text.upper() if i < len(rest) else None
        elif w == "OCCURS":
            nums = [t.text for t in rest[i + 1 : i + 4] if t.text.isdigit()]
            it.occurs = int(nums[-1]) if nums else None  # "n TO m" -> m
            if any(t.u == "DEPENDING" for t in rest[i:]):
                it.notes.append("OCCURS DEPENDING ON: maximum size used")
        elif w in ("LEADING", "TRAILING"):  # [SIGN [IS]] LEADING|TRAILING [SEPARATE]
            it.sign = w
            it.sign_separate = nxt == "SEPARATE"
        elif w in ("SYNC", "SYNCHRONIZED"):
            it.sync = True
        elif w in ("EXTERNAL", "GLOBAL"):
            it.external = True
        elif w in ("VALUE", "VALUES"):
            i += 1
            while i < len(rest) and rest[i].u in ("IS", "ARE"):
                i += 1
            while i < len(rest) and rest[i].u not in (_DATA_KEYWORDS - {"IS"}) | {"FALSE"}:
                it.values.append(rest[i].text)
                i += 1
            continue
        i += 1
    return it


def parse_data(toks: list[Token]) -> tuple[list[DataItem], dict[str, dict]]:
    """Parse DATA DIVISION tokens into 01/77 roots (with offsets computed).

    Returns (roots, fds) where fds maps FD name -> {"records": [root names], "record_contains": n}.
    """
    roots: list[DataItem] = []
    fds: dict[str, dict] = {}
    stack: list[DataItem] = []
    section, fd = "", None
    renames = False
    for sent in sentences(toks):
        head = sent[0].u
        if len(sent) >= 2 and sent[1].u == "SECTION":
            section, fd, stack = head, None, []
            continue
        if head in ("FD", "SD") and len(sent) > 1:
            fd, stack = sent[1].u, []
            rc = next(
                (t.text for k, t in enumerate(sent) if k and sent[k - 1].u == "CONTAINS"), None
            )
            fds[fd] = {"records": [], "record_contains": int(rc) if rc and rc.isdigit() else None}
            continue
        if not head.isdigit():
            continue
        item = parse_entry(sent, section, fd)
        if item.level == 88:
            if stack:
                stack[-1].conditions.append((item.name, item.values))
            continue
        if item.level == 66:
            renames = True  # no storage of its own, but another name for existing storage
            continue
        if item.level in (1, 77) or not stack:
            stack = [item]
            roots.append(item)
            if fd and section == "FILE":
                fds[fd]["records"].append(item.name)
            continue
        while stack and stack[-1].level >= item.level:
            stack.pop()
        if not stack:  # malformed nesting: treat as a new root
            stack = [item]
            roots.append(item)
            continue
        item.parent = stack[-1]
        stack[-1].children.append(item)
        stack.append(item)
    by_name = {r.name: r for r in roots}
    for r in roots:
        _inherit_usage(r, "DISPLAY")
        _assign(r, 0)
        target = by_name.get(r.redefines or "")
        if target is not None and r.length > target.length:
            r.problems.append(f"REDEFINES {target.name} with a larger item")
        for it in r.walk():
            it.aliased = renames
            if it.sync:
                it.problems.append("SYNC alignment is not modelled")
    return roots, fds


def _inherit_usage(it: DataItem, usage: str) -> None:
    if not it.usage_explicit:
        it.usage = usage
    for c in it.children:
        _inherit_usage(c, it.usage)


def _assign(it: DataItem, offset: int) -> int:
    """Set offset/length for `it` and its subtree; returns the size of one occurrence."""
    it.offset = offset
    if it.children:
        pos = end = offset
        by_name: dict[str, DataItem] = {}
        for c in it.children:
            if c.redefines and c.redefines in by_name:
                target = by_name[c.redefines]
                size = _assign(c, target.offset)
                if size * (c.occurs or 1) > target.length * (target.occurs or 1):
                    c.problems.append(f"REDEFINES {target.name} with a larger item")
                start = target.offset
                end = max(end, start + size * (c.occurs or 1))
            else:
                size = _assign(c, pos)
                pos += size * (c.occurs or 1)
                end = max(end, pos)
            by_name[c.name] = c
        it.length = end - offset
    elif it.pic:
        try:
            it.length = storage_size(parse_pic(it.pic), it.usage, it.sign_separate)
        except ParityError as e:
            it.problems.append(f"size unknown: {e}")
            it.length = 0
    elif it.usage in _FIXED_SIZES:
        it.length = _FIXED_SIZES[it.usage]
    else:
        it.problems.append(f"no PIC and USAGE {it.usage}: size unknown")
        it.length = 0
    return it.length


_KINDS = {"COMP-3": "packed", "COMP": "binary", "COMP-5": "binary", "COMP-1": "float"}
_KINDS |= {"COMP-2": "float", "INDEX": "binary", "POINTER": "pointer"}


def describe(it: DataItem) -> dict:
    """JSON description of an elementary item (parse.json `records` entries)."""
    d: dict = {"level": it.level, "name": it.name, "pic": it.pic, "usage": it.usage}
    d |= {"offset": it.offset, "length": it.length}
    kind, int_digits, scale, signed = "alpha", 0, 0, False
    if it.pic:
        try:
            p = parse_pic(it.pic)
            int_digits, scale, signed = p.int_digits, p.scale, p.signed
            kind = {"alpha": "alpha", "numeric": "zoned", "edited": "edited"}[p.category]
        except ParityError:
            kind = "unknown"
    kind = _KINDS.get(it.usage, kind if it.usage == "DISPLAY" else "unknown")
    d |= {"kind": kind, "int_digits": int_digits, "scale": scale, "signed": signed}
    occurs = 1
    a: DataItem | None = it
    while a is not None:
        occurs *= a.occurs or 1
        a = a.parent
    if occurs > 1:
        d["occurs"] = occurs
    redef = next((a.redefines for a in ancestors(it) if a.redefines), None)
    if redef:
        d["redefines"] = redef
    if it.values:
        d["value"] = " ".join(it.values)
    if it.conditions:
        d["conditions"] = [{"name": n, "values": v} for n, v in it.conditions]
    return d


def ancestors(it: DataItem):
    a: DataItem | None = it
    while a is not None:
        yield a
        a = a.parent


# --------------------------------------------------------------------------- record_layout


@dataclass(frozen=True)
class Field:
    name: str
    offset: int
    length: int
    kind: str  # "alpha" | "zoned"
    int_digits: int
    scale: int
    signed: bool
    level: int
    pic: str


def find_copybook(directory: Path, name: str) -> Path:
    """Case-insensitive copybook lookup (CardDemo mixes .cpy and .CPY)."""
    wanted = {name.upper(), *(f"{name}.{ext}".upper() for ext in ("CPY", "COB", "CBL"))}
    if directory.is_dir():
        for p in sorted(directory.iterdir()):
            if p.name.upper() in wanted:
                return p
    raise ParityError(f"copybook {name} not found in {directory}")


def layout_problems(it: DataItem) -> list[str]:
    """Why this item's bytes cannot be laid out or decoded (sizes are still measured)."""
    sign = ["SIGN clause: sign position is not modelled"] if it.sign else []
    return it.problems + sign


def strict_fields(root: DataItem) -> list[Field]:
    """Elementary DISPLAY fields of a record, contiguous from offset 0, or ParityError."""
    out: list[Field] = []
    for it in root.walk():
        what = f"{root.name}: {it.name}"
        if problems := layout_problems(it):
            raise ParityError(f"{what}: {problems[0]}")
        if it.redefines or it.occurs:
            raise ParityError(f"{what}: REDEFINES/OCCURS not supported in record layouts")
        if it.usage != "DISPLAY":
            raise ParityError(f"{what}: USAGE {it.usage} not supported in record layouts")
        if not it.elementary:
            continue
        if not it.pic:
            raise ParityError(f"{what}: elementary item without PIC")
        p = parse_pic(it.pic)
        if p.category == "edited":
            raise ParityError(f"{what}: edited PIC {it.pic} not supported in record layouts")
        kind = "zoned" if p.category == "numeric" else "alpha"
        out.append(
            Field(
                it.name,
                it.offset - root.offset,
                it.length,
                kind,
                p.int_digits,
                p.scale,
                p.signed,
                it.level,
                it.pic,
            )
        )
    pos = 0
    for f in out:
        if f.offset != pos:
            raise ParityError(f"{root.name}: gap or overlap at {f.name} (offset {f.offset})")
        pos += f.length
    return out


@cache
def _layout(program: str, file: str) -> tuple[Field, ...]:
    spec = load_spec(program)
    sf = spec_file(program, file)
    cpy = find_copybook(resolve(spec["copybooks"]), sf["copybook"])
    lines = preprocess(cpy, cpy.parent, tuple(spec.get("cobc_flags", DEFAULT_FLAGS)))
    roots, _ = parse_data(tokenize(lines))
    root = next((r for r in roots if r.name == sf["record"].upper()), None)
    if root is None:
        raise ParityError(f"record {sf['record']} not found in copybook {cpy.name}")
    fields = strict_fields(root)
    total = sum(f.length for f in fields)
    if total != sf["length"] or root.length != sf["length"]:
        raise ParityError(
            f"{program}/{file}: {sf['record']} is {total} bytes, spec says {sf['length']}"
        )
    return tuple(fields)


def record_layout(program: str, file: str) -> list[Field]:
    """Elementary fields of the spec record for `file` (spec file name, e.g. "transact")."""
    return list(_layout(program.upper(), file))
