package com.kvstore.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kvstore.config.ClusterProperties;
import com.kvstore.dto.InternalGetResponse;
import com.kvstore.model.VersionedValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

/**
 * Talks to other nodes' /internal/* endpoints. Deliberately uses a short,
 * fixed timeout per request -- if a replica is down or partitioned, we want
 * to find that out fast and let the coordinator move on, rather than let one
 * dead node stall the whole quorum wait.
 */
@Component
public class InternalHttpClient {

    private static final Logger log = LoggerFactory.getLogger(InternalHttpClient.class);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final Map<String, String> nodeAddresses; // nodeId -> host:port
    private final Duration requestTimeout;

    public InternalHttpClient(HttpClient httpClient, ClusterProperties props) {
        this.httpClient = httpClient;
        this.nodeAddresses = props.nodeAddresses();
        this.requestTimeout = Duration.ofMillis(props.getRequestTimeoutMs());
    }

    private String baseUrl(String nodeId) {
        String addr = nodeAddresses.get(nodeId);
        if (addr == null) {
            throw new IllegalArgumentException("Unknown node id: " + nodeId);
        }
        return "http://" + addr;
    }

    /** Fire-and-await a replicated write against a remote node. Never throws -- failures resolve to false. */
    public CompletableFuture<Boolean> putAsync(String nodeId, String key, VersionedValue value) {
        try {
            String body = objectMapper.writeValueAsString(value);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl(nodeId) + "/internal/kv/" + encode(key)))
                    .timeout(requestTimeout)
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            return httpClient.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                    .thenApply(resp -> resp.statusCode() == 200)
                    .exceptionally(ex -> {
                        log.debug("internal PUT to {} failed for key {}: {}", nodeId, key, ex.toString());
                        return false;
                    });
        } catch (Exception e) {
            log.debug("internal PUT to {} failed to build request for key {}: {}", nodeId, key, e.toString());
            return CompletableFuture.completedFuture(false);
        }
    }

    /** Fetches a key from a remote node. Never throws -- failures resolve to Optional.empty(). */
    public CompletableFuture<Optional<VersionedValue>> getAsync(String nodeId, String key) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl(nodeId) + "/internal/kv/" + encode(key)))
                    .timeout(requestTimeout)
                    .GET()
                    .build();
            return httpClient.sendAsync(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8))
                    .thenApply(resp -> {
                        if (resp.statusCode() != 200) {
                            return Optional.<VersionedValue>empty();
                        }
                        try {
                            InternalGetResponse parsed = objectMapper.readValue(resp.body(), InternalGetResponse.class);
                            return parsed.isFound() ? Optional.ofNullable(parsed.getValue()) : Optional.<VersionedValue>empty();
                        } catch (Exception e) {
                            log.debug("Failed to parse internal GET response from {}: {}", nodeId, e.toString());
                            return Optional.<VersionedValue>empty();
                        }
                    })
                    .exceptionally(ex -> {
                        log.debug("internal GET to {} failed for key {}: {}", nodeId, key, ex.toString());
                        return Optional.empty();
                    });
        } catch (Exception e) {
            log.debug("internal GET to {} failed to build request for key {}: {}", nodeId, key, e.toString());
            return CompletableFuture.completedFuture(Optional.empty());
        }
    }

    private static String encode(String key) {
        return java.net.URLEncoder.encode(key, StandardCharsets.UTF_8);
    }
}
