package com.webmall.inventory.service;

import com.webmall.branch.api.BranchLookup;
import com.webmall.inventory.domain.CountStatus;
import com.webmall.inventory.repository.StockCountRepository;
import com.webmall.shared.exception.BusinessRuleException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The gate every stock movement passes through (a reception posting, a transfer, later a sale or a shipment). It takes
 * the branch's shared lock and refuses to move stock while a count is open there. The two rules together keep a count
 * honest: a count start waits for the movements already in flight, and no movement starts until the count is closed, so
 * the snapshot is still the truth when the stock is balanced.
 *
 * Lock order everywhere is: the document, then the branch (here), then the stock lots.
 */
@Component
public class BranchStockGuard {

    private final BranchLookup branches;
    private final StockCountRepository counts;

    public BranchStockGuard(BranchLookup branches, StockCountRepository counts) {
        this.branches = branches;
        this.counts = counts;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enter(Long companyId, Long branchId) {
        if (!tryEnter(companyId, branchId)) {
            throw new BusinessRuleException("This branch is being counted: stock cannot move until the count is balanced or cancelled");
        }
    }

    /** Like {@link #enter} but answers false instead of failing, for callers that may use another branch. */
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean tryEnter(Long companyId, Long branchId) {
        branches.lockForStockMovement(companyId, branchId);
        return !counts.existsByCompanyIdAndBranchIdAndStatus(companyId, branchId, CountStatus.OPEN);
    }
}
