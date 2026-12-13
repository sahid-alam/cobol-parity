#!/usr/bin/env bash
# Regenerate the golden files from GnuCOBOL, the oracle (cobc -x -std=ibm).
# Commit the results; the JUnit probe tests replay them against the Java runtime.
#   cases.txt          seeded arithmetic cases (generated here, input to arith.cbl)
#   arith.golden       arith.cbl output
#   misc.golden        misc.cbl output (DISPLAY, MOVE, STRING)
#   files.golden       files.cbl output on lineseq.txt + indexed.txt
#   lineseq-bad.golden LINE SEQUENTIAL statuses for inputs the Java reader must reject
set -euo pipefail
cd "$(dirname "$0")"

python3 - > cases.txt <<'PY'
import random
from fractions import Fraction

rng = random.Random(20261213)
LIMITS = {"A": 11, "B": 6, "C": 5, "T": 12}  # total digits of each operand
rows = []


def rnd(name, nonzero=False):
    while True:
        digits = rng.randint(1, LIMITS[name])
        value = rng.randint(0, 10**digits - 1) * rng.choice((1, -1))
        if value or not nonzero:
            return value


def add(op, a=None, b=None, c=None, t=None):
    a = rnd("A") if a is None else a
    b = rnd("B", nonzero=op in ("D4", "D5")) if b is None else b
    c = rnd("C", nonzero=True) if c is None else c
    t = rnd("T") if t is None else t
    rows.append((op, a, b, c, t))


for op in ("D1", "D2", "D3", "D4", "D5", "D6", "M1", "S1", "AD", "SB"):
    for _ in range(60 if op == "D1" else 50):
        add(op)
for c in (3, 7, 9, 11, 13, 1200, -1200, 1, -1, 99999):  # repeating quotients
    for op in ("D2", "D3", "D6"):
        add(op, c=c)
for b in (300, -300, 700, 1100, 1300):  # B = 3.00, 7.00, ...: repeating A/B
    add("D4", b=b)
    add("D5", b=b)

# D1 is CBACT04C's (TRAN-CAT-BAL * DIS-INT-RATE) / 1200: pick cases whose
# third and later decimals sit at a truncation or rounding boundary.
found = 0
while found < 150:
    a, b = rnd("A"), rnd("B")
    cents = abs(Fraction(a * b, 1200 * 100))
    frac = cents - (cents.numerator // cents.denominator)
    if frac == Fraction(1, 2) or Fraction(49, 100) <= frac <= Fraction(51, 100) or frac >= Fraction(99, 100) or 0 < frac <= Fraction(1, 100):
        add("D1", a=a, b=b)
        found += 1

# Hand-picked edges: overflow, negative zero, tiny negatives, maxima.
add("M1", a=-100000, b=100)  # -1000.00: high-order truncation to zero in S9(3)V9
add("M1", a=-100000000000 + 1, b=999999)
add("M1", a=19999999, b=50)  # 99999.995: ROUNDED overflows S9(5)V99
add("D6", a=-1, c=1200)  # -0.0000083 truncates to zero
add("D6", a=-1, c=2)  # -0.005 rounds away from zero
add("D6", a=1, c=2)
add("D6", a=0, c=7)
add("D1", a=99999999999, b=999999)
add("D1", a=-99999999999, b=-999999)
add("D1", a=0, b=1234)
add("AD", a=99999999999, t=999999999999)  # ADD into S9(10)V99 with overflow
add("AD", a=-99999999999, t=-999999999999)
add("AD", a=1, t=999999999999)
add("SB", a=1, t=-999999999999)
add("S1", a=0, t=0)


def zoned(value, width):
    text = str(abs(value)).zfill(width)
    return text[:-1] + chr(ord(text[-1]) + 0x40) if value < 0 else text


for i, (op, a, b, c, t) in enumerate(rows, 1):
    print(f"{i:04d}{op}{zoned(a, 11)}{zoned(b, 6)}{zoned(c, 5)}{zoned(t, 12)}")
PY

printf 'ABC\nexact10chr\n\nCRLF\r\ntab\there\nhigh\351\177\033\014\nlast' > lineseq.txt
printf 'K005AAAdata1\nK001BBBdata2\nK003AAAdata3\nk002CCCdata4\nK\35101AAAdata5\nK004AAAdata6\nK001ZZZdupk1\nK002BBBdata8\n' > indexed.txt
printf 'TOOLONGLINE12345\n' > bad-long.txt
printf 'exact10chr' > bad-exact-no-newline.txt
printf 'a\rb\n' > bad-cr.txt
printf 'a\001b\n' > bad-ctrl.txt

build=$(mktemp -d)
trap 'rm -rf "$build"' EXIT
for p in arith misc files; do
  # files.cbl holds a raw 0xE9 byte; silence the C compiler's encoding warning
  cobc -x -std=ibm -A -Wno-invalid-source-encoding -o "$build/$p" "$p.cbl"
done

CASES=cases.txt "$build/arith" > arith.golden
"$build/misc" > misc.golden
LSFILE=lineseq.txt IXIN=indexed.txt IXFILE="$build/ix.dat" IXUFILE="$build/ixu.dat" "$build/files" > files.golden
: > lineseq-bad.golden
for f in bad-long.txt bad-exact-no-newline.txt bad-cr.txt bad-ctrl.txt; do
  rm -f "$build"/ix.dat* "$build"/ixu.dat*
  LSFILE="$f" IXIN=indexed.txt IXFILE="$build/ix.dat" IXUFILE="$build/ixu.dat" "$build/files" | grep '^LS' | sed "s|^|$f |" >> lineseq-bad.golden
done
echo "golden files regenerated: $(wc -l < arith.golden) arithmetic cases"
