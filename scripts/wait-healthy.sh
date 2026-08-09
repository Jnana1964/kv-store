#!/usr/bin/env bash
# Polls every node's /internal/health until all respond, or times out.
set -euo pipefail

PORTS=(8081 8082 8083 8084 8085)
TIMEOUT_SECONDS=${1:-90}
elapsed=0

echo "Waiting for all 5 nodes to report healthy (timeout ${TIMEOUT_SECONDS}s)..."
while true; do
    all_up=true
    for port in "${PORTS[@]}"; do
        if ! curl -sf "http://localhost:${port}/internal/health" > /dev/null 2>&1; then
            all_up=false
            break
        fi
    done

    if [ "$all_up" = true ]; then
        echo "All nodes healthy."
        exit 0
    fi

    if [ "$elapsed" -ge "$TIMEOUT_SECONDS" ]; then
        echo "Timed out waiting for cluster to become healthy." >&2
        exit 1
    fi

    sleep 2
    elapsed=$((elapsed + 2))
done
