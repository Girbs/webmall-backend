package com.webmall.finance.api;

/**
 * What other modules (orders, receiving, point of sale) may DO in the books. They describe a business event; the
 * finance module turns it into balanced journal entries. Runs in the caller's transaction, so the business record
 * and its accounting either both exist or neither does.
 */
public interface LedgerGateway {

    /** Writes the entry, or returns the earlier one when the same {@code sourceKey} was posted before. */
    PostedEntry post(PostingCommand command);

    /** Cancels a posted entry with an opposite entry (the original stays in the books). Idempotent. */
    PostedEntry reverse(Long merchantId, Long entryId, String reason);
}
