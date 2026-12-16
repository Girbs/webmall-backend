package com.webmall.finance.api;

/** The result of a posting: the entry's id and reference, and whether it was already in the books. */
public record PostedEntry(Long entryId, String reference, boolean alreadyPosted) {
}
