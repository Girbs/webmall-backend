package com.webmall.inventory.domain;

/** DRAFT receptions are editable and hold no stock; only POSTED receptions create stock lots. */
public enum ReceptionStatus {
    DRAFT,
    POSTED,
    CANCELLED
}
