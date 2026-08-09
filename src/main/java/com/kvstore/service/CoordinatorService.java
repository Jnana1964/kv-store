package com.kvstore.service;

import com.kvstore.client.InternalHttpClient;
import com.kvstore.config.ClusterProperties;
import com.kvstore.hashing.ConsistentHashRing;
import com.kvstore.model.VersionedValue;
import com.kvstore.store.KeyValueStore;
import com.kvstore.store.TimestampGenerator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;

/**
 * Any node can be the "coordinator" for any key: whichever node a client's
 * HTTP request lands on looks up the key's replica set on the hash ring and
 * drives the quorum read/write against those replicas (itself included, if
 * it happens to be one of them).
 *
 * With N=replicationFactor, W=writeQuorum, R=readQuorum chosen so that
 * W + R > N (the classic Dynamo-style quorum overlap condition), a read is
 * guaranteed to see the most recent successful write, and the cluster
 * tolerates N - max(W, R) simultaneous node failures while still serving
 * both reads and writes correctly. With the defaults (N=3, W=2, R=2) that's
 * exactly one node down.
 */
@Service
public class CoordinatorService {

    private static final Logger log = LoggerFactory.getLogger(CoordinatorService.class);

    private final ConsistentHashRing ring;
    private final KeyValueStore store;
    private final InternalHttpClient internalClient;
    private final TimestampGenerator timestampGenerator;
    private final ClusterProperties props;
    private final ExecutorService executor;
    private final String selfNodeId;

    public CoordinatorService(ConsistentHashRing ring,
                               KeyValueStore store,
                               InternalHttpClient internalClient,
                               TimestampGenerator timestampGenerator,
                               ClusterProperties props,
                               ExecutorService executor) {
        this.ring = ring;
        this.store = store;
        this.internalClient = internalClient;
        this.timestampGenerator = timestampGenerator;
        this.props = props;
        this.executor = executor;
        this.selfNodeId = props.getNodeId();
    }

    public List<String> replicasFor(String key) {
        return ring.getReplicaNodes(key, props.getReplicationFactor());
    }

    public WriteResult write(String key, String value, boolean tombstone) {
        List<String> replicas = replicasFor(key);
        long timestamp = timestampGenerator.next();
        VersionedValue versioned = new VersionedValue(value, timestamp, tombstone);

        List<CompletableFuture<Boolean>> futures = new ArrayList<>(replicas.size());
        for (String nodeId : replicas) {
            if (nodeId.equals(selfNodeId)) {
                futures.add(CompletableFuture.supplyAsync(() -> {
                    store.put(key, versioned);
                    return true;
                }, executor));
            } else {
                futures.add(internalClient.putAsync(nodeId, key, versioned));
            }
        }

        int quorum = props.getWriteQuorum();
        long timeoutMs = props.getRequestTimeoutMs() + 300;
        int acks = QuorumWaiter.awaitSuccessCount(futures, quorum, timeoutMs);
        boolean success = acks >= quorum;

        if (!success) {
            log.warn("Write quorum NOT met for key={} acks={}/{} replicas={}", key, acks, quorum, replicas);
        }
        return new WriteResult(success, acks, quorum, replicas, timestamp);
    }

    public ReadResult read(String key) {
        List<String> replicas = replicasFor(key);

        List<CompletableFuture<NodeValue>> futures = new ArrayList<>(replicas.size());
        for (String nodeId : replicas) {
            CompletableFuture<Optional<VersionedValue>> raw = nodeId.equals(selfNodeId)
                    ? CompletableFuture.supplyAsync(() -> store.get(key), executor)
                    : internalClient.getAsync(nodeId, key);
            futures.add(raw.thenApply(opt -> new NodeValue(nodeId, opt))
                    .exceptionally(ex -> new NodeValue(nodeId, Optional.empty())));
        }

        int quorum = props.getReadQuorum();
        long timeoutMs = props.getRequestTimeoutMs() + 300;
        List<NodeValue> responses = QuorumWaiter.awaitAtLeast(futures, quorum, timeoutMs);

        if (responses.size() < quorum) {
            log.warn("Read quorum NOT met for key={} responses={}/{} replicas={}", key, responses.size(), quorum, replicas);
            return new ReadResult(false, false, null, responses.size(), quorum, replicas);
        }

        Optional<VersionedValue> winner = responses.stream()
                .map(NodeValue::getValue)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .max(Comparator.comparingLong(VersionedValue::getTimestamp));

        if (props.isReadRepairEnabled() && winner.isPresent()) {
            performReadRepair(key, winner.get(), responses);
        }

        boolean found = winner.isPresent() && !winner.get().isTombstone();
        return new ReadResult(true, found, winner.orElse(null), responses.size(), quorum, replicas);
    }

    private void performReadRepair(String key, VersionedValue winner, List<NodeValue> responses) {
        for (NodeValue nv : responses) {
            boolean stale = nv.getValue().isEmpty() || nv.getValue().get().getTimestamp() < winner.getTimestamp();
            if (!stale) continue;

            String nodeId = nv.getNodeId();
            log.debug("Read-repair: pushing latest value for key={} to stale replica={}", key, nodeId);
            if (nodeId.equals(selfNodeId)) {
                store.put(key, winner);
            } else {
                internalClient.putAsync(nodeId, key, winner); // fire-and-forget, best-effort
            }
        }
    }

    /** Simple pair of (nodeId, response) used while fanning out reads. */
    static final class NodeValue {
        private final String nodeId;
        private final Optional<VersionedValue> value;

        NodeValue(String nodeId, Optional<VersionedValue> value) {
            this.nodeId = nodeId;
            this.value = value;
        }

        String getNodeId() { return nodeId; }
        Optional<VersionedValue> getValue() { return value; }
    }
}
