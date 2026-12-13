"""Static analysis of a COBOL program -> parse.json (CONTRACTS.md section 8, package C).

Deterministic, no AI: `cobc -E` expands copybooks and handles the fixed format, then this
module tokenizes the result (keeping original line numbers), parses FILE-CONTROL, the DATA
DIVISION and a statement tree of the PROCEDURE DIVISION, and derives business rules from the
tree's structure.
"""

from __future__ import annotations

import json
import re
from dataclasses import dataclass, field
from decimal import Decimal, InvalidOperation
from pathlib import Path

from parity.layout import (
    DEFAULT_FLAGS,
    DataItem,
    Token,
    ancestors,
    describe,
    is_literal,
    layout_problems,
    parse_data,
    parse_pic,
    preprocess,
    sentences,
    tokenize,
)
from parity.model import ParityError
from parity.paths import load_spec, program_dir, resolve

# --------------------------------------------------------------------------- vocabulary

VERBS = {
    "ACCEPT", "ADD", "ALTER", "CALL", "CANCEL", "CLOSE", "COMPUTE", "CONTINUE", "DELETE",
    "DISPLAY", "DIVIDE", "ENTRY", "EVALUATE", "EXEC", "EXIT", "GO", "GOBACK", "IF",
    "INITIALIZE", "INSPECT", "MERGE", "MOVE", "MULTIPLY", "OPEN", "PERFORM", "READ",
    "RELEASE", "RETURN", "REWRITE", "SEARCH", "SET", "SORT", "START", "STOP", "STRING",
    "SUBTRACT", "UNSTRING", "WRITE",
}  # fmt: skip
END_WORDS = {
    "END-IF", "END-PERFORM", "END-EVALUATE", "END-READ", "END-WRITE", "END-REWRITE",
    "END-DELETE", "END-START", "END-RETURN", "END-COMPUTE", "END-ADD", "END-SUBTRACT",
    "END-MULTIPLY", "END-DIVIDE", "END-STRING", "END-UNSTRING", "END-CALL", "END-SEARCH",
    "END-ACCEPT", "END-DISPLAY",
}  # fmt: skip
SCOPE_WORDS = END_WORDS | {"ELSE", "WHEN"}
ARITH = {"COMPUTE", "ADD", "SUBTRACT", "MULTIPLY", "DIVIDE"}
# Statements that cannot transfer control elsewhere (inline PERFORM only).
_PLAIN = ARITH | {"MOVE", "DISPLAY", "CONTINUE", "INITIALIZE", "SET", "STRING", "UNSTRING"}
_PLAIN |= {"INSPECT", "ACCEPT", "IF", "EVALUATE", "READ", "WRITE", "REWRITE", "DELETE"}
_PLAIN |= {"START", "OPEN", "CLOSE", "PERFORM"}
PHRASE_VERBS = ARITH | {"READ", "WRITE", "REWRITE", "DELETE", "START", "RETURN", "STRING"}
PHRASE_VERBS |= {"UNSTRING", "CALL", "SEARCH"}
# Conditional phrases (longest first) -> canonical label.
PHRASES = [
    (("NOT", "ON", "SIZE", "ERROR"), "NOT ON SIZE ERROR"),
    (("NOT", "SIZE", "ERROR"), "NOT ON SIZE ERROR"),
    (("ON", "SIZE", "ERROR"), "ON SIZE ERROR"),
    (("SIZE", "ERROR"), "ON SIZE ERROR"),
    (("NOT", "INVALID", "KEY"), "NOT INVALID KEY"),
    (("NOT", "INVALID"), "NOT INVALID KEY"),
    (("INVALID", "KEY"), "INVALID KEY"),
    (("INVALID",), "INVALID KEY"),
    (("NOT", "AT", "END"), "NOT AT END"),
    (("NOT", "END"), "NOT AT END"),
    (("AT", "END"), "AT END"),
    (("END",), "AT END"),
    (("NOT", "ON", "OVERFLOW"), "NOT ON OVERFLOW"),
    (("NOT", "OVERFLOW"), "NOT ON OVERFLOW"),
    (("ON", "OVERFLOW"), "ON OVERFLOW"),
    (("OVERFLOW",), "ON OVERFLOW"),
    (("NOT", "ON", "EXCEPTION"), "NOT ON EXCEPTION"),
    (("NOT", "EXCEPTION"), "NOT ON EXCEPTION"),
    (("ON", "EXCEPTION"), "ON EXCEPTION"),
    (("EXCEPTION",), "ON EXCEPTION"),
    (("AT", "END-OF-PAGE"), "AT END-OF-PAGE"),
    (("AT", "EOP"), "AT END-OF-PAGE"),
    (("END-OF-PAGE",), "AT END-OF-PAGE"),
    (("EOP",), "AT END-OF-PAGE"),
]
FIGURATIVE = {"SPACE": "", "SPACES": "", "ZERO": "0", "ZEROS": "0", "ZEROES": "0"}
OPEN_MODES = {"INPUT", "OUTPUT", "I-O", "EXTEND"}

# --------------------------------------------------------------------------- statement tree


@dataclass(eq=False)
class Stmt:
    verb: str
    tok: Token  # first token (line numbers)
    words: list[Token]  # header tokens, verb included
    blocks: list[tuple[str, Token | None, list[Stmt]]] = field(default_factory=list)
    parent: Stmt | None = None
    para: str = ""

    @property
    def text(self) -> str:
        return join_words(self.words)

    def block(self, label: str) -> list[Stmt]:
        return next((b for lab, _, b in self.blocks if lab == label), [])

    def walk(self):
        yield self
        for _, _, b in self.blocks:
            for s in b:
                yield from s.walk()

    def ancestors(self):
        a = self.parent
        while a is not None:
            yield a
            a = a.parent


def join_words(words: list[Token] | list[str]) -> str:
    out = ""
    for w in words:
        t = w.text if isinstance(w, Token) else w
        if out and not out.endswith("(") and not t.startswith(")"):
            out += " "
        out += t
    return out


def walk_all(stmts: list[Stmt]):
    for s in stmts:
        yield from s.walk()


