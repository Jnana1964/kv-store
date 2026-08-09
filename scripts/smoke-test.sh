#!/usr/bin/env bash
# Quick manual sanity check: write on one node, read from a different node,
# confirm the value replicated. Handy after `docker compose up` before
# reaching for k6.
set -euo pipefail

WRITE_NODE=${WRITE_NODE:-http://localhost:8081}
READ_NODE=${READ_NODE:-http://localhost:8085}
KEY="smoke-$(date +%s)"
VALUE="hello-from-$(hostname)"

echo "PUT ${KEY}=${VALUE} via ${WRITE_NODE}"
curl -sf -X PUT "${WRITE_NODE}/kv/${KEY}" \
    -H "Content-Type: application/json" \
    -d "{\"value\":\"${VALUE}\"}" | python3 -m json.tool

echo ""
echo "GET ${KEY} via ${READ_NODE} (different node)"
curl -sf "${READ_NODE}/kv/${KEY}" | python3 -m json.tool

echo ""
echo "DELETE ${KEY} via ${WRITE_NODE}"
curl -sf -X DELETE "${WRITE_NODE}/kv/${KEY}" | python3 -m json.tool

echo ""
echo "GET ${KEY} via ${READ_NODE} again (expect 404 / not found)"
curl -s -o /dev/null -w "HTTP status: %{http_code}\n" "${READ_NODE}/kv/${KEY}"
