#!/usr/bin/env bash
# Run the arithmetic probe on real IBM z/OS (IBM Z Xplore) and compare with GnuCOBOL.
# Needs a working Zowe profile. Usage: ./run.sh Z12345   (your Z user ID)
set -euo pipefail
cd "$(dirname "$0")"
U=${1:?usage: run.sh <Z user id>}
zowe files create pds "$U.PARITY.CBL" --record-length 80 >/dev/null 2>&1 || true
zowe files create ps "$U.PARITY.CASES" --record-length 40 --record-format FB >/dev/null 2>&1 || true
zowe files upload ftds ARITH.cbl "$U.PARITY.CBL(ARITH)"
zowe files upload ftds cases-zos.txt "$U.PARITY.CASES"
zowe jobs submit local-file ARITH.jcl --wait-for-output --rff jobid --rft string > jobid.txt
JOB=$(cat jobid.txt); echo "job $JOB done"
zowe jobs view all-spool-content "$JOB" > spool.txt
grep -E '^ ?[0-9]{4} ' spool.txt | sed 's/^ //' > zos-output.txt || true
python3 compare.py zos-output.txt
