#!/usr/bin/env bash
# Scripted terminal demo: types each command, then runs it.
cd /Users/sahidalam/Developer/hackathon/codered26/prototype
export PATH="$PWD/.venv/bin:$PATH" COLUMNS=110 PARITY_C2J_JAR="$C2J_JAR"
say() { printf '\n\033[1;36m# %s\033[0m\n' "$1"; sleep 2.5; }
run() { printf '\033[1;32m$\033[0m '; for ((i=0;i<${#1};i++)); do printf '%s' "${1:i:1}"; sleep 0.03; done; echo; sleep 0.5; eval "$1"; sleep 7; }
clear
say "parity: COBOL to Java, with proof that the Java behaves the same"
run "parity --help"
say "1. Read the COBOL: files, record layouts, 11 business rules"
run "parity parse CBACT04C"
say "2. AI translation (replayed from the verified cache, made with a cold prompt)"
run "parity translate CBACT04C"
say "3. Run COBOL (GnuCOBOL) and the AI's Java on 24 datasets, compare every byte"
run "parity verify CBACT04C --impl translated"
say "4. Does the checker catch a one-cent mistake? Planted bug F1: rounds instead of truncating"
run "parity verify CBACT04C --impl fault-F1 --dataset edge"
say "5. All 12 planted bugs: each one must be caught"
run "parity faults CBACT04C"
say "6. A whole-repo converter (c2j) compiled all 44 CardDemo programs. Does compiling mean correct?"
run "parity verify CBACT04C --impl c2j --dataset edge edge-single seed-001"
say "7. Final evidence report"
run "parity report CBACT04C"
say "Compiles is not correct. parity proves it, byte for byte."
sleep 3
