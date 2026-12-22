package com.webmall.branch.service;

import com.webmall.branch.api.BranchLookup;
import com.webmall.branch.api.BranchView;
import com.webmall.branch.repository.BranchRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** {@link BranchLookup} implementation: always filters by company, so other modules cannot cross tenants. */
@Service
@Transactional(readOnly = true)
public class BranchLookupService implements BranchLookup {

    private final BranchRepository branches;

    public BranchLookupService(BranchRepository branches) {
        this.branches = branches;
    }

    @Override
    public Optional<BranchView> find(Long companyId, Long branchId) {
        return branches.findByIdAndCompanyId(branchId, companyId).map(BranchMapper::toView);
    }

    @Override
    public List<BranchView> findAll(Long companyId, Collection<Long> branchIds) {
        if (branchIds.isEmpty()) {
            return List.of();
        }
        return branches.findByCompanyIdAndIdInOrderByTypeAscNameAsc(companyId, branchIds).stream()
                .map(BranchMapper::toView).toList();
    }

    @Override
    public List<BranchView> findByCompany(Long companyId) {
        return branches.findByCompanyIdOrderByTypeAscNameAsc(companyId).stream()
                .map(BranchMapper::toView).toList();
    }

    @Override
    public boolean isActive(Long companyId, Long branchId) {
        return branches.findByIdAndCompanyId(branchId, companyId)
                .map(l -> l.isActive()).orElse(false);
    }
}