class _StmtParser:
    def __init__(self, toks: list[Token], notes: list[str]):
        self.t, self.i, self.notes = toks, 0, notes

    def peek(self, k: int = 0) -> Token | None:
        j = self.i + k
        return self.t[j] if j < len(self.t) else None

    def _u(self, k: int = 0) -> str:
        t = self.peek(k)
        return t.u if t is not None else ""

    def at_verb(self) -> bool:
        u = self._u()
        return u in VERBS or (u == "NEXT" and self._u(1) == "SENTENCE")

    def phrase(self) -> tuple[int, str] | None:
        for words, label in PHRASES:
            if all(self._u(k) == w for k, w in enumerate(words)):
                return len(words), label
        return None

    def at_stop(self) -> bool:
        t = self.peek()
        return t is None or t.text == "." or t.u in SCOPE_WORDS or self.phrase() is not None

    def collect(self, phrases: bool = False, stop: set[str] = frozenset()) -> list[Token]:
        """Header/condition words up to the next verb, scope word, period or phrase."""
        out: list[Token] = []
        while (t := self.peek()) is not None and t.text != ".":
            if t.u in SCOPE_WORDS or t.u in stop or self.at_verb():
                break
            if phrases and self.phrase() is not None:
                break
            out.append(t)
            self.i += 1
        return out

    def block(self) -> list[Stmt]:
        out: list[Stmt] = []
        while not self.at_stop():
            out.append(self.statement())
        return out

    def paragraph(self) -> list[Stmt]:
        out: list[Stmt] = []
        while (t := self.peek()) is not None:
            if t.text == ".":
                self.i += 1
                continue
            out.extend(self.block())
            t = self.peek()
            if t is not None and t.text != ".":  # stray scope word or phrase
                self.notes.append(f"line {t.src_line}: unexpected {t.text!r}, skipped")
                self.i += 1
                junk = self.collect()
                out.append(Stmt("?", t, [t, *junk]))
        return out

    def statement(self) -> Stmt:
        tok = self.peek()
        assert tok is not None
        v = tok.u
        if not self.at_verb():
            self.i += 1
            words = [tok, *self.collect()]
            self.notes.append(f"line {tok.src_line}: unrecognised statement {join_words(words)!r}")
            return Stmt("?", tok, words)
        self.i += 1
        if v == "NEXT":
            self.i += 1
            return Stmt("NEXT SENTENCE", tok, [tok, self.t[self.i - 1]])
        if v == "IF":
            return self._if(tok)
        if v == "EVALUATE":
            s = Stmt(v, tok, [tok, *self.collect(stop={"WHEN"})])
            self._whens(s, "END-EVALUATE")
            return s
        if v == "PERFORM":
            return self._perform(tok)
        if v == "EXEC":
            words = [tok]
            while (t := self.peek()) is not None and t.u != "END-EXEC":
                words.append(t)
                self.i += 1
            self.i += 1
            return Stmt(v, tok, words)
        # Phrase words are reserved, so any statement ends there (the enclosing
        # READ/ADD/... picks the phrase up: `AT END MOVE 'Y' TO F NOT AT END ...`).
        s = Stmt(v, tok, [tok, *self.collect(phrases=True)])
        if v in PHRASE_VERBS:
            while (ph := self.phrase()) is not None:
                ptok = self.peek()
                self.i += ph[0]
                s.blocks.append((ph[1], ptok, self.block()))
            if v == "SEARCH":
                self._whens(s, "END-SEARCH")
            elif self._u() == f"END-{v}":
                self.i += 1
        return s

    def _if(self, tok: Token) -> Stmt:
        s = Stmt("IF", tok, [tok, *self.collect(stop={"THEN"})])
        if self._u() == "THEN":
            self.i += 1
        s.blocks.append(("THEN", None, self.block()))
        if self._u() == "ELSE":
            etok = self.peek()
            self.i += 1
            s.blocks.append(("ELSE", etok, self.block()))
        if self._u() == "END-IF":
            self.i += 1
        return s

    def _whens(self, s: Stmt, end: str) -> None:
        while self._u() == "WHEN":
            wtok = self.peek()
            labels = []
            while self._u() == "WHEN":
                self.i += 1
                labels.append(join_words(self.collect(stop={"WHEN"})))
            s.blocks.append(("WHEN " + " | ".join(labels), wtok, self.block()))
        if self._u() == end:
            self.i += 1

    def _perform(self, tok: Token) -> Stmt:
        nxt, nxt2 = self._u(), self._u(1)
        inline = nxt in ("UNTIL", "VARYING", "WITH", "TEST", "FOREVER") or nxt2 == "TIMES"
        inline = inline or nxt in VERBS or nxt in ("END-PERFORM", ".", "")
        s = Stmt("PERFORM", tok, [tok, *self.collect()])
        if inline:
            s.blocks.append(("BODY", None, self.block()))
            if self._u() == "END-PERFORM":
                self.i += 1
        return s


def perform_targets(s: Stmt) -> list[str]:
    """Paragraph names an out-of-line PERFORM / GO TO names (THRU ranges give both ends)."""
    if s.verb == "PERFORM" and not s.blocks and len(s.words) > 1:
        out = [s.words[1].u]
        for k, w in enumerate(s.words[:-1]):
            if w.u in ("THRU", "THROUGH"):
                out.append(s.words[k + 1].u)
        return out
    return []


# --------------------------------------------------------------------------- conditions


def norm_value(text: str) -> str:
    """Comparable form of a literal: quotes stripped and trailing blanks ignored, numbers
    normalised, SPACES/ZEROS mapped to their character."""
    u = text.upper()
    if u in FIGURATIVE:
        return FIGURATIVE[u]
    if text[:1] in "'\"":
        return text[1:-1].replace(text[0] * 2, text[0]).rstrip()
    try:
        return str(Decimal(text).normalize())
    except InvalidOperation:
        return u


def _cond_words(words: list[Token]) -> list[str]:
    """Condition words with relational operators split off (`NOT=` -> `NOT`, `=`)."""
    out: list[str] = []
    for w in words:
        if w.is_literal:
            out.append(w.text)
            continue
        for part in re.split(r"(NOT=|>=|<=|=|<|>)", w.u):
            out += ["NOT", "="] if part == "NOT=" else [part] if part else []
    return out


@dataclass
class SimpleCond:
    subject: str
    negated: bool
    values: list[str]  # normalised literals, or [other data name] when `ref`
    ref: bool = False  # compared with a data name instead of literals
    raw: list[str] = field(default_factory=list)  # the literals as written

    def holds(self, value: str) -> bool:
        return (value in self.values) != self.negated


