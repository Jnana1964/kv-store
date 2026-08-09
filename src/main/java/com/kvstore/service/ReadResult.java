package com.kvstore.service;

import com.kvstore.model.VersionedValue;

import java.util.List;

public class ReadResult {
    public final boolean quorumMet;
    public final boolean found;      // false if never written, or tombstoned
    public final VersionedValue value;
    public final int responsesReceived;
    public final int quorumRequired;
    public final List<String> replicaNodes;

    public ReadResult(boolean quorumMet, boolean found, VersionedValue value,
                       int responsesReceived, int quorumRequired, List<String> replicaNodes) {
        this.quorumMet = quorumMet;
        this.found = found;
        this.value = value;
        this.responsesReceived = responsesReceived;
        this.quorumRequired = quorumRequired;
        this.replicaNodes = replicaNodes;
    }
}
