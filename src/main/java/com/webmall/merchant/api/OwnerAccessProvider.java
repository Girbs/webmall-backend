package com.webmall.merchant.api;

import java.util.Optional;

/**
 * Implemented by the identity module so that merchant registration can hand the portal link of the owner back
 * to the caller (Salesforce) without the merchant module depending on identity internals.
 *
 * TEMPORARY (experimentation phase): the link is a permanent, reusable access link. Real authentication will
 * replace it; only the implementation of this interface changes.
 */
public interface OwnerAccessProvider {

    /** The active OWNER registered with this email, if any. Used to make registration idempotent. */
    Optional<OwnerRef> findActiveOwnerByEmail(String email);

    /** The owner's existing access link, or a new one when the user has none yet. Never changes a link. */
    OwnerAccess accessFor(Long userId);

    record OwnerRef(Long userId, Long merchantId) {
    }

    record OwnerAccess(Long userId, String accessUrl) {
    }
}
