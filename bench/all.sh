#!/bin/bash
# Runs every version three times. Reads the key from the Keychain; it is never printed.
cd "$(dirname "$0")/.." || exit 1
export ANTHROPIC_API_KEY=$(security find-generic-password -s claude-token -w)
for run in 1 2 3; do
  for v in "$@"; do
    case $v in
      ritual|booster|steps|reviewer) python3 bench/run.py "so-$v" $run --jar=isolado BENCH_HABITS=$v ;;
      *) python3 bench/run.py "$v" $run ;;
    esac
  done
done
