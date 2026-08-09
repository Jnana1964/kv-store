package com.kvstore.hashing;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ConsistentHashRingTest {

    private static final List<String> FIVE_NODES = List.of("node1", "node2", "node3", "node4", "node5");

    @Test
    void replicaSetHasExactlyReplicationFactorDistinctNodes() {
        ConsistentHashRing ring = new ConsistentHashRing(FIVE_NODES, 150);
        for (int i = 0; i < 1000; i++) {
            List<String> replicas = ring.getReplicaNodes("key-" + i, 3);
            assertEquals(3, replicas.size());
            assertEquals(3, new HashSet<>(replicas).size(), "replicas must be distinct physical nodes");
        }
    }

    @Test
    void replicaCountClampsToAvailableNodesWhenFewerThanReplicationFactor() {
        ConsistentHashRing ring = new ConsistentHashRing(List.of("only-node"), 50);
        List<String> replicas = ring.getReplicaNodes("some-key", 3);
        assertEquals(1, replicas.size());
        assertEquals("only-node", replicas.get(0));
    }

    @Test
    void keyRoutingIsDeterministic() {
        ConsistentHashRing ring = new ConsistentHashRing(FIVE_NODES, 150);
        String owner1 = ring.getOwner("stable-key");
        String owner2 = ring.getOwner("stable-key");
        assertEquals(owner1, owner2);
    }

    @Test
    void removingANodeOnlyRemapsKeysThatNodeOwned() {
        ConsistentHashRing ring = new ConsistentHashRing(FIVE_NODES, 150);

        Map<String, String> before = new HashMap<>();
        for (int i = 0; i < 20_000; i++) {
            String key = "key-" + i;
            before.put(key, ring.getOwner(key));
        }

        ring.removeNode("node3");

        int remapped = 0;
        for (Map.Entry<String, String> e : before.entrySet()) {
            String newOwner = ring.getOwner(e.getKey());
            assertNotEquals("node3", newOwner, "no key should still route to a removed node");
            if (!newOwner.equals(e.getValue())) {
                remapped++;
            }
        }

        long ownedByNode3 = before.values().stream().filter("node3"::equals).count();
        // Every remapped key must be one that node3 used to own -- nothing
        // else should have moved. This is the core "minimal disruption"
        // property of consistent hashing.
        assertEquals(ownedByNode3, remapped);
    }

    @Test
    void distributionIsReasonablyEvenAcrossNodes() {
        ConsistentHashRing ring = new ConsistentHashRing(FIVE_NODES, 150);
        Map<String, Integer> counts = new HashMap<>();
        int numKeys = 50_000;
        for (int i = 0; i < numKeys; i++) {
            counts.merge(ring.getOwner("key-" + i), 1, Integer::sum);
        }
        double expected = numKeys / (double) FIVE_NODES.size();
        for (String node : FIVE_NODES) {
            int actual = counts.getOrDefault(node, 0);
            double deviation = Math.abs(actual - expected) / expected;
            assertTrue(deviation < 0.35, node + " deviates too far from even distribution: " + actual + " vs expected " + expected);
        }
    }

    @Test
    void emptyRingReturnsNoReplicas() {
        ConsistentHashRing ring = new ConsistentHashRing(150);
        assertTrue(ring.getReplicaNodes("any-key", 3).isEmpty());
    }
}
