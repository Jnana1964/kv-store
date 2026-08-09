package com.kvstore.store;

import com.kvstore.config.ClusterProperties;
import com.kvstore.model.VersionedValue;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class KeyValueStoreTest {

    private KeyValueStore store;

    @BeforeEach
    void setUp() {
        ClusterProperties props = new ClusterProperties();
        props.getWal().setEnabled(false); // pure in-memory for this test
        WriteAheadLog wal = new WriteAheadLog(props);
        store = new KeyValueStore(wal);
        store.afterPropertiesSet();
    }

    @Test
    void higherTimestampWins() {
        store.put("k", new VersionedValue("v1", 100, false));
        store.put("k", new VersionedValue("v2", 200, false));
        assertEquals("v2", store.get("k").orElseThrow().getValue());
    }

    @Test
    void lowerTimestampWriteIsIgnored() {
        store.put("k", new VersionedValue("v2", 200, false));
        store.put("k", new VersionedValue("v1", 100, false)); // stale, should not overwrite
        assertEquals("v2", store.get("k").orElseThrow().getValue());
    }

    @Test
    void tombstoneWithHigherTimestampWinsOverValue() {
        store.put("k", new VersionedValue("v1", 100, false));
        store.put("k", new VersionedValue(null, 200, true));
        assertTrue(store.get("k").orElseThrow().isTombstone());
    }

    @Test
    void writeAfterTombstoneWithHigherTimestampResurrectsKey() {
        store.put("k", new VersionedValue(null, 100, true));
        store.put("k", new VersionedValue("v2", 200, false));
        VersionedValue result = store.get("k").orElseThrow();
        assertFalse(result.isTombstone());
        assertEquals("v2", result.getValue());
    }

    @Test
    void missingKeyReturnsEmpty() {
        assertTrue(store.get("nope").isEmpty());
    }
}
