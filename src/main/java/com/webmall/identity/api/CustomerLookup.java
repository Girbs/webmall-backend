package com.webmall.identity.api;

import java.util.Collection;
import java.util.Map;

/**
 * What the sales module needs from the customer side of identity, so it depends on this interface and not on the
 * customer entities or repositories. Addresses are always looked up through their owner, so one customer can never
 * order to another customer's address.
 */
public interface CustomerLookup {

    /** An address as it is copied onto an order. */
    record AddressSnapshot(Long id, String recipientName, String phone, String addressLine1, String addressLine2,
                           String city, String region, String postalCode, String country) {
    }

    /** What a company may know about a customer who ordered from it. */
    record CustomerSummary(Long id, String fullName, String email, String phone) {
    }

    /** The customer's own active address; another customer's address is "not found", an inactive one is refused. */
    AddressSnapshot activeAddress(Long customerId, Long addressId);

    /** Summaries by customer id; unknown ids are absent. */
    Map<Long, CustomerSummary> summaries(Collection<Long> customerIds);

    /** Serializes one customer's order placements for the rest of the transaction (idempotent retries, no doubles). */
    void lockForOrdering(Long customerId);
}
