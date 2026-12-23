package com.webmall.shared.security;

import java.util.Set;

/**
 * The branches in which the caller holds one permission. {@code all} is true for a company-wide holder (the owner),
 * who needs no branch filter; otherwise {@code branchIds} lists exactly the branches where the permission is held.
 */
public record BranchScope(boolean all, Set<Long> branchIds) {

    public BranchScope {
        branchIds = Set.copyOf(branchIds);
    }

    public boolean contains(Long branchId) {
        return all || branchIds.contains(branchId);
    }

    public boolean isEmpty() {
        return !all && branchIds.isEmpty();
    }
}
