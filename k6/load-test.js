// Mixed PUT/GET load test against the kv-store cluster.
//
// Requests are spread round-robin across every node listed in TARGETS, which
// exercises the "any node can coordinate for any key" property directly --
// none of these nodes necessarily own the keys being hit.
//
// Usage:
//   k6 run k6/load-test.js
//   k6 run --summary-export=results/before.json k6/load-test.js
//   TARGETS="http://localhost:8081,http://localhost:8082" k6 run k6/load-test.js
//
// Env vars:
//   TARGETS   comma-separated base URLs (default: 5 local nodes on 8081-8085)
//   VUS       virtual users (default 20)
//   DURATION  test duration, e.g. "30s" (default "30s")
//   KEYSPACE  number of distinct keys used, to create read/write overlap (default 500)
//   WRITE_PCT integer 0-100, percent of requests that are writes (default 30)

import http from "k6/http";
import { check, sleep } from "k6";
import { Rate, Trend, Counter } from "k6/metrics";
http.setResponseCallback(http.expectedStatuses(200, 404));
const TARGETS = (__ENV.TARGETS || "http://localhost:8081,http://localhost:8082,http://localhost:8083,http://localhost:8084,http://localhost:8085")
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean);

const KEYSPACE = parseInt(__ENV.KEYSPACE || "500", 10);
const WRITE_PCT = parseInt(__ENV.WRITE_PCT || "30", 10);

export const options = {
    vus: parseInt(__ENV.VUS || "20", 10),
    duration: __ENV.DURATION || "30s",
    thresholds: {
        // These are intentionally loose defaults for a laptop-scale demo;
        // tighten them once you've established a real baseline.
        http_req_failed: ["rate<0.05"],
        http_req_duration: ["p(95)<1000"],
    },
};

const errorRate = new Rate("kv_errors");
const writeLatency = new Trend("kv_write_duration_ms");
const readLatency = new Trend("kv_read_duration_ms");
const writesOk = new Counter("kv_writes_ok");
const readsOk = new Counter("kv_reads_ok");
const readsNotFound = new Counter("kv_reads_not_found");
const quorumFailures = new Counter("kv_quorum_failures");

function target() {
    return TARGETS[Math.floor(Math.random() * TARGETS.length)];
}

function randomKey() {
    return "loadtest-key-" + Math.floor(Math.random() * KEYSPACE);
}

export default function () {
    const base = target();
    const key = randomKey();
    const isWrite = Math.random() * 100 < WRITE_PCT;

    if (isWrite) {
        const payload = JSON.stringify({ value: `val-${__VU}-${__ITER}-${Date.now()}` });
        const res = http.put(`${base}/kv/${key}`, payload, {
            headers: { "Content-Type": "application/json" },
            tags: { op: "write" },
        });
        writeLatency.add(res.timings.duration);

        const ok = check(res, { "write status is 200": (r) => r.status === 200 });
        errorRate.add(!ok);
        if (ok) {
            writesOk.add(1);
        } else if (res.status === 503) {
            quorumFailures.add(1);
        }
    } else {
        const res = http.get(`${base}/kv/${key}`, { tags: { op: "read" } });
        readLatency.add(res.timings.duration);

        const ok = check(res, {
            "read status is 200 or 404": (r) => r.status === 200 || r.status === 404,
        });
        errorRate.add(!ok);
        if (res.status === 200) {
            readsOk.add(1);
        } else if (res.status === 404) {
            readsNotFound.add(1);
        } else if (res.status === 503) {
            quorumFailures.add(1);
        }
    }

    sleep(0.05);
}
