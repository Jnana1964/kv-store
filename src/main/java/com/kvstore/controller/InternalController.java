package com.kvstore.controller;

import com.kvstore.config.ClusterProperties;
import com.kvstore.dto.InternalGetResponse;
import com.kvstore.hashing.ConsistentHashRing;
import com.kvstore.model.VersionedValue;
import com.kvstore.store.KeyValueStore;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Node-to-node API. Never called by end clients directly -- only by another
 * node's CoordinatorService acting on a client's behalf. Handlers here do
 * pure local storage operations, no further forwarding.
 */
@RestController
@RequestMapping("/internal")
public class InternalController {

    private final KeyValueStore store;
    private final ConsistentHashRing ring;
    private final ClusterProperties props;

    public InternalController(KeyValueStore store, ConsistentHashRing ring, ClusterProperties props) {
        this.store = store;
        this.ring = ring;
        this.props = props;
    }

    @PutMapping("/kv/{key}")
    public ResponseEntity<Void> putLocal(@PathVariable String key, @RequestBody VersionedValue value) {
        store.put(key, value);
        return ResponseEntity.ok().build();
    }

    @GetMapping("/kv/{key}")
    public ResponseEntity<InternalGetResponse> getLocal(@PathVariable String key) {
        Optional<VersionedValue> value = store.get(key);
        return ResponseEntity.ok(value.isPresent()
                ? new InternalGetResponse(true, value.get())
                : InternalGetResponse.notFound());
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("nodeId", props.getNodeId());
        body.put("keyCount", store.size());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/ring")
    public ResponseEntity<Map<String, Object>> ringInfo() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("selfNodeId", props.getNodeId());
        body.put("physicalNodes", ring.physicalNodes());
        body.put("virtualNodesPerNode", props.getVirtualNodes());
        body.put("replicationFactor", props.getReplicationFactor());
        body.put("writeQuorum", props.getWriteQuorum());
        body.put("readQuorum", props.getReadQuorum());
        return ResponseEntity.ok(body);
    }
}
