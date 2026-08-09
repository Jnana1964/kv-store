package com.kvstore.store;

import com.kvstore.config.ClusterProperties;
import com.kvstore.model.VersionedValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.function.BiConsumer;

/**
 * A minimal append-only write-ahead log, one file per node.
 *
 * Every accepted local write is appended as a single line BEFORE the
 * in-memory map is updated, and fsync'd. On restart the log is replayed to
 * rebuild the in-memory map, so a node that crashes and comes back up
 * (without losing its disk) doesn't silently lose data -- this is what turns
 * "durability" from a buzzword into a demonstrable feature: kill -9 a node,
 * restart it, and the data is still there.
 *
 * Line format (tab-separated, value is base64-encoded to survive newlines):
 *   key \t base64(value-or-empty) \t timestamp \t tombstone(0|1)
 */
@Component
public class WriteAheadLog {

    private static final Logger log = LoggerFactory.getLogger(WriteAheadLog.class);

    private final boolean enabled;
    private final Path path;
    private BufferedWriter writer;

    public WriteAheadLog(ClusterProperties props) {
        this.enabled = props.getWal().isEnabled();
        this.path = Path.of(props.getWal().getPath());
    }

    public synchronized void init() {
        if (!enabled) {
            log.info("WAL disabled");
            return;
        }
        try {
            File parent = path.toFile().getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
            writer = new BufferedWriter(new FileWriter(path.toFile(), true));
            log.info("WAL enabled at {}", path.toAbsolutePath());
        } catch (IOException e) {
            throw new IllegalStateException("Failed to open WAL file at " + path, e);
        }
    }

    public synchronized void append(String key, VersionedValue vv) {
        if (!enabled || writer == null) return;
        try {
            String valueB64 = vv.getValue() == null
                    ? ""
                    : Base64.getEncoder().encodeToString(vv.getValue().getBytes(StandardCharsets.UTF_8));
            String line = key + "\t" + valueB64 + "\t" + vv.getTimestamp() + "\t" + (vv.isTombstone() ? "1" : "0");
            writer.write(line);
            writer.newLine();
            writer.flush();
        } catch (IOException e) {
            log.error("Failed to append to WAL for key {}", key, e);
        }
    }

    /** Replays the log file (if any) into the given (key, value) consumer. Called once at startup. */
    public void replay(BiConsumer<String, VersionedValue> consumer) {
        if (!enabled || !Files.exists(path)) {
            return;
        }
        int replayed = 0;
        try {
            for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
                if (line.isBlank()) continue;
                String[] parts = line.split("\t", -1);
                if (parts.length != 4) {
                    log.warn("Skipping malformed WAL line: {}", line);
                    continue;
                }
                String key = parts[0];
                String value = parts[1].isEmpty() ? null : new String(Base64.getDecoder().decode(parts[1]), StandardCharsets.UTF_8);
                long ts = Long.parseLong(parts[2]);
                boolean tombstone = "1".equals(parts[3]);
                consumer.accept(key, new VersionedValue(value, ts, tombstone));
                replayed++;
            }
            log.info("Replayed {} entries from WAL at {}", replayed, path.toAbsolutePath());
        } catch (IOException e) {
            log.error("Failed to replay WAL at {}", path, e);
        }
    }
}
