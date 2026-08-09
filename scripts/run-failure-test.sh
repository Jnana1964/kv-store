#!/usr/bin/env bash
# End-to-end failure injection test:
#   1. bring up the 5-node cluster
#   2. run a k6 load test against it while all 5 nodes are healthy   -> results/before.json
#   3. docker stop one node mid-cluster, run the same load test      -> results/during.json
#   4. bring the node back, wait for it to rejoin, run it again      -> results/after.json
#   5. print a before/during/after comparison table
#
# This is the actual proof for the "cluster tolerates one node down"
# claim -- run it and put the resulting table in the README/resume, don't
# just assert the number.
set -euo pipefail
cd "$(dirname "$0")/.."

PHASE_DURATION=${PHASE_DURATION:-30s}
VUS=${VUS:-20}
KILL_NODE=${KILL_NODE:-kv-node3}
mkdir -p results

echo "=== Building and starting 5-node cluster ==="
docker compose up -d --build

./scripts/wait-healthy.sh 120

echo ""
echo "=== Phase 1/3: baseline load (all 5 nodes healthy) ==="
DURATION=$PHASE_DURATION VUS=$VUS k6 run --summary-export=results/before.json k6/load-test.js

echo ""
echo "=== Killing ${KILL_NODE} to simulate a node failure ==="
docker stop "$KILL_NODE"
sleep 3

echo ""
echo "=== Phase 2/3: load with ${KILL_NODE} down ==="
DURATION=$PHASE_DURATION VUS=$VUS k6 run --summary-export=results/during.json k6/load-test.js

echo ""
echo "=== Restarting ${KILL_NODE} ==="
docker start "$KILL_NODE"
./scripts/wait-healthy.sh 60
sleep 3

echo ""
echo "=== Phase 3/3: load after recovery ==="
DURATION=$PHASE_DURATION VUS=$VUS k6 run --summary-export=results/after.json k6/load-test.js

echo ""
echo "=== Summary ==="
python3 scripts/summarize.py results/before.json results/during.json results/after.json | tee results/summary.txt

echo ""
echo "Full k6 summaries are in results/before.json, results/during.json, results/after.json"
