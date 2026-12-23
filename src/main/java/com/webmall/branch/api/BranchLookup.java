package com.webmall.branch.api;

import java.util.Collection;
import java.util.Set;

/**
 * Read-only facade other modules (identity, inventory, orders, ...) use to check branches, so they depend on this
 * interface instead of the branch module's entities or repositories.
 */
public interface BranchLookup {

    /** The ids among {@code branchIds} that exist, belong to the company and are active. */
    Set<Long> activeBranchIds(Long companyId, Collection<Long> branchIds);
}
