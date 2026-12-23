package com.webmall.shared.domain;

/** Lifecycle of reference and organisational records. Deactivating keeps history instead of deleting rows. */
public enum RecordStatus {
    ACTIVE,
    INACTIVE
}
