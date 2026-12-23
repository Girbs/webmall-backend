package com.webmall.branch.service;

import com.webmall.branch.api.BranchLookup;
import com.webmall.branch.domain.Branch;
import com.webmall.branch.repository.BranchRepository;
import org.springframework.stereotype.Service;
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
}
