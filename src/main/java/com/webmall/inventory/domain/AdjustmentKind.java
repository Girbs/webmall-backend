package com.webmall.inventory.domain;

/** DEFICIT takes stock out of an existing lot; SURPLUS creates a new lot. */
public enum AdjustmentKind {
    DEFICIT,
    SURPLUS
}
