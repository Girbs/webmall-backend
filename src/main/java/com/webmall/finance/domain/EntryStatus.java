package com.webmall.finance.domain;

public enum EntryStatus {
    /** Counts in every balance and report. */
    POSTED,
    /** Cancelled out by a reversing entry. Both stay in the books; the pair nets to zero. */
    REVERSED
}
