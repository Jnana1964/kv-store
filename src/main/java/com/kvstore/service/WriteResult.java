package com.kvstore.service;

import java.util.List;

public class WriteResult {
    public final boolean success;
    public final int acksReceived;
    public final int quorumRequired;
    public final List<String> replicaNodes;
    public final long timestamp;

    public WriteResult(boolean success, int acksReceived, int quorumRequired, List<String> replicaNodes, long timestamp) {
        this.success = success;
        this.acksReceived = acksReceived;
        this.quorumRequired = quorumRequired;
        this.replicaNodes = replicaNodes;
        this.timestamp = timestamp;
    }
}
