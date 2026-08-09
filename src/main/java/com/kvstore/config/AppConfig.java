package com.kvstore.config;

import com.kvstore.hashing.ConsistentHashRing;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Configuration
public class AppConfig {

    private static final Logger log = LoggerFactory.getLogger(AppConfig.class);

    /**
     * The cluster's hash ring, built once at startup from the static
     * cluster-nodes config. Membership is fixed for the lifetime of the
     * process (no dynamic discovery) -- see README for why that's an
     * intentional MVP simplification.
     */
    @Bean
    public ConsistentHashRing consistentHashRing(ClusterProperties props) {
        Set<String> nodeIds = props.nodeAddresses().keySet();
        if (nodeIds.isEmpty()) {
            throw new IllegalStateException("kvstore.cluster-nodes is empty -- cannot build hash ring");
        }
        if (!nodeIds.contains(props.getNodeId())) {
            throw new IllegalStateException(
                    "kvstore.node-id '" + props.getNodeId() + "' is not present in kvstore.cluster-nodes: " + nodeIds);
        }
        ConsistentHashRing ring = new ConsistentHashRing(nodeIds, props.getVirtualNodes());
        log.info("Hash ring built: {} physical nodes x {} virtual nodes = {} ring entries. Nodes: {}",
                nodeIds.size(), props.getVirtualNodes(), nodeIds.size() * props.getVirtualNodes(), nodeIds);
        return ring;
    }

    /** Bounded thread pool used both as the HttpClient's executor and for local replica fan-out. */
    @Bean
    public ExecutorService clusterExecutor() {
        return Executors.newFixedThreadPool(32, r -> {
            Thread t = new Thread(r, "cluster-io");
            t.setDaemon(true);
            return t;
        });
    }

    @Bean
public HttpClient httpClient(ExecutorService clusterExecutor) {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(500))
                .executor(clusterExecutor)
                .build();
    }
}
