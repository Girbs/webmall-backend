package com.webmall.branch.api;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Read-only facade other modules (inventory, orders, pos, ...) use to check branches, so they depend on this
 * interface instead of the branch module's entities or repositories.
 */
public interface BranchLookup {

    /** The branch if it belongs to the company, regardless of the caller's own branch scope. */
    Optional<BranchView> find(Long companyId, Long branchId);

    List<BranchView> findAll(Long companyId, Collection<Long> branchIds);

    /** Every branch of the company (active or not), ordered by type then name. */
    List<BranchView> findByCompany(Long companyId);

    /** True when the branch exists, belongs to the company and is active. */
    boolean isActive(Long companyId, Long branchId);
}
