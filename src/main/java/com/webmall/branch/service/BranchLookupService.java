package com.webmall.branch.service;

import com.webmall.branch.api.BranchLookup;
import com.webmall.branch.domain.Branch;
import com.webmall.branch.repository.BranchRepository;
import com.webmall.shared.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Set;
import java.util.stream.Collectors;

/** {@link BranchLookup} implementation: always filters by company, so other modules cannot cross tenants. */
@Service
@Transactional(readOnly = true)
public class BranchLookupService implements BranchLookup {

    private final BranchRepository branches;

    public BranchLookupService(BranchRepository branches) {
        this.branches = branches;
    }

    @Override
    public Set<Long> activeBranchIds(Long companyId, Collection<Long> branchIds) {
        if (branchIds.isEmpty()) {
            return Set.of();
        }
        return branches.findByCompanyIdAndIdInOrderByTypeAscNameAsc(companyId, branchIds).stream()
                .filter(Branch::isActive).map(Branch::getId).collect(Collectors.toSet());
    }

    /** Joins the caller's read-write transaction: PostgreSQL refuses row locks in a read-only one. */
    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForStockMovement(Long companyId, Long branchId) {
        branches.findForShare(branchId, companyId).orElseThrow(() -> new NotFoundException("Branch", branchId));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForStockCount(Long companyId, Long branchId) {
        branches.findForUpdate(branchId, companyId).orElseThrow(() -> new NotFoundException("Branch", branchId));
    }

    @Override
    public java.util.List<Long> activeBranchIdsDefaultFirst(Long companyId) {
        return branches.findActiveIdsDefaultFirst(companyId);
    }
}

