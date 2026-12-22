package com.webmall.company.api;

import java.util.Optional;

/**
 * Implemented by the identity module so that company registration can hand the portal link of the owner back
 * to the caller (Salesforce) without the company module depending on identity internals.
 *
 * TEMPORARY (experimentation phase): the link is a permanent, reusable access link. Real authentication will
 * replace it; only the implementation of this interface changes.
 */
public interface OwnerAccessProvider {

    /** The active OWNER registered with this email, if any. Used to make registration idempotent. */
    Optional<OwnerRef> findActiveOwnerByEmail(String email);

    /**
     * The access link of the person's membership of the company, created on first use. Never changes a link that
     * already exists. A person can belong to several companies, so the company is part of the lookup.
     */
    OwnerAccess accessFor(Long userId, Long companyId);

    record OwnerRef(Long userId, Long companyId) {
    }

    record OwnerAccess(Long userId, String accessUrl) {
    }
}
