package com.webmall.branch.service;

import com.webmall.branch.api.BranchRequest;
import com.webmall.branch.api.OperatingHoursDto;
import com.webmall.branch.domain.Branch;
import com.webmall.branch.domain.BranchType;
import com.webmall.branch.repository.BranchRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.Set;

/** Business rules for the branch hierarchy and operating hours, kept apart from the CRUD orchestration. */
@Component
class BranchRules {

    private final BranchRepository branches;

    BranchRules(BranchRepository branches) {
        this.branches = branches;
    }

    /**
     * Branches never have a parent. A store or warehouse may sit under an active branch of the same company.
     * Returns the parent id to store (or null).
     */
    Long resolveParent(Long companyId, BranchType type, Long requestedParentId) {
        if (type == BranchType.BRANCH) {
            if (requestedParentId != null) {
                throw new BusinessRuleException("A branch cannot have a parent");
            }
            return null;
        }
        if (requestedParentId == null) {
            return null;
        }
        Branch parent = branches.findByIdAndCompanyId(requestedParentId, companyId)
                .orElseThrow(() -> new NotFoundException("Branch", requestedParentId));
        if (parent.getType() != BranchType.BRANCH) {
            throw new BusinessRuleException("A store or warehouse can only belong to a branch");
        }
        if (!parent.isActive()) {
            throw new BusinessRuleException("The parent branch is inactive");
        }
        return parent.getId();
    }

    void validateHours(BranchRequest request) {
        if (request.operatingHours() == null) {
            return;
        }
        Set<Integer> days = new HashSet<>();
        for (OperatingHoursDto h : request.operatingHours()) {
            if (!days.add(h.dayOfWeek())) {
                throw new BusinessRuleException("Operating hours are defined twice for day " + h.dayOfWeek());
            }
            boolean invalid = !h.closed()
                    && (h.opensAt() == null || h.closesAt() == null || !h.opensAt().isBefore(h.closesAt()));
            if (invalid) {
                throw new BusinessRuleException("Day " + h.dayOfWeek() + ": opening time must be before closing time");
            }
        }
    }

    boolean hasActiveChildren(Branch branch) {
        return branches.findByCompanyIdOrderByTypeAscNameAsc(branch.getCompanyId()).stream()
                .anyMatch(l -> branch.getId().equals(l.getParentId()) && l.isActive());
    }

    /** Rules for switching a branch on or off. */
    void checkStatusChange(Branch branch, boolean active) {
        if (!active && branch.isDefaultBranch()) {
            throw new BusinessRuleException("The default branch cannot be deactivated");
        }
        if (!active && branch.getType() == BranchType.BRANCH && hasActiveChildren(branch)) {
            throw new BusinessRuleException("Deactivate this branch's stores and warehouses first");
        }
        if (active && branch.getParentId() != null) {
            boolean parentActive = branches.findByIdAndCompanyId(branch.getParentId(), branch.getCompanyId())
                    .map(Branch::isActive).orElse(false);
            if (!parentActive) {
                throw new BusinessRuleException("Activate the parent branch first");
            }
        }
    }
}
