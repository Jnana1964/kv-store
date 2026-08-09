package com.kvstore.dto;

import java.util.List;

/**
 * Generic response envelope for client-facing endpoints. Not every field is
 * populated for every operation (e.g. `value` is null for a PUT response).
 */
public class ClientResponse {

    private String key;
    private String value;
    private Long timestamp;
    private boolean found;
    private int acksReceived;
    private int quorumRequired;
    private List<String> replicaNodes;
    private String coordinatorNode;
    private String error;

    public static ClientResponse ok() { return new ClientResponse(); }

    public String getKey() { return key; }
    public ClientResponse setKey(String key) { this.key = key; return this; }
    public String getValue() { return value; }
    public ClientResponse setValue(String value) { this.value = value; return this; }
    public Long getTimestamp() { return timestamp; }
    public ClientResponse setTimestamp(Long timestamp) { this.timestamp = timestamp; return this; }
    public boolean isFound() { return found; }
    public ClientResponse setFound(boolean found) { this.found = found; return this; }
    public int getAcksReceived() { return acksReceived; }
    public ClientResponse setAcksReceived(int acksReceived) { this.acksReceived = acksReceived; return this; }
    public int getQuorumRequired() { return quorumRequired; }
    public ClientResponse setQuorumRequired(int quorumRequired) { this.quorumRequired = quorumRequired; return this; }
    public List<String> getReplicaNodes() { return replicaNodes; }
    public ClientResponse setReplicaNodes(List<String> replicaNodes) { this.replicaNodes = replicaNodes; return this; }
    public String getCoordinatorNode() { return coordinatorNode; }
    public ClientResponse setCoordinatorNode(String coordinatorNode) { this.coordinatorNode = coordinatorNode; return this; }
    public String getError() { return error; }
    public ClientResponse setError(String error) { this.error = error; return this; }
}
