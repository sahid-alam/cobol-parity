#!/usr/bin/env bash
# Short README hero: the proof (24/24 equivalent), then a planted one-cent bug caught.
# Shows the plain command; output is trimmed to fit a small terminal.
cd /Users/sahidalam/Developer/hackathon/codered26/prototype
export PATH="$PWD/.venv/bin:$PATH" FORCE_COLOR=1 COLUMNS=92
say() { printf '\033[1;36m# %s\033[0m\n' "$1"; sleep 1.2; }
run() { printf '\033[1;32m$\033[0m '; for ((i=0;i<${#1};i++)); do printf '%s' "${1:i:1}"; sleep 0.02; done; echo; eval "$2"; sleep 4; }
clear
say "COBOL vs the AI's Java on 24 datasets, every byte compared"
run "parity verify CBACT04C --impl translated" "parity verify CBACT04C --impl translated 2>&1 | tail -12"
clear
say "Planted bug: Java rounds 19.536 up instead of truncating like COBOL"
run "parity verify CBACT04C --impl fault-F1 --dataset edge" \
    "parity verify CBACT04C --impl fault-F1 --dataset edge > /tmp/f1.txt 2>&1; sed -n '/edge · /,/-333324999/p' /tmp/f1.txt | head -11; grep -B1 -A2 'NOT EQUIVALENT' /tmp/f1.txt"
