package com.kvstore.controller;

import com.kvstore.config.ClusterProperties;
import com.kvstore.dto.ClientResponse;
import com.kvstore.dto.PutRequest;
import com.kvstore.service.CoordinatorService;
import com.kvstore.service.ReadResult;
import com.kvstore.service.WriteResult;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Public client-facing API. A client can PUT/GET/DELETE against ANY node in
 * the cluster -- that node becomes the coordinator for the request and
 * transparently forwards to whichever nodes actually own the key.
 */
@RestController
@RequestMapping("/kv")
public class ClientController {

    private final CoordinatorService coordinator;
    private final ClusterProperties props;

    public ClientController(CoordinatorService coordinator, ClusterProperties props) {
        this.coordinator = coordinator;
        this.props = props;
    }

    @PutMapping("/{key}")
    public ResponseEntity<ClientResponse> put(@PathVariable String key, @RequestBody PutRequest body) {
        WriteResult result = coordinator.write(key, body.getValue(), false);
        ClientResponse response = toResponse(key, result);
        return result.success
                ? ResponseEntity.ok(response)
                : ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(response.setError("write quorum not met"));
    }

    @GetMapping("/{key}")
    public ResponseEntity<ClientResponse> get(@PathVariable String key) {
        ReadResult result = coordinator.read(key);

        if (!result.quorumMet) {
            ClientResponse response = ClientResponse.ok()
                    .setKey(key)
                    .setAcksReceived(result.responsesReceived)
                    .setQuorumRequired(result.quorumRequired)
                    .setReplicaNodes(result.replicaNodes)
                    .setCoordinatorNode(props.getNodeId())
                    .setError("read quorum not met");
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(response);
        }

        ClientResponse response = ClientResponse.ok()
                .setKey(key)
                .setFound(result.found)
                .setAcksReceived(result.responsesReceived)
                .setQuorumRequired(result.quorumRequired)
                .setReplicaNodes(result.replicaNodes)
                .setCoordinatorNode(props.getNodeId());

        if (result.found) {
            response.setValue(result.value.getValue()).setTimestamp(result.value.getTimestamp());
            return ResponseEntity.ok(response);
        }
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(response);
    }

    @DeleteMapping("/{key}")
    public ResponseEntity<ClientResponse> delete(@PathVariable String key) {
        WriteResult result = coordinator.write(key, null, true);
        ClientResponse response = toResponse(key, result);
        return result.success
                ? ResponseEntity.ok(response)
                : ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(response.setError("write quorum not met"));
    }

    private ClientResponse toResponse(String key, WriteResult result) {
        return ClientResponse.ok()
                .setKey(key)
                .setTimestamp(result.timestamp)
                .setAcksReceived(result.acksReceived)
                .setQuorumRequired(result.quorumRequired)
                .setReplicaNodes(result.replicaNodes)
                .setCoordinatorNode(props.getNodeId());
    }
}