class Program:
    """Symbol table plus statement trees for one program."""

    def __init__(self, roots: list[DataItem]):
        self.roots = roots
        self.items: dict[str, list[DataItem]] = {}
        self.cond88: dict[str, tuple[DataItem, list[str]]] = {}
        for r in roots:
            for it in r.walk():
                self.items.setdefault(it.name, []).append(it)
                for name, vals in it.conditions:
                    self.cond88[name] = (it, vals)

    def item(self, name: str) -> DataItem | None:
        lst = self.items.get(name.upper())
        return lst[0] if lst else None

    def names_in(self, words: list[Token]) -> list[str]:
        out = []
        for w in words:
            if w.is_literal:
                continue
            for part in re.findall(r"[A-Z0-9][A-Z0-9-]*", w.u):
                if (part in self.items or part in self.cond88) and part not in out:
                    out.append(part)
        return out

    def simple_cond(self, words: list[Token]) -> SimpleCond | None:
        """`X [IS] [NOT] = v [OR v...]`, `X NOT = Y`, or an 88 condition name `[NOT] C`."""
        w = _cond_words(words)
        neg = False
        if w and w[0] == "NOT":
            neg, w = True, w[1:]
        if len(w) == 1 and w[0] in self.cond88:
            parent, vals = self.cond88[w[0]]
            if not vals or any(v.upper() in ("THRU", "THROUGH") for v in vals):
                return None  # value ranges are not modelled
            return SimpleCond(parent.name, neg, [norm_value(v) for v in vals], raw=list(vals))
        if neg or len(w) < 3 or w[0] not in self.items:
            return None
        subj, rest = w[0], w[1:]
        if rest[0] == "IS":
            rest = rest[1:]
        if rest[:1] == ["NOT"]:
            neg, rest = True, rest[1:]
        if rest[:1] == ["="]:
            rest = rest[1:]
        elif rest[:1] in (["EQUAL"], ["EQUALS"]):
            rest = rest[2:] if rest[1:2] == ["TO"] else rest[1:]
        else:
            return None
        vals = rest[0::2]
        if not vals or any(sep != "OR" for sep in rest[1::2]):
            return None
        if neg and len(vals) > 1:
            return None  # `X NOT = 'A' OR 'B'` means NOT= A OR NOT= B: always true
        if len(vals) == 1 and vals[0] in self.items:
            return SimpleCond(subj, neg, vals, ref=True)
        if not all(is_literal(v) or v in FIGURATIVE for v in vals):
            return None
        return SimpleCond(subj, neg, [norm_value(v) for v in vals], raw=vals)

    def negated_or(self, words: list[Token]) -> str | None:
        """`X NOT = 'A' OR 'B'` expands to `X NOT = 'A' OR X NOT = 'B'`: always true."""
        w = [x for x in _cond_words(words) if x != "IS"]
        vals, seps = w[3::2], w[4::2]
        if len(w) < 6 or w[0] not in self.items or w[1:3] != ["NOT", "="]:
            return None
        if len(w) % 2 or any(s != "OR" for s in seps) or not all(map(is_literal, vals)):
            return None
        if len({norm_value(v) for v in vals}) < 2:
            return None
        return " OR ".join(f"{w[0]} NOT = {v}" for v in vals)


# --------------------------------------------------------------------------- parse


def parse(program: str) -> dict:
    """Parse the program named by `programs/<PROGRAM>.json`; writes out/<P>/parse.json."""
    spec = load_spec(program)
    result = parse_source(
        resolve(spec["source"]),
        resolve(spec["copybooks"]),
        tuple(spec.get("cobc_flags", DEFAULT_FLAGS)),
    )
    result["source"] = spec["source"]
    out = program_dir(program) / "parse.json"
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(result, indent=2) + "\n")
    return result


def parse_source(
    source: Path, copybooks: Path | None = None, flags: tuple[str, ...] = DEFAULT_FLAGS
) -> dict:
    """Generic entry point: any COBOL source that compiles under cobc."""
    source = Path(source)
    lines = preprocess(source, copybooks, flags, syntax_check=True)
    toks = tokenize(lines)
    notes: list[str] = []

    div = {}
    for k in range(len(toks) - 1):
        if toks[k + 1].u == "DIVISION" and toks[k].u in ("IDENTIFICATION", "ID"):
            div["ID"] = k
        elif toks[k + 1].u == "DIVISION":
            div.setdefault(toks[k].u, k)
    if "PROCEDURE" not in div or "DATA" not in div:
        raise ParityError(f"{source.name}: no DATA/PROCEDURE DIVISION found")
    env = toks[div.get("ENVIRONMENT", div["DATA"]) : div["DATA"]]
    roots, fds = parse_data(toks[div["DATA"] + 2 : div["PROCEDURE"]])
    prog = Program(roots)

    pids = [toks[k + 2].text for k in range(len(toks) - 2) if toks[k].u == "PROGRAM-ID"]
    if len(pids) > 1:
        raise ParityError(f"{source.name}: nested programs ({', '.join(pids)}) are not supported")
    pid = pids[0] if pids else ""
    proc = toks[div["PROCEDURE"] :]
    head_end = next(k for k, t in enumerate(proc) if t.text == ".")
    proc_line = proc[0].src_line
    body = proc[head_end + 1 :]

    paragraphs = _split_paragraphs(body, proc_line)
    names = {p["name"] for p in paragraphs}
    trees: dict[str, list[Stmt]] = {}
    for p in paragraphs:
        stmts = _StmtParser(p.pop("tokens"), notes).paragraph()
        for s in walk_all(stmts):
            s.para = p["name"]
            for _, _, b in s.blocks:
                for c in b:
                    c.parent = s
        trees[p["name"]] = stmts
        p["performs"] = _uniq(t for s in walk_all(stmts) for t in perform_targets(s))
        p["statements"] = _flatten(stmts, source)
        for t in p["performs"]:
            if t not in names:
                notes.append(f"{p['name']}: PERFORM target {t} is not a paragraph of this program")

    for s in (s for stmts in trees.values() for s in walk_all(stmts)):
        w = [t.u for t in s.words]
        where = f"line {s.tok.src_line}"
        if s.verb == "CALL":
            notes.append(f"{where}: {s.text} calls an external program; it is not analysed")
        if "CURRENT-DATE" in w or (s.verb == "ACCEPT" and {"DATE", "TIME", "DAY"} & set(w)):
            notes.append(f"{where}: {s.text} reads the clock (output not reproducible)")
        if s.verb == "GO":
            notes.append(f"{where}: {s.text} is not part of call_graph (only PERFORM is)")
    files = _files(env, fds, roots, trees, notes)
    words = {t.u for t in body}
    unstructured = sorted(words & {"SECTION", "THRU", "THROUGH", "GO", "ALTER", "DECLARATIVES"})
    an = _Analysis(prog, files, trees, notes, unstructured)
    rules, skipped = an.rules()
    out = {
        "program": pid.upper() or source.stem.upper(),
        "source": str(source),
        "lines": len(source.read_text(errors="replace").splitlines()),
        "files": files,
        "records": _records(roots, notes),
        "paragraphs": paragraphs,
        "call_graph": [[p["name"], t] for p in paragraphs for t in p["performs"]],
        "rules": rules,
        "rules_skipped": skipped,
        "assumptions": _uniq(notes),
    }
    return out


def _uniq(items) -> list:
    return list(dict.fromkeys(items))


def _split_paragraphs(body: list[Token], proc_line: int) -> list[dict]:
    """Paragraph/section headers are area-A sentences `NAME.` or `NAME SECTION.`. Without
    cobc's area-A markers, any sentence-initial non-verb word followed by them counts."""
    marked = any(t.area_a for t in body)
    heads = []
    for k, t in enumerate(body):
        header_like = t.area_a if marked else (t.u not in VERBS and not t.is_literal)
        if not header_like or (k and body[k - 1].text != "."):
            continue
        nxt = body[k + 1].text.upper() if k + 1 < len(body) else ""
        nxt2 = body[k + 2].text if k + 2 < len(body) else ""
        if nxt == ".":
            heads.append((k, 2))
        elif nxt == "SECTION" and nxt2 == ".":
            heads.append((k, 3))
    paras = []
    first = heads[0][0] if heads else len(body)
    if first > 0 and any(t.text != "." for t in body[:first]):
        paras.append({"name": "MAIN", "line": proc_line, "tokens": body[:first]})
    for n, (k, width) in enumerate(heads):
        end = heads[n + 1][0] if n + 1 < len(heads) else len(body)
        t = body[k]
        paras.append({"name": t.u, "line": t.src_line, "tokens": body[k + width : end]})
    return paras


