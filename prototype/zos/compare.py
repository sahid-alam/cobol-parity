"""Compare the arithmetic probe's output on IBM z/OS with GnuCOBOL's (arith.golden).

Signed zoned fields keep the sign in the last byte. GnuCOBOL (ASCII) shows positive as a plain
digit and negative as p..y; z/OS (EBCDIC) shows positive as {,A..I and negative as },J..R.
Both are decoded to (digit, sign) before comparing, so only real value differences count.
Usage: python3 compare.py zos-output.txt
"""

import sys
from pathlib import Path

GOLDEN = Path(__file__).parent / "../java/runtime/src/test/resources/probe/arith.golden"
ZOS = str.maketrans("{ABCDEFGHI}JKLMNOPQR", "0123456789pqrstuvwxy")


def norm(line: str) -> list[str]:
    toks = line.split()
    # the operation code (index 1) and the "|" separator are text; every other token ends in
    # a zoned digit, possibly behind a one-letter size-error flag (N/Y) at its front
    return [t if i == 1 or t == "|" else t[:-1] + t[-1].translate(ZOS) for i, t in enumerate(toks)]


gnu = [norm(x) for x in GOLDEN.read_text().splitlines() if x.strip()]
zos = [norm(x) for x in Path(sys.argv[1]).read_text().splitlines() if x[:4].isdigit()]
diff = [(g, z) for g, z in zip(gnu, zos, strict=False) if g != z]
print(f"cases: GnuCOBOL {len(gnu)}, IBM z/OS {len(zos)}; identical {len(gnu) - len(diff)}")
for g, z in diff[:15]:
    print("GnuCOBOL:", " ".join(g))
    print("IBM z/OS:", " ".join(z))
sys.exit(0 if not diff and len(gnu) == len(zos) else 1)
