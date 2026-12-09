#!/usr/bin/env python3
"""Summarises bench/results.csv: per version, mean per ticket over all runs, and the spread between runs.

usage: analyze.py [INPUT_USD_PER_MTOK OUTPUT_USD_PER_MTOK]
"""
import csv, os, statistics as st, sys
from collections import defaultdict

here = os.path.dirname(os.path.abspath(__file__))
pin, pout = (float(sys.argv[1]), float(sys.argv[2])) if len(sys.argv) > 2 else (None, None)
runs = defaultdict(lambda: defaultdict(list))
for r in csv.DictReader(open(os.path.join(here, "results.csv"))):
    runs[r["label"]][r["run"]].append(r)


def cost(r):  # US cents per ticket
    return (int(r["input_tokens"]) * pin + int(r["output_tokens"]) * pout) / 1e6 * 100


print("%-12s %5s %8s %7s %8s %8s %7s %8s %s" % ("versão", "runs", "acerto", "chamad", "consult", "tok_in", "tok_out", "seg", "¢/ticket (min–max por rodada)" if pin else ""))
for label, by_run in runs.items():
    rows = [r for rs in by_run.values() for r in rs]
    n = len(rows)
    m = lambda k: sum(float(r[k]) for r in rows) / n
    line = "%-12s %5d %5d/%-3d %6.2f %8.2f %8.0f %7.0f %8.2f" % (label, len(by_run), sum(int(r["ok"]) for r in rows), n,
        m("model_calls"), m("lookups"), m("input_tokens"), m("output_tokens"), m("seconds"))
    if pin:
        per_run = [st.mean(cost(r) for r in rs) for rs in by_run.values()]
        line += "  %.3f (%.3f–%.3f)" % (st.mean(cost(r) for r in rows), min(per_run), max(per_run))
    print(line)