def _flatten(stmts: list[Stmt], source: Path, depth: int = 0) -> list[dict]:
    out = []
    for s in stmts:
        out.append(_stmt_json(s.verb, s.tok, s.text, depth, source))
        for label, tok, b in s.blocks:
            if tok is not None:  # ELSE / WHEN / conditional phrase markers
                marker = "WHEN" if label.startswith("WHEN") else label
                out.append(_stmt_json(marker, tok, label, depth, source))
            out.extend(_flatten(b, source, depth + 1))
    return out


def _stmt_json(verb: str, tok: Token, text: str, depth: int, source: Path) -> dict:
    d = {"verb": verb, "line": tok.src_line, "text": text, "depth": depth}
    if Path(tok.file).resolve() != source.resolve():
        d["copybook"] = Path(tok.file).name
        d["copybook_line"] = tok.line
    return d


def _records(roots: list[DataItem], notes: list[str]) -> dict[str, list[dict]]:
    out: dict[str, list[dict]] = {}
    for r in roots:
        if r.section not in ("FILE", "WORKING-STORAGE", "LOCAL-STORAGE", "LINKAGE"):
            continue
        key = r.name
        if key in out or key == "FILLER":
            key = f"{r.name}@{r.src_line}"
        fields = []
        problems = [f"{it.name}: {p}" for it in r.walk() for p in layout_problems(it)]
        if problems:
            notes.append(f"{key}: offsets unknown ({'; '.join(problems)})")
        for it in r.walk():
            notes.extend(f"{key}.{it.name}: {n}" for n in it.notes)
            if not it.elementary and it.conditions:
                notes.append(f"{key}.{it.name}: 88-levels on a group item are not listed")
            if it.elementary:
                d = describe(it)
                d["offset"] -= r.offset
                if problems:  # keep the field list, drop numbers that may be wrong
                    del d["offset"], d["length"]
                    d["offset_unknown"] = True
                fields.append(d)
        out[key] = fields
    return out


def _select(sent: list[Token]) -> dict:
    """One FILE-CONTROL SELECT entry."""
    w = [t.u for t in sent]
    k = 2 if w[1:2] == ["OPTIONAL"] else 1
    f = {"select": w[k], "assign": None, "organization": "SEQUENTIAL", "access": "SEQUENTIAL"}
    f |= {"record_key": None, "alternate_keys": [], "status": None}

    def value(j: int) -> int:
        while j < len(w) - 1 and w[j] in ("IS", "TO", "MODE", "ARE", "RECORD", "KEY"):
            j += 1
        return j

    i = k + 1
    while i < len(w):
        x = w[i]
        if x in ("ASSIGN", "ORGANIZATION", "ACCESS", "ALTERNATE", "STATUS") or (
            x == "RECORD" and w[i + 1 : i + 2] in (["KEY"], ["IS"])
        ):
            j = value(i + 1)
            if x == "ASSIGN":
                f["assign"] = sent[j].text.strip("'\"")
            elif x == "ORGANIZATION":
                f["organization"] = "LINE SEQUENTIAL" if w[j] == "LINE" else w[j]
                j += 1 if w[j] == "LINE" else 0
            elif x == "ACCESS":
                f["access"] = w[j]
            elif x == "ALTERNATE":
                f["alternate_keys"].append(w[j])
            elif x == "STATUS":
                f["status"] = w[j]
            else:
                f["record_key"] = w[j]
            i = j
        elif x in ("INDEXED", "RELATIVE"):  # "ORGANIZATION IS" is optional
            f["organization"] = x
        i += 1
    f |= {"fd_record": None, "length": None, "open_mode": None}
    return f


def _files(env, fds, roots, trees, notes) -> list[dict]:
    files = []
    for sent in sentences(env):
        if sent[0].u != "SELECT" or len(sent) < 2:
            continue
        f = _select(sent)
        fd = fds.get(f["select"])
        if fd and fd["records"]:
            recs = [r for r in roots if r.fd == f["select"] and r.level == 1]
            f["fd_record"] = fd["records"][0]
            f["length"] = max(r.length for r in recs)
            rc = fd["record_contains"]
            if rc and rc != f["length"]:
                notes.append(
                    f"{f['select']}: RECORD CONTAINS {rc} but FD record is {f['length']} bytes"
                )
        else:
            notes.append(f"{f['select']}: no FD record found")
        files.append(f)
    modes: dict[str, list[str]] = {}
    for stmts in trees.values():
        for s in walk_all(stmts):
            if s.verb != "OPEN":
                continue
            mode = None
            for t in s.words[1:]:
                if t.u in OPEN_MODES:
                    mode = t.u
                elif mode and t.u not in ("WITH", "NO", "REWIND", "REVERSED", "LOCK"):
                    modes.setdefault(t.u, [])
                    if mode not in modes[t.u]:
                        modes[t.u].append(mode)
    for f in files:
        m = modes.get(f["select"])
        if m:
            f["open_mode"] = "/".join(m)
            if len(m) > 1:
                notes.append(f"{f['select']} is opened in more than one mode: {f['open_mode']}")
        else:
            notes.append(f"{f['select']} is never opened")
    return files


# --------------------------------------------------------------------------- rules


def _pic_text(it: DataItem | None) -> str:
    if it is None:
        return "unknown target"
    return f"{it.name} PIC {it.pic}" if it.pic else f"{it.name} (group)"


