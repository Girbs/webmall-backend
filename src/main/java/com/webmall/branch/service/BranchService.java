package com.webmall.branch.service;

import com.webmall.branch.api.BranchRequest;
import com.webmall.branch.api.BranchView;
import com.webmall.branch.domain.Branch;
import com.webmall.branch.repository.BranchRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.webmall.branch.service.BranchMapper.applyDetails;
import static com.webmall.branch.service.BranchMapper.toView;

@Service
public class BranchService {

    private final BranchRepository branches;
    private final BranchRules rules;
    private final AccessPolicy accessPolicy;

    public BranchService(BranchRepository branches, BranchRules rules, AccessPolicy accessPolicy) {
        this.branches = branches;
        this.rules = rules;
        this.accessPolicy = accessPolicy;
    }

    /** Owners see every branch of the company; managers and staff only the ones they are assigned to. */
    @Transactional(readOnly = true)
    public List<BranchView> list() {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.BRANCH_VIEW);
        List<Branch> found = ctx.isOwner()
                ? branches.findByCompanyIdOrderByTypeAscNameAsc(ctx.companyId())
                : branches.findByCompanyIdAndIdInOrderByTypeAscNameAsc(ctx.companyId(), ctx.branchIds());
        return found.stream().map(BranchMapper::toView).toList();
    }

    @Transactional(readOnly = true)
    public BranchView get(Long id) {
        CompanyContext ctx = accessPolicy.requireBranchAccess(Permission.BRANCH_VIEW, id);
        return toView(load(ctx.companyId(), id));
    }

    @Transactional
    public BranchView create(BranchRequest request) {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.BRANCH_CREATE);
        String code = request.code().trim().toUpperCase();
        if (branches.existsByCompanyIdAndCodeIgnoreCase(ctx.companyId(), code)) {
            throw new BusinessRuleException("Branch code '" + code + "' is already used");
        }
        rules.validateHours(request);
        Branch branch = new Branch();
        branch.setCompanyId(ctx.companyId());
        branch.setCode(code);
        branch.setType(request.type());
        branch.setParentId(rules.resolveParent(ctx.companyId(), request.type(), request.parentId()));
        applyDetails(branch, request);
        return toView(branches.save(branch));
    }

    /** Type, code and default flag are fixed after creation; everything else is editable. */
    @Transactional
    public BranchView update(Long id, BranchRequest request) {
        CompanyContext ctx = accessPolicy.requireBranchAccess(Permission.BRANCH_UPDATE, id);
        Branch branch = load(ctx.companyId(), id);
        if (request.version() == null || !request.version().equals(branch.getVersion())) {
            throw new BusinessRuleException("This branch was changed by someone else. Reload and retry.");
        }
        rules.validateHours(request);
        if (ctx.isOwner()) {
            branch.setParentId(rules.resolveParent(ctx.companyId(), branch.getType(), request.parentId()));
        }
        applyDetails(branch, request);
        return toView(branches.saveAndFlush(branch));
    }

    @Transactional
    public BranchView setActive(Long id, boolean active) {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.BRANCH_STATUS);
        Branch branch = load(ctx.companyId(), id);
        rules.checkStatusChange(branch, active);
        branch.setActive(active);
        return toView(branches.saveAndFlush(branch));
    }

    private Branch load(Long companyId, Long id) {
        return branches.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new NotFoundException("Branch", id));
    }
}
