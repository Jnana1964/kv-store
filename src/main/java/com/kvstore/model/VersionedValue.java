package com.kvstore.model;

import java.util.Objects;

/**
 * A stored value plus the metadata needed for last-write-wins conflict
 * resolution: a monotonically-increasing timestamp and a tombstone flag
 * (deletes are writes of a tombstone, not physical removal, so that a
 * delete can itself win or lose a LWW comparison against a concurrent put).
 */
public class VersionedValue {

    private String value;
    private long timestamp;
    private boolean tombstone;

    public VersionedValue() {
        // for Jackson
    }

    public VersionedValue(String value, long timestamp, boolean tombstone) {
        this.value = value;
        this.timestamp = timestamp;
        this.tombstone = tombstone;
    }

    public static VersionedValue tombstone(long timestamp) {
        return new VersionedValue(null, timestamp, true);
    }

    public String getValue() { return value; }
    public void setValue(String value) { this.value = value; }
    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }
    public boolean isTombstone() { return tombstone; }
    public void setTombstone(boolean tombstone) { this.tombstone = tombstone; }

    /** True if `other` should replace `this` under last-write-wins. */
    public boolean isOlderThan(VersionedValue other) {
        return this.timestamp < other.timestamp;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof VersionedValue)) return false;
        VersionedValue that = (VersionedValue) o;
        return timestamp == that.timestamp
                && tombstone == that.tombstone
                && Objects.equals(value, that.value);
    }

    @Override
    public int hashCode() {
        return Objects.hash(value, timestamp, tombstone);
    }

    @Override
    public String toString() {
        return "VersionedValue{value=" + value + ", timestamp=" + timestamp + ", tombstone=" + tombstone + "}";
    }
}
