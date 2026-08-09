package com.kvstore.hashing;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * A consistent hash ring with virtual nodes.
 *
 * Each physical node is placed at {@code virtualNodesPerNode} points on a
 * 64-bit ring (hash("nodeId#i") for i in [0, virtualNodesPerNode)). A key's
 * owning node is found by hashing the key and walking clockwise
 * (TreeMap.ceilingEntry, wrapping to firstEntry) to the nearest virtual node.
 * Replicas for a key are the next N *distinct physical* nodes found while
 * continuing to walk clockwise from that point.
 *
 * This is the mechanism that lets nodes be added or removed later while only
 * remapping ~1/N of the keyspace, instead of rehashing everything -- the core
 * property that makes the cluster horizontally scalable.
 */
public class ConsistentHashRing {

    private final int virtualNodesPerNode;
    private final ReadWriteLock lock = new ReentrantReadWriteLock();

    // ring position -> physical node id
    private final NavigableMap<Long, String> ring = new TreeMap<>();
    // physical node ids currently on the ring, insertion order preserved
    private final Set<String> physicalNodes = new LinkedHashSet<>();

    public ConsistentHashRing(int virtualNodesPerNode) {
        if (virtualNodesPerNode < 1) {
            throw new IllegalArgumentException("virtualNodesPerNode must be >= 1");
        }
        this.virtualNodesPerNode = virtualNodesPerNode;
    }

    public ConsistentHashRing(Iterable<String> nodeIds, int virtualNodesPerNode) {
        this(virtualNodesPerNode);
        for (String nodeId : nodeIds) {
            addNode(nodeId);
        }
    }

    public void addNode(String nodeId) {
        lock.writeLock().lock();
        try {
            if (!physicalNodes.add(nodeId)) {
                return; // already present
            }
            for (int i = 0; i < virtualNodesPerNode; i++) {
                long position = HashUtil.hash(nodeId + "#" + i);
                ring.put(position, nodeId);
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    public void removeNode(String nodeId) {
        lock.writeLock().lock();
        try {
            if (!physicalNodes.remove(nodeId)) {
                return;
            }
            ring.values().removeIf(v -> v.equals(nodeId));
        } finally {
            lock.writeLock().unlock();
        }
    }

    public int physicalNodeCount() {
        lock.readLock().lock();
        try {
            return physicalNodes.size();
        } finally {
            lock.readLock().unlock();
        }
    }

    public Set<String> physicalNodes() {
        lock.readLock().lock();
        try {
            return new LinkedHashSet<>(physicalNodes);
        } finally {
            lock.readLock().unlock();
        }
    }

    /** The single node that owns this key (first hop on the ring). */
    public String getOwner(String key) {
        List<String> replicas = getReplicaNodes(key, 1);
        if (replicas.isEmpty()) {
            throw new IllegalStateException("Ring is empty -- no nodes registered");
        }
        return replicas.get(0);
    }

    /**
     * Returns up to {@code replicationFactor} distinct physical nodes
     * responsible for the given key, in ring order starting from the key's
     * hash position. If fewer physical nodes than replicationFactor exist,
     * all available nodes are returned.
     */
    public List<String> getReplicaNodes(String key, int replicationFactor) {
        lock.readLock().lock();
        try {
            if (ring.isEmpty()) {
                return List.of();
            }
            long hash = HashUtil.hash(key);
            List<String> result = new ArrayList<>(replicationFactor);
            Set<String> seen = new LinkedHashSet<>();

            Map.Entry<Long, String> start = ring.ceilingEntry(hash);
            if (start == null) {
                start = ring.firstEntry(); // wrap around the ring
            }

            NavigableMap<Long, String> tail = ring.tailMap(start.getKey(), true);
            fillFrom(tail.values(), seen, result, replicationFactor);
            if (result.size() < replicationFactor) {
                // wrapped past the end of the ring -- continue from the start
                fillFrom(ring.headMap(start.getKey(), false).values(), seen, result, replicationFactor);
            }
            return result;
        } finally {
            lock.readLock().unlock();
        }
    }

    private void fillFrom(Iterable<String> values, Set<String> seen, List<String> result, int limit) {
        for (String nodeId : values) {
            if (result.size() >= limit) {
                return;
            }
            if (seen.add(nodeId)) {
                result.add(nodeId);
            }
        }
    }
}
