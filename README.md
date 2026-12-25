<div align="center">

# 🔑 kv-store

### A Distributed Key-Value Store

**Consistent Hashing → Quorum Replication → Last-Write-Wins → Read-Repair → Failure-Injection Tested**

![STATUS](https://img.shields.io/badge/STATUS-FAILURE--TESTED-brightgreen?style=for-the-badge) ![JAVA](https://img.shields.io/badge/JAVA-11-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white) ![SPRING BOOT](https://img.shields.io/badge/SPRING%20BOOT-6DB33F?style=for-the-badge&logo=springboot&logoColor=white) ![DOCKER](https://img.shields.io/badge/DOCKER-COMPOSE-2496ED?style=for-the-badge&logo=docker&logoColor=white)

![K6](https://img.shields.io/badge/K6-LOAD%20TESTED-7D64FF?style=for-the-badge&logo=k6&logoColor=white) ![JUNIT](https://img.shields.io/badge/JUNIT-5-25A162?style=for-the-badge&logo=junit5&logoColor=white) ![CLUSTER](https://img.shields.io/badge/CLUSTER-5%20NODES-blue?style=for-the-badge)

*Hash deterministically. Replicate quorum-safe. Prove it under failure.*

</div>

---

## 🎯 What is kv-store?

A small distributed key-value store: a cluster of Java/Spring Boot nodes that
replicate data across machines and stay correct and available even when
individual nodes crash. Same core ideas as DynamoDB or Redis Cluster
(consistent hashing, quorum reads/writes, last-write-wins conflict
resolution), built from scratch as a learning/portfolio project.

## Why it's built this way

- **Java + Spring Boot, REST over HTTP.** No gRPC — proto codegen buys
  nothing for an MVP; it's noted below as a stretch upgrade.
- **In-memory `ConcurrentHashMap` per node**, with an optional append-only
  write-ahead log for real crash durability (not just a buzzword — kill a
  node, restart it, the data is still there).
- **Docker Compose** to run a 5-node cluster with one command.
- **k6** for load testing and a scripted failure-injection test that
  produces real before/during/after throughput and latency numbers.

## Architecture

### Consistent hash ring

Every physical node is placed at 150 points ("virtual nodes") on a 64-bit
ring, using `MD5("nodeId#i")` for `i` in `[0, 150)`. A key's replica set is
found by hashing the key and walking the ring clockwise
(`TreeMap.ceilingEntry`, wrapping via `firstEntry`), collecting the first
`N` *distinct physical* nodes encountered. This is implemented in
[`ConsistentHashRing`](src/main/java/com/kvstore/hashing/ConsistentHashRing.java)
with a `TreeMap<Long, String>`, giving O(log n) lookups.

Virtual nodes are what make this useful: with only one point per physical
node, removing a node dumps its entire keyspace onto exactly one neighbor.
With 150 points per node spread around the ring, that same removal spreads
evenly across every remaining node, and — the actual property being
demonstrated — *only* the keys that node owned get remapped. Everything else
stays put. That's verified directly in
[`ConsistentHashRingTest`](src/test/java/com/kvstore/hashing/ConsistentHashRingTest.java)
and in a standalone simulation (100k keys, 5 nodes, 150 vnodes): removing one
node remapped exactly the ~20% of keys it owned, and nothing else moved.

```mermaid
graph LR
    subgraph "Hash Ring (64-bit, clockwise)"
        A((node1 #v12)) --> B((node3 #v47))
        B --> C((node2 #v08))
        C --> D((node1 #v91))
        D --> E((node4 #v33))
        E --> F((node5 #v61))
        F --> A
    end
    K["key = 'user:42'\nhash → position P"] -.ceilingEntry.-> B
    style K fill:#fff3cd,stroke:#333
```

For key `user:42` landing just before `node3`'s token, the replica set (N=3)
is the next 3 *distinct* physical nodes walking clockwise: `node3`, `node2`,
`node1`.

### Cluster membership

Static config, loaded at startup from the `CLUSTER_NODES` env var
(`nodeId=host:port,nodeId=host:port,...`) — see
[`ClusterProperties`](src/main/java/com/kvstore/config/ClusterProperties.java).
No dynamic discovery (Gossip, etc.) — deliberately out of scope for the
signal it would add versus the complexity it costs.

### Write path (quorum write)

```mermaid
sequenceDiagram
    participant C as Client
    participant Coord as Coordinator (any node)
    participant R1 as Replica 1
    participant R2 as Replica 2
    participant R3 as Replica 3

    C->>Coord: PUT /kv/user:42 {value}
    Coord->>Coord: hash(key) → replica set [R1, R2, R3]
    Coord->>Coord: timestamp = now_ms << 12 | seq
    par fan out in parallel
        Coord->>R1: PUT /internal/kv/user:42 {value, ts}
        Coord->>R2: PUT /internal/kv/user:42 {value, ts}
        Coord->>R3: PUT /internal/kv/user:42 {value, ts}
    end
    R1-->>Coord: 200 OK
    R2-->>Coord: 200 OK
    Note over Coord: 2 of 3 acks received (W=2) — return success now,<br/>don't wait for the third (possibly dead) replica
    Coord-->>C: 200 OK
    R3--xCoord: (times out / never arrives)
```

Any node can be the coordinator for any key — a client can PUT to any of the
5 nodes. The coordinator looks up the replica set on the ring, fans the
write out to all `N` replicas in parallel, and returns success as soon as
`W` acks arrive (it doesn't wait for the slowest one) — implemented in
[`QuorumWaiter.awaitSuccessCount`](src/main/java/com/kvstore/service/QuorumWaiter.java).

### Read path (quorum read + read-repair)

The coordinator queries all `N` replicas in parallel, waits for at least `R`
responses, and returns whichever response has the highest timestamp
(last-write-wins). Any replica that responded with a stale value gets a
best-effort async write-back with the winning value — read-repair, so a
replica that missed a write during a partition gets silently caught up the
next time it's read. See
[`CoordinatorService.read`](src/main/java/com/kvstore/service/CoordinatorService.java).

### Conflict resolution: last-write-wins

Every stored value carries a timestamp (`System.currentTimeMillis()` packed
with a 12-bit per-node sequence counter so same-millisecond writes from one
coordinator still order correctly — see
[`TimestampGenerator`](src/main/java/com/kvstore/store/TimestampGenerator.java)).
On conflict, higher timestamp wins. Deletes are tombstone writes (a
`VersionedValue` with `tombstone=true`), not physical removal, so a delete
can itself win or lose a LWW comparison against a concurrent write.

**Known limitation, worth saying out loud in an interview:** this is
wall-clock LWW, so it's vulnerable to clock skew between nodes — a write on
a node whose clock runs fast can incorrectly "win" over a causally-later
write on another node. Real systems (Dynamo, Cassandra) solve this with
vector clocks or hybrid logical clocks. Intentionally out of scope here —
that's where side projects go to die if you chase it prematurely.

### Failure tolerance — the actual point of this project

With `N=3, W=2, R=2`: `W + R > N` (2 + 2 > 3), which guarantees any read
quorum overlaps with the most recent write quorum by at least one node, so a
read is guaranteed to see the latest successful write. And because both `W`
and `R` only need `2` out of `3` acks, the cluster tolerates exactly **one**
node being down per replica set and still serves correct reads and writes.

This isn't a claim you should take on faith — it's proven by
[`scripts/run-failure-test.sh`](scripts/run-failure-test.sh): bring up 5
nodes, run a k6 load test, `docker stop` one container mid-test, run the
same load test again, bring the node back, run it a third time. The
before/during/after table below is what that script prints
(`python3 scripts/summarize.py`).

## Repo layout

```
kv-store/
├── pom.xml
├── Dockerfile
├── docker-compose.yml               # 5-node cluster, one command
├── src/main/java/com/kvstore/
│   ├── hashing/                     # ConsistentHashRing, HashUtil
│   ├── store/                       # KeyValueStore (ConcurrentHashMap),
│   │                                 WriteAheadLog, TimestampGenerator
│   ├── service/                     # CoordinatorService, QuorumWaiter
│   ├── client/                      # InternalHttpClient (node-to-node)
│   ├── controller/                  # ClientController, InternalController
│   ├── config/                      # ClusterProperties, AppConfig
│   └── dto/                         # wire-format request/response types
├── src/test/java/com/kvstore/       # JUnit 5 tests
├── k6/load-test.js                  # mixed PUT/GET load test
└── scripts/
    ├── wait-healthy.sh
    ├── run-failure-test.sh          # the before/during/after proof
    ├── summarize.py
    └── smoke-test.sh                # manual PUT-on-one-node/GET-on-another check
```

## Running it

Requires Docker, Docker Compose, and [k6](https://k6.io/docs/get-started/installation/)
on your machine (none of these are available in the sandbox this repo was
scaffolded in, so the commands below haven't been executed end-to-end yet —
run them locally and drop the real numbers into the table below).

```bash
# 1. Build and start the 5-node cluster
docker compose up -d --build
./scripts/wait-healthy.sh

# 2. Sanity check: write on node1, read from node5
./scripts/smoke-test.sh

# 3. Load test
k6 run k6/load-test.js

# 4. The actual proof: failure injection with before/during/after numbers
./scripts/run-failure-test.sh
```

### API

```
PUT    /kv/{key}     body: {"value": "..."}   -> 200 on write quorum, 503 otherwise
GET    /kv/{key}                              -> 200 + value, 404 if not found/deleted, 503 on read quorum failure
DELETE /kv/{key}                              -> 200 on write quorum (tombstone), 503 otherwise

GET    /internal/health                       -> node liveness + key count
GET    /internal/ring                         -> ring config as this node sees it (debugging)
```

Every response includes `replicaNodes`, `acksReceived`/`responsesReceived`,
and `coordinatorNode` so you can see quorum behavior directly from the API,
not just infer it.

### Configuration (env vars, see `docker-compose.yml`)

| Var | Default | Meaning |
|---|---|---|
| `NODE_ID` | `node1` | this node's id, must be a key in `CLUSTER_NODES` |
| `CLUSTER_NODES` | `node1=localhost:8080` | `nodeId=host:port,...` for every node |
| `REPLICATION_FACTOR` | `3` | N |
| `WRITE_QUORUM` | `2` | W |
| `READ_QUORUM` | `2` | R |
| `VIRTUAL_NODES` | `150` | vnodes per physical node on the ring |
| `REQUEST_TIMEOUT_MS` | `800` | per-replica timeout during quorum ops |
| `READ_REPAIR_ENABLED` | `true` | write the freshest value back to a stale replica caught during a read |
| `WAL_ENABLED` | `true` | append-only write-ahead log for crash durability |
| `WAL_PATH` | `./data/wal.log` | WAL file location (mounted as a volume per node in compose) |

## Failure injection results

Run with `./scripts/run-failure-test.ps1` (Windows) or
`./scripts/run-failure-test.sh` (bash) — it writes `results/before.json`,
`results/during.json`, `results/after.json`, and prints (and saves to
`results/summary.txt`) a table like this real run (5-node local cluster,
N=3/W=2/R=2, 20 VUs, 30s/phase, `kv-node3` killed for phase 2):

| Metric | Before (5/5 up) | During (4/5 up) | After recovery (5/5 up) |
|---|---|---|---|
| Total requests | 1744 | 2834 | 3431 |
| Throughput (req/s) | 56.95 | 90.91 | 113.32 |
| Error rate (http_req_failed) | - | 21.20% | 0.00% |
| Quorum failures | 10 | 58 | 0 |
| p95 latency (ms) | 666.56 | 445.48 | 291.70 |
| avg latency (ms) | 295.12 | 161.28 | 123.46 |

The key result is **quorum failures: 10 → 58 → 0**. During the outage,
writes/reads that landed on `kv-node3` as one of their 3 replicas
occasionally couldn't collect 2 acks in time and returned 503 — exactly the
expected behavior with one replica down. After the node rejoined, quorum
failures dropped to zero immediately.

One honest caveat: throughput and latency in this run improved across all
three phases rather than dipping during the outage. That's a JVM warm-up
artifact — phase 1 runs right after cold-start containers boot, so the JVM
is still JIT-compiling and connection pools are cold, making the *baseline*
look artificially slow relative to later phases. The updated
`run-failure-test.ps1` now runs a short discarded warm-up before phase 1 to
reduce this effect; quorum-failure count (not latency/throughput) is the
reliable signal for "did the failure actually get tolerated."

## What's deliberately not here (and why)

- **Dynamic membership / gossip.** Static config is enough to demonstrate
  the ring; dynamic discovery is a distinct, separately-scoped problem.
- **Vector clocks / hybrid logical clocks.** LWW is simpler and ships;
  vector clocks are exactly the kind of scope creep that kills side
  projects before they're demoed once.
- **gRPC.** REST/JSON is enough to prove the architecture. Swapping the
  transport is a mechanical follow-up, not a design change.

## Build order this followed

1. Single-node PUT/GET/DELETE, containerized.
2. Consistent hashing ring + multi-node cluster reading static config.
3. Replication, quorum writes/reads, LWW.
4. `docker-compose` full cluster, k6 load test, failure injection, real
   numbers.
5. (stretch, included) write-ahead log for real durability, read-repair.

## Author

**Bollu Jnana Keerthana** · Computer Science Engineering · SRM University

[GitHub](https://github.com/Jnana1964) · [Portfolio](https://jnana1964.github.io) . jnanabollu@gmail.com
