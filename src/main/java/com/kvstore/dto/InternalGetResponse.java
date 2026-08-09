package com.kvstore.dto;

import com.kvstore.model.VersionedValue;

/** Wire format for GET /internal/kv/{key}: distinguishes "not found at all" from a tombstone. */
public class InternalGetResponse {

    private boolean found;
    private VersionedValue value;

    public InternalGetResponse() {}

    public InternalGetResponse(boolean found, VersionedValue value) {
        this.found = found;
        this.value = value;
    }

    public static InternalGetResponse notFound() {
        return new InternalGetResponse(false, null);
    }

    public boolean isFound() { return found; }
    public void setFound(boolean found) { this.found = found; }
    public VersionedValue getValue() { return value; }
    public void setValue(VersionedValue value) { this.value = value; }
}
