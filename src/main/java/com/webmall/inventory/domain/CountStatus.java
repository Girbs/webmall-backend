package com.webmall.inventory.domain;

/** OPEN: people are counting. BALANCED: the adjustment was posted (final). CANCELLED: abandoned, nothing changed. */
public enum CountStatus {
    OPEN,
    BALANCED,
    CANCELLED
}
