package com.kvstore.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Binds the "kvstore.*" properties from application.yml / env vars.
 *
 * cluster-nodes is parsed from a raw "nodeId=host:port,nodeId=host:port,..."
 * string into a Map<nodeId, "host:port"> for easy lookup by the internal
 * HTTP client and the consistent hash ring.
 */
@Component
@ConfigurationProperties(prefix = "kvstore")
public class ClusterProperties {

    private String nodeId;
    private String clusterNodes;
    private int replicationFactor = 3;
    private int writeQuorum = 2;
    private int readQuorum = 2;
    private int virtualNodes = 150;
    private long requestTimeoutMs = 800;
    private boolean readRepairEnabled = true;
    private Wal wal = new Wal();

    public static class Wal {
        private boolean enabled = true;
        private String path = "./data/wal.log";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public String getPath() { return path; }
        public void setPath(String path) { this.path = path; }
    }

    /** Parsed once from clusterNodes: nodeId -> "host:port". Order preserved. */
    public Map<String, String> nodeAddresses() {
        Map<String, String> result = new LinkedHashMap<>();
        if (clusterNodes == null || clusterNodes.isBlank()) {
            return result;
        }
        for (String entry : clusterNodes.split(",")) {
            String trimmed = entry.trim();
            if (trimmed.isEmpty()) continue;
            String[] parts = trimmed.split("=", 2);
            if (parts.length != 2) {
                throw new IllegalArgumentException(
                        "Invalid cluster-nodes entry '" + trimmed + "'. Expected format nodeId=host:port");
            }
            result.put(parts[0].trim(), parts[1].trim());
        }
        return result;
    }

    public String getNodeId() { return nodeId; }
    public void setNodeId(String nodeId) { this.nodeId = nodeId; }
    public String getClusterNodes() { return clusterNodes; }
    public void setClusterNodes(String clusterNodes) { this.clusterNodes = clusterNodes; }
    public int getReplicationFactor() { return replicationFactor; }
    public void setReplicationFactor(int replicationFactor) { this.replicationFactor = replicationFactor; }
    public int getWriteQuorum() { return writeQuorum; }
    public void setWriteQuorum(int writeQuorum) { this.writeQuorum = writeQuorum; }
    public int getReadQuorum() { return readQuorum; }
    public void setReadQuorum(int readQuorum) { this.readQuorum = readQuorum; }
    public int getVirtualNodes() { return virtualNodes; }
    public void setVirtualNodes(int virtualNodes) { this.virtualNodes = virtualNodes; }
    public long getRequestTimeoutMs() { return requestTimeoutMs; }
    public void setRequestTimeoutMs(long requestTimeoutMs) { this.requestTimeoutMs = requestTimeoutMs; }
    public boolean isReadRepairEnabled() { return readRepairEnabled; }
    public void setReadRepairEnabled(boolean readRepairEnabled) { this.readRepairEnabled = readRepairEnabled; }
    public Wal getWal() { return wal; }
    public void setWal(Wal wal) { this.wal = wal; }
}
