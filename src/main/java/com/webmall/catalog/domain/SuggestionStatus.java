package com.webmall.catalog.domain;

/** Lifecycle of a merchant's request for a new category (reviewed by platform admins in a later phase). */
public enum SuggestionStatus {
    PENDING, APPROVED, REJECTED
}