class _Analysis:
    def __init__(self, prog, files, trees: dict[str, list[Stmt]], notes, unstructured=()):
        self.p, self.files, self.trees, self.notes = prog, files, trees, notes
        self.unstructured = list(unstructured)  # SECTION/THRU/GO/ALTER/DECLARATIVES used
        self.order = list(trees)
        self.stmts = [s for name in self.order for s in walk_all(trees[name])]
        self.file_by_record: dict[str, dict] = {}
        self.status_vars: dict[str, dict] = {}
        for f in files:
            if f["fd_record"]:
                for r in prog.items.get(f["fd_record"].upper(), []):
                    self.file_by_record[r.name] = f
            st = prog.item(f["status"]) if f["status"] else None
            if st is not None:
                for it in st.walk():
                    self.status_vars[it.name] = f
                    for c, _ in it.conditions:
                        self.status_vars[c] = f
        # Record roots tied to files (FD records and READ INTO / WRITE FROM records) plus
        # LINKAGE: the fields that carry business data.
        biz_roots = {r for r in prog.roots if r.fd or r.section == "LINKAGE"}
        for s in self.stmts:
            if s.verb in ("READ", "WRITE", "REWRITE", "RETURN", "RELEASE"):
                for k, w in enumerate(s.words[:-1]):
                    if w.u in ("INTO", "FROM"):
                        it = prog.item(s.words[k + 1].u)
                        if it is not None:
                            biz_roots.add(_root(it))
                            if s.verb in ("WRITE", "REWRITE"):
                                fr = self.file_by_record.get(s.words[1].u)
                                if fr:
                                    self.file_by_record.setdefault(_root(it).name, fr)
        self.business: set[str] = set()
        for r in biz_roots:
            for it in r.walk():
                self.business.add(it.name)
                self.business.update(c for c, _ in it.conditions)
        for name in list(self.status_vars):  # FD status fields are never business data
            self.business.discard(name)
        # Status copies (MOVE <status> TO IO-STATUS) are status variables too.
        for s in self.stmts:
            if s.verb == "MOVE" and len(s.words) >= 4 and s.words[1].u in self.status_vars:
                f = self.status_vars[s.words[1].u]
                for name in self.p.names_in(s.words[3:]):
                    it = self.p.item(name)
                    for x in it.walk() if it else []:
                        self.status_vars.setdefault(x.name, f)
        # Working fields that exchange values with business fields (WS-MONTHLY-INT feeds
        # TRAN-AMT) are business-related; pure flags and counters are not.
        self.related = set(self.business)
        changed = True
        while changed:
            changed = False
            for s in self.stmts:
                if s.verb in ARITH or s.verb == "MOVE":
                    names = set(self.p.names_in(s.words[1:]))
                    new = names - self.related - set(self.status_vars)
                    if new and names & self.related:
                        self.related |= new
                        changed = True
        self.performers: dict[str, list[Stmt]] = {}
        for s in self.stmts:
            for t in perform_targets(s):
                self.performers.setdefault(t, []).append(s)
        self.abend = {n for n in self.order if self._is_abend(n)}
        first = trees[self.order[0]] if self.order else []
        # Paragraphs can also be reached by falling out of the first one.
        self.falls_through = not first or first[-1].verb not in ("STOP", "GOBACK")
        self._biz_cache: dict[str, bool] = {}

    # ---- classification helpers

    def _item(self, name: str, s: Stmt) -> DataItem | None:
        """Resolve a data name used in a rule; ambiguous names are noted, not guessed."""
        defs = self.p.items.get(name.upper(), [])
        if len(defs) > 1:
            self.notes.append(
                f"line {s.tok.src_line}: {name} has {len(defs)} definitions (OF/IN qualifiers "
                f"are not resolved); the one at line {defs[0].src_line} was used"
            )
        return defs[0] if defs else None

    def _is_abend(self, para: str) -> bool:
        stmts = list(walk_all(self.trees[para]))
        ends = any(s.verb in ("CALL", "STOP") for s in stmts)
        return para != "MAIN" and ends and not any(self._direct_biz(s) for s in stmts)

    def _direct_biz(self, s: Stmt) -> bool:
        if s.verb in ARITH:
            return not self._is_counter(s)
        if s.verb in ("WRITE", "REWRITE", "DELETE"):
            return True
        if s.verb == "STRING":
            return self._string_target(s) in self.business
        return False

    def para_biz(self, para: str, seen: frozenset = frozenset()) -> bool:
        if para in self._biz_cache:
            return self._biz_cache[para]
        if para not in self.trees or para in seen:
            return False
        res = any(self.stmt_biz(s, seen | {para}) for s in self.trees[para])
        self._biz_cache[para] = res
        return res

    def stmt_biz(self, s: Stmt, seen: frozenset = frozenset()) -> bool:
        return any(
            self._direct_biz(x) or any(self.para_biz(t, seen) for t in perform_targets(x))
            for x in s.walk()
        )

    def _is_counter(self, s: Stmt) -> bool:
        """`ADD 1 TO X` on a WORKING-STORAGE number that is not file data, and arithmetic
        on flags/status codes only."""
        w = s.words
        if s.verb in ("ADD", "SUBTRACT") and len(w) == 4 and w[1].text.isdigit():
            it = self.p.item(w[3].u)
            if (
                it is not None
                and _root(it).section in ("WORKING-STORAGE", "LOCAL-STORAGE")
                and it.name not in self.business
                and it.pic
                and set(it.pic.upper()) <= set("S9V()0123456789")
            ):
                return True
        return not set(self.p.names_in(w[1:])) & self.related

    def _string_target(self, s: Stmt) -> str | None:
        for k, w in enumerate(s.words[:-1]):
            if w.u == "INTO":
                return s.words[k + 1].u
        return None

    def _affected(self, var: str) -> set[str]:
        """Names whose change can change `var`: itself, its parent groups, its 88-levels."""
        it = self.p.item(var)
        names = {a.name for a in ancestors(it)} if it else {var}
        return names | {c for c, (parent, _) in self.p.cond88.items() if parent.name == var}

    def _writes(self, x: Stmt, affected: set[str]) -> bool:
        """Conservative: a statement naming `affected` may change it, except conditions,
        DISPLAY, PERFORM and the sending side of a MOVE."""
        w = [t.u for t in x.words]
        if x.verb == "PERFORM" and ("VARYING" in w or "AFTER" in w):
            return bool(set(self.p.names_in(x.words[1:])) & affected)  # the loop counters
        if x.verb in ("IF", "EVALUATE", "DISPLAY", "PERFORM", "GO"):
            return False
        names = x.words[w.index("TO") + 1 :] if x.verb == "MOVE" and "TO" in w else x.words[1:]
        return bool(set(self.p.names_in(names)) & affected)

    def _modifies(self, stmts: list[Stmt], var: str, seen: frozenset = frozenset()) -> bool:
        """Can any of `stmts` (or a paragraph they perform) change `var`?"""
        affected = self._affected(var)
        for x in walk_all(stmts):
            if self._writes(x, affected):
                return True
            for t in perform_targets(x):
                if (
                    t in self.trees
                    and t not in seen
                    and self._modifies(self.trees[t], var, seen | {t})
                ):
                    return True
        return False

    def fits(self, it: DataItem, lit: str) -> bool:
        """Does storing literal `lit` in `it` keep it exactly (no truncation or conversion)?"""
        try:
            pic = parse_pic(it.pic) if it.pic else None
        except ParityError:
            return False
        if pic is None or it.usage != "DISPLAY":
            return False
        u = lit.upper()
        if pic.category == "alpha":
            if u in ("SPACE", "SPACES"):
                return True
            q = lit[:1]
            return q in "'\"" and len(lit[1:-1].replace(q * 2, q)) <= pic.size
        if pic.category != "numeric":
            return False
        if u in ("ZERO", "ZEROS", "ZEROES"):
            return True
        if lit[:1] in "'\"" or not is_literal(lit):
            return False
        try:
            d = Decimal(lit)
        except InvalidOperation:
            return False
        if d < 0 and not pic.signed:
            return False
        return abs(d) < 10**pic.int_digits and d == d.quantize(Decimal(1).scaleb(-pic.scale))

    def domain(self, var: str) -> set[str] | None:
        """Every value `var` can hold, or None when that cannot be shown: it must have one
        VALUE literal that fits its PIC, live in WORKING-STORAGE without REDEFINES, RENAMES,
        EXTERNAL/GLOBAL or a group VALUE, and only ever receive fitting literals."""
        it = self.p.item(var)
        if it is None or not it.elementary or len(self.p.items[var]) > 1 or it.aliased:
            return None
        root = _root(it)
        if root.fd or root.section not in ("WORKING-STORAGE", "LOCAL-STORAGE"):
            return None  # changed by READ / by the caller without being named
        chain = list(ancestors(it))
        if any(a.external for a in chain) or any(a.values for a in chain[1:]):
            return None
        overlaid = {a.name for a in chain}
        if any(a.redefines for a in chain) or any(
            x.redefines in overlaid for r in self.p.roots for x in r.walk()
        ):
            return None  # REDEFINES: other names share the storage
        if len(it.values) != 1 or not self.fits(it, it.values[0]):
            return None  # no VALUE (initial content depends on cobc flags), ALL, ...
        vals = {norm_value(it.values[0])}
        affected = self._affected(var)
        conds = {c: v for c, (parent, v) in self.p.cond88.items() if parent.name == var}
        for x in self.stmts:
            if not self._writes(x, affected):
                continue
            w = [t.u for t in x.words]
            src = x.words[1 : w.index("TO")] if x.verb == "MOVE" and "TO" in w else []
            dst = set(self.p.names_in(x.words[w.index("TO") + 1 :])) if src else set()
            literal = len(src) == 1 and (src[0].is_literal or src[0].u in FIGURATIVE)
            if literal and var in dst and not (dst & affected) - {var}:
                if not self.fits(it, src[0].text):
                    return None
                vals.add(norm_value(src[0].text))
                continue
            if x.verb == "SET" and w[-2:] == ["TO", "TRUE"]:
                hit = set(self.p.names_in(x.words[1:-2]))
                if hit and hit <= set(conds) and all(conds[c] for c in hit):
                    firsts = [conds[c][0] for c in hit]
                    if all(self.fits(it, v) for v in firsts):
                        vals.update(norm_value(v) for v in firsts)
                        continue
            return None
        return vals

    # ---- rule extraction

    def rules(self) -> tuple[list[dict], dict]:
        found: list[tuple[int, int, dict]] = []
        skipped = {"status_checks": 0, "flag_conditions": 0, "counters": 0}
        breaks: dict[int, str] = {}  # id(stmt) -> break key, for the quirk text

        def add(kind: str, s: Stmt | Token, summary: str, semantics: str, text: str = "") -> dict:
            tok = s.tok if isinstance(s, Stmt) else s
            para = s.para if isinstance(s, Stmt) else ""
            r = {"id": "", "kind": kind, "paragraph": para, "line": tok.src_line}
            r |= {"text": text or (s.text if isinstance(s, Stmt) else tok.text)}
            r |= {"summary": summary, "semantics": semantics}
            found.append((tok.src_line, len(found), r))
            return r

        for s in self.stmts:
            if s.verb in ("IF", "EVALUATE"):
                self._condition_rule(s, add, skipped, breaks)
            elif s.verb in ARITH:
                if self._is_counter(s):
                    skipped["counters"] += 1
                else:
                    add("compute", s, *self._compute(s))
            elif s.verb == "STRING" and self._string_target(s) in self.business:
                add("compute", s, *self._string(s))
            elif s.verb in ("WRITE", "REWRITE", "DELETE"):
                add("io", s, *self._io(s))
            for label, ptok, b in s.blocks:
                if label in ("INVALID KEY", "AT END") and b and self._fallback_body(b):
                    add(
                        "fallback",
                        ptok or s.tok,
                        f"When {s.text} fails ({label}): {self._actions(b)}",
                        f"{label} branch does business work instead of only reporting the error",
                        text=f"{s.text} {label}",
                    )["paragraph"] = s.para
        for q in self._quirks(breaks):
            add("quirk", q["tok"], q["summary"], q["semantics"], q["text"])["paragraph"] = q["para"]

        found.sort(key=lambda x: (x[0], x[1]))
        rules = []
        for n, (_, _, r) in enumerate(found, 1):
            r["id"] = f"R{n}"
            rules.append(r)
        used = {r["paragraph"] for r in rules}
        skipped["boilerplate_paragraphs"] = [p for p in self.order if p not in used]
        return rules, skipped

    def _actions(self, stmts: list[Stmt], limit: int = 6) -> str:
        parts = [s.text for s in stmts if s.verb not in ("DISPLAY", "CONTINUE")]
        more = f"; ... (+{len(parts) - limit})" if len(parts) > limit else ""
        return "; ".join(parts[:limit]) + more if parts else "nothing"

    def _work(self, para: str) -> list[Stmt]:
        """The business effects of a paragraph: arithmetic, STRINGs, record I/O and
        MOVEs into business fields (status handling left out)."""
        out = []
        for x in walk_all(self.trees.get(para, [])):
            w = [t.u for t in x.words]
            moved = x.verb == "MOVE" and "TO" in w
            if self._direct_biz(x) or (
                moved and set(self.p.names_in(x.words[w.index("TO") + 1 :])) & self.business
            ):
                out.append(x)
        return out

    def _fallback_body(self, stmts: list[Stmt]) -> bool:
        """Business work (not just reporting) and no abend on this path."""
        if any(t in self.abend for x in walk_all(stmts) for t in perform_targets(x)):
            return False
        for x in walk_all(stmts):
            if x.verb == "MOVE" and set(self.p.names_in(x.words)) & self.business:
                return True
            if x.verb in ("READ", "WRITE", "REWRITE"):
                return True
            if any(t not in self.abend and t in self.trees for t in perform_targets(x)):
                return True
        return False

    def _condition_rule(self, s: Stmt, add, skipped, breaks) -> None:
        cond_words = s.words[1:]
        names = self.p.names_in(cond_words)
        branches = [(lab, b) for lab, _, b in s.blocks]
        if any(n in self.status_vars for n in names):
            sc = self.p.simple_cond(cond_words) if s.verb == "IF" else None
            if sc and not sc.ref and not sc.negated and "00" not in sc.values:
                then = s.block("THEN")
                if then and self._fallback_body(then):
                    f = self.status_vars.get(sc.subject, {})
                    codes = "/".join(sc.values)
                    add(
                        "fallback",
                        s,
                        f"If {f.get('select', sc.subject)} returns status {codes}: "
                        f"{self._actions(then)}",
                        f"file status {codes} is handled as a business case, not an abend",
                    )
                    return
            skipped["status_checks"] += 1
            return
        sc = self.p.simple_cond(cond_words) if s.verb == "IF" else None
        if sc and sc.ref and sc.negated and self._control_break(s, sc, add, breaks):
            return
        if set(names) & self.business and any(self.stmt_biz(x) for _, b in branches for x in b):
            gated = "; ".join(
                f"{lab}: {self._actions(b)}" for lab, b in branches if b and lab != "THEN"
            )
            then = s.block("THEN")
            summary = (
                f"Only when {join_words(cond_words)}: {self._actions(then)}"
                if s.verb == "IF"
                else f"Branches on {join_words(cond_words)}"
            )
            if s.verb == "IF" and not s.block("ELSE"):
                semantics = "otherwise the gated actions are skipped"
                sc2 = self.p.simple_cond(cond_words)
                if sc2 and not sc2.ref and sc2.negated:
                    vals = " or ".join(sc2.raw)
                    semantics = f"when {sc2.subject} = {vals} these actions are skipped"
                elif expanded := self.p.negated_or(cond_words):
                    semantics = (
                        f"COBOL reads this as {expanded}, which is always true: never skipped"
                    )
            else:
                semantics = gated
            add("condition", s, summary, semantics)
            return
        skipped["flag_conditions"] += 1

    def _control_break(self, s: Stmt, sc: SimpleCond, add, breaks) -> bool:
        """`IF KEY NOT = PREV` whose branch does `MOVE KEY TO PREV` (either operand order)."""
        then = s.block("THEN")
        for key, prev in ((sc.subject, sc.values[0]), (sc.values[0], sc.subject)):
            if key not in self.business:
                continue
            moves = [
                x
                for x in walk_all(then)
                if x.verb == "MOVE"
                and len(x.words) >= 4
                and x.words[1].u == key
                and prev in self.p.names_in(x.words[3:])
            ]
            if not moves:
                continue
            breaks[id(s)] = key
            on_break = []
            for x in walk_all(then):
                for t in perform_targets(x):
                    guard = None
                    for a in x.ancestors():
                        if a is s or a.verb == "IF":
                            guard = None if a is s else a
                            break
                    on_break.append(f"{t} (only {guard.text})" if guard else t)
            resets = [
                x.text
                for x in walk_all(then)
                if x.verb == "MOVE"
                and len(x.words) >= 4
                and (x.words[1].is_literal or x.words[1].u in FIGURATIVE)
                and prev not in self.p.names_in(x.words[3:])
            ]
            sem = (
                f"previous key kept in {prev} (MOVE at line {moves[0].tok.src_line}); "
                f"on a break: {', '.join(_uniq(on_break)) or self._actions(then)}"
            )
            if resets:
                sem += f"; per-group reset: {'; '.join(resets)}"
            add(
                "control-break",
                s,
                f"Control break: when {key} differs from the previous value ({prev}), "
                "the previous group is closed and a new one starts",
                sem,
            )
            return True
        return False

    def _compute(self, s: Stmt) -> tuple[str, str]:
        w = [t.u for t in s.words]
        if s.verb == "COMPUTE":
            k = next((i for i, x in enumerate(w) if x in ("=", "EQUAL")), len(w))
            tgt_words = s.words[1:k]
            summary = f"Computes {join_words(tgt_words)} = {join_words(s.words[k + 1 :])}"
        else:
            sep = {"ADD": "TO", "SUBTRACT": "FROM", "MULTIPLY": "BY", "DIVIDE": "INTO"}[s.verb]
            if "GIVING" in w:
                tgt_words = s.words[w.index("GIVING") + 1 :]
            elif sep in w:
                tgt_words = s.words[w.index(sep) + 1 :]
            else:
                tgt_words = s.words[-1:]
            noise = {"TO", "FROM", "BY", "INTO", "GIVING", "ROUNDED", "REMAINDER"}
            rest = [t.text.lower() if t.u in noise else t.text for t in s.words[1:]]
            summary = f"{s.verb.capitalize()}s {join_words(rest)}"
            if "REMAINDER" in w:
                tgt_words = tgt_words[: [t.u for t in tgt_words].index("REMAINDER")]
        targets = []
        for k, t in enumerate(tgt_words):
            if t.u in self.p.items:
                after = [x.u for x in tgt_words[k + 1 : k + 5]]
                rounded = None  # None: not ROUNDED, "": default mode, else the MODE IS word
                if after[:1] == ["ROUNDED"]:
                    rounded = ""
                    if after[1:2] == ["MODE"]:
                        rest = after[3:] if after[2:3] == ["IS"] else after[2:]
                        rounded = rest[0] if rest else ""
                targets.append((self._item(t.u, s), rounded))
        size_err = s.block("ON SIZE ERROR")
        sem = []
        for it, rounded in targets:
            txt = _pic_text(it)
            try:
                pic = parse_pic(it.pic) if it and it.pic else None
            except ParityError:
                pic = None
            if pic is None or pic.category != "numeric":
                sem.append(f"{txt}: non-numeric or unknown target")
                continue
            if rounded is None:
                how = f"truncated toward zero to {pic.scale} decimals (no ROUNDED)"
            elif rounded:
                how = f"rounded to {pic.scale} decimals with ROUNDED MODE IS {rounded}"
            else:
                how = f"rounded half away from zero to {pic.scale} decimals (ROUNDED)"
            display = it.usage == "DISPLAY"
            if size_err:
                over = f"ON SIZE ERROR: target unchanged, then {self._actions(size_err)}"
            elif display:
                over = (
                    f"no ON SIZE ERROR: digits above {pic.int_digits} integer places are "
                    "silently dropped"
                )
            else:  # binary/packed overflow depends on cobc options (binary-truncate)
                over = f"no ON SIZE ERROR: overflow of USAGE {it.usage} is not asserted"
            sign = "; unsigned target: the sign is lost" if display and not pic.signed else ""
            sem.append(f"{txt}: {how}; {over}{sign}")
        return summary, " | ".join(sem) or "no numeric target found"

    def _string(self, s: Stmt) -> tuple[str, str]:
        w = [t.u for t in s.words]
        into = w.index("INTO")
        target = self._item(s.words[into + 1].u, s)
        parts, delims, pending = [], [], []
        k = 1
        while k < into:
            if w[k] == "DELIMITED":
                k += 2 if w[k + 1] == "BY" else 1
                d = s.words[k].text if k < into else "SIZE"
                delims += [d] * len(pending)
                parts += pending
                pending = []
            else:
                pending.append(s.words[k])
            k += 1
        parts += pending
        delims += ["SIZE"] * len(pending)
        sizes = []
        for p in parts:
            if p.is_literal and p.text[:1] in "'\"":
                sizes.append(len(p.text[1:-1].replace(p.text[0] * 2, p.text[0])))
            else:
                it = self._item(p.u, s)
                sizes.append(it.length if it else None)
        names = " + ".join(p.text for p in parts)
        summary = f"Builds {target.name if target else '?'} from {names}"
        tlen = target.length if target else None
        if all(d.upper() == "SIZE" for d in delims) and None not in sizes and tlen:
            used = min(sum(sizes), tlen)
            rest = tlen - used
            tail = (
                f"; the remaining {rest} bytes of {target.name} keep their previous content"
                if rest
                else ""
            )
            sem = f"STRING ... DELIMITED BY SIZE writes {used} of {tlen} bytes" + tail
            if sum(sizes) > tlen:
                sem += f" (source is {sum(sizes)} bytes: overflow, the excess is dropped)"
        else:
            sem = "STRING with delimiters: length depends on the data; unwritten bytes keep "
            sem += "their previous content"
        incs = [
            x.text
            for x in walk_all(self.trees[s.para])
            if x.verb in ("ADD", "SUBTRACT")
            and len(x.words) == 4
            and x.words[1].text.isdigit()
            and x.words[3].u in {p.u for p in parts}
        ]
        if incs:
            sem += f"; counter updated by {', '.join(incs)}"
        return summary, sem

    def _io(self, s: Stmt) -> tuple[str, str]:
        w = [t.u for t in s.words]
        rec = s.words[1].u if len(w) > 1 else "?"
        f = self.file_by_record.get(rec, {})
        src = s.words[w.index("FROM") + 1].u if "FROM" in w else rec
        verb = {"WRITE": "Writes", "REWRITE": "Rewrites", "DELETE": "Deletes"}[s.verb]
        where = f.get("select", rec)
        summary = f"{verb} {src} to {where}"
        src_item = self.p.item(src)
        fields = {it.name for it in src_item.walk()} if src_item else set()
        fields |= {it.name for x in self.p.items.get(rec, []) for it in x.walk()}
        sets = []
        for x in walk_all(self.trees[s.para]):
            if x.tok.src_line >= s.tok.src_line and x.tok.file == s.tok.file:
                break
            if x.verb in ARITH | {"MOVE", "STRING", "INITIALIZE"}:
                tgt = x.words[-1].u if x.verb != "COMPUTE" else x.words[1].u
                if tgt in fields:
                    sets.append(x.text)
        if s.verb == "REWRITE" and sets:
            summary = f"Updates {src} and rewrites it to {where}: " + "; ".join(sets)
            sem = f"{len(sets)} field updates applied before the REWRITE"
        elif sets:
            sem = "record built from: " + "; ".join(sets)
        else:
            sem = "record written as currently held"
        return summary, sem

    def _quirks(self, breaks: dict[int, str]) -> list[dict]:
        """Branches that can never run inside `PERFORM UNTIL flag = v` loops. Sound or
        silent: any doubt (see domain(), control transfers, unstructured code) means no claim."""
        if self.unstructured:
            if any(s.verb == "PERFORM" and s.blocks for s in self.stmts):
                self.notes.append(
                    "unreachable-branch analysis skipped: the program uses "
                    + ", ".join(self.unstructured)
                )
            return []
        out = []
        for s in self.stmts:
            if s.verb != "PERFORM" or not s.blocks:
                continue
            w = [t.u for t in s.words]
            if "UNTIL" not in w or "VARYING" in w or "AFTER" in w:
                continue
            exit_cond = self.p.simple_cond(s.words[w.index("UNTIL") + 1 :])
            if exit_cond is None or exit_cond.ref:
                continue
            var = exit_cond.subject
            dom = self.domain(var)
            it = self.p.item(var)
            if dom is None or not all(self.fits(it, v) for v in exit_cond.raw):
                self.notes.append(
                    f"line {s.tok.src_line}: the values of loop flag {var} cannot be bounded "
                    "(no or non-literal VALUE/assignments, file/LINKAGE/EXTERNAL data, "
                    "REDEFINES/RENAMES or literals that do not fit its PIC); "
                    "unreachable-branch analysis skipped"
                )
                continue
            entry = {v for v in dom if not exit_cond.holds(v)}
            body = s.block("BODY")
            for k, st in enumerate(body):
                before = list(walk_all(body[:k]))
                if any(x.verb not in _PLAIN or (x.verb == "PERFORM" and not x.blocks)
                       for x in before) or self._modifies(body[:k], var):  # fmt: skip
                    break  # control may leave, or the flag may change, before this IF
                if st.verb != "IF":
                    continue
                c = self.p.simple_cond(st.words[1:])
                if c is None or c.ref or c.subject != var:
                    continue
                if not all(self.fits(it, v) for v in c.raw):
                    continue
                for label, ptok, branch in st.blocks:
                    # THEN runs when the condition holds, ELSE when it does not.
                    if not branch or any(c.holds(v) == (label == "THEN") for v in entry):
                        continue
                    exit_text = join_words(s.words[w.index("UNTIL") + 1 :])
                    out.append(
                        self._quirk(s, st, label, ptok, branch, var, entry, breaks, exit_text)
                    )
        return out

    def _quirk(self, loop, st, label, ptok, branch, var, entry, breaks, exit_text) -> dict:
        vals = ", ".join(f"'{v}'" for v in sorted(entry))
        loop_cond = join_words(loop.words[1:])
        tok = ptok or (branch[0].tok if branch else st.tok)
        targets = _uniq(t for x in walk_all(branch) for t in perform_targets(x))
        dead_ids = {id(x) for x in walk_all(branch)}
        consequences = []
        for t in targets:
            others = [x for x in self.performers.get(t, []) if id(x) not in dead_ids]
            keys = [
                next((breaks[id(a)] for a in x.ancestors() if id(a) in breaks), None)
                for x in others
            ]
            key = keys[0] if keys and None not in keys and len(set(keys)) == 1 else None
            effects = self._work(t)
            work = self._actions(effects) if effects else ""
            if key and not self.falls_through:
                consequences.append(
                    f"{t} otherwise runs only when {key} changes (control break, line "
                    f"{others[0].tok.src_line}), so it never runs for the last {key} group: "
                    f"its work ({work}) is never done for that group"
                )
            elif others:
                lines = ", ".join(str(x.tok.src_line) for x in others)
                consequences.append(f"{t} still runs from line(s) {lines}")
            else:
                consequences.append(
                    f"{t} is not PERFORMed anywhere else" + (f" ({work})" if work else "")
                )
        what = "; ".join(x.text for x in branch)
        summary = (
            f"Unreachable {label} branch: '{what}' never executes, because the loop "
            f"exits as soon as {exit_text} and the body never sees that value"
        )
        if consequences:
            summary += ". " + consequences[0]
        sem = (
            f"PERFORM {loop_cond} tests before each pass; {var} only ever holds "
            f"{', '.join(repr(v) for v in sorted(self.domain(var) or []))}, so it is {vals} "
            f"whenever the body starts and the {label} branch of '{st.text}' (line "
            f"{st.tok.src_line}) is dead code. " + " ".join(consequences)
        )
        return {
            "tok": tok,
            "para": loop.para,
            "summary": summary,
            "semantics": sem.strip(),
            "text": f"{st.text} ... {label} {what}",
        }


def _root(it: DataItem) -> DataItem:
    while it.parent is not None:
        it = it.parent
    return it
