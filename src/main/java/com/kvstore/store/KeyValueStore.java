package com.kvstore.store;

import com.kvstore.model.VersionedValue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The actual storage engine: an in-memory ConcurrentHashMap, optionally
 * backed by a write-ahead log for crash durability.
 *
 * Writes are idempotent and commutative under last-write-wins: applying the
 * same (or an older) VersionedValue twice never regresses the stored state,
 * which matters because replicated writes and WAL replay can both re-deliver
 * the same update.
 */
@Component
public class KeyValueStore implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(KeyValueStore.class);

    private final ConcurrentHashMap<String, VersionedValue> map = new ConcurrentHashMap<>();
    private final WriteAheadLog wal;

    public KeyValueStore(WriteAheadLog wal) {
        this.wal = wal;
    }

    @Override
    public void afterPropertiesSet() {
        wal.init();
        wal.replay((key, vv) -> applyLocally(key, vv, false));
        log.info("KeyValueStore initialized with {} keys after WAL replay", map.size());
    }

    /** Local last-write-wins put. Returns the value that ended up stored. */
    public VersionedValue put(String key, VersionedValue incoming) {
        return applyLocally(key, incoming, true);
    }

    private VersionedValue applyLocally(String key, VersionedValue incoming, boolean writeToWal) {
        VersionedValue result = map.merge(key, incoming,
                (existing, candidate) -> existing.isOlderThan(candidate) ? candidate : existing);
        if (writeToWal && result == incoming) {
            wal.append(key, incoming);
        }
        return result;
    }

    /** Returns the stored value, including tombstones -- callers decide how to interpret them. */
    public Optional<VersionedValue> get(String key) {
        return Optional.ofNullable(map.get(key));
    }

    public int size() {
        return map.size();
    }
}
