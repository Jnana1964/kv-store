#!/usr/bin/env python3
"""
Prints a before/during/after comparison table from k6 --summary-export JSON
files, so the failure-injection test produces an actual numbers table
instead of a hand-wavy claim.

Usage: python3 summarize.py results/before.json results/during.json results/after.json
"""
import json
import sys


def load(path):
    with open(path) as f:
        return json.load(f)


def metric(summary, name, field, default="-"):
    """
    k6's --summary-export JSON layout has drifted across versions: some put
    fields flat on the metric object, others nest them under "values". Rate
    metrics have also been seen under both "rate" and "value". Check every
    combination before giving up, and as a last resort derive a rate from
    raw pass/fail counts if they're present.
    """
    m = summary.get("metrics", {}).get(name)
    if not m:
        return default

    candidates = [m, m.get("values", {})]
    field_names = [field]
    if field == "rate":
        field_names += ["value"]

    for container in candidates:
        for fname in field_names:
            val = container.get(fname)
            if val is not None:
                return f"{val:.2f}" if isinstance(val, float) else str(val)

    if field == "rate":
        for container in candidates:
            passes = container.get("passes")
            fails = container.get("fails")
            if passes is not None and fails is not None and (passes + fails) > 0:
                return f"{fails / (passes + fails):.4f}"

    return default


def row(label, summaries):
    cells = [label]
    for s in summaries:
        reqs = metric(s, "http_reqs", "count")
        rate = metric(s, "http_reqs", "rate")
        cells.append(f"{reqs} ({rate}/s)")
    return cells


def build_table(labels, summaries):
    rows = []
    rows.append(("Total requests", [metric(s, "http_reqs", "count") for s in summaries]))
    rows.append(("Throughput (req/s)", [metric(s, "http_reqs", "rate") for s in summaries]))
    rows.append(("Error rate (http_req_failed)", [metric(s, "http_req_failed", "rate") for s in summaries]))
    rows.append(("Quorum failures (kv_quorum_failures)", [metric(s, "kv_quorum_failures", "count", "0") for s in summaries]))
    rows.append(("p95 latency (ms)", [metric(s, "http_req_duration", "p(95)") for s in summaries]))
    rows.append(("p99 latency (ms)", [metric(s, "http_req_duration", "p(99)") for s in summaries]))
    rows.append(("avg latency (ms)", [metric(s, "http_req_duration", "avg") for s in summaries]))
    rows.append(("Writes OK (kv_writes_ok)", [metric(s, "kv_writes_ok", "count", "0") for s in summaries]))
    rows.append(("Reads OK (kv_reads_ok)", [metric(s, "kv_reads_ok", "count", "0") for s in summaries]))
    return rows


def print_markdown_table(labels, rows):
    header = "| Metric | " + " | ".join(labels) + " |"
    sep = "|---" * (len(labels) + 1) + "|"
    print(header)
    print(sep)
    for name, values in rows:
        print(f"| {name} | " + " | ".join(values) + " |")


def main():
    if len(sys.argv) != 4:
        print("Usage: summarize.py before.json during.json after.json", file=sys.stderr)
        sys.exit(1)

    labels = ["Before (5/5 up)", "During (4/5 up)", "After recovery (5/5 up)"]
    summaries = [load(p) for p in sys.argv[1:4]]
    rows = build_table(labels, summaries)
    print_markdown_table(labels, rows)


if __name__ == "__main__":
    main()