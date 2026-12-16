package com.webmall.stock.domain;

/** Why stock was corrected by hand. Shown in the movement history. */
public enum AdjustmentReason {
    DAMAGED, LOST, FOUND, EXPIRED, RETURNED_TO_SUPPLIER, CORRECTION, OTHER
}
