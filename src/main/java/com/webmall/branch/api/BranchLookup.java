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

    /**
     * Shared lock on the branch for the rest of the transaction: taken by every stock movement. It lets movements
     * run concurrently, and makes a stock count wait for the ones in flight. Must run inside a transaction.
     */
    void lockForStockMovement(Long companyId, Long branchId);

    /** Exclusive row lock on the branch: held by a stock count while it takes its snapshot. */
    void lockForStockCount(Long companyId, Long branchId);

    /**
     * The ids of the company's active branches in fulfilment order: the headquarters (default branch) first, then by
     * id. Orders are offered to them in this order.
     */
    java.util.List<Long> activeBranchIdsDefaultFirst(Long companyId);
}
