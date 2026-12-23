package com.webmall.branch.service;

import com.webmall.branch.api.BranchRequest;
import com.webmall.branch.api.BranchView;
import com.webmall.branch.api.OperatingHoursDto;
import com.webmall.branch.domain.Branch;
import com.webmall.branch.repository.BranchRepository;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.webmall.branch.service.BranchMapper.applyDetails;
import static com.webmall.branch.service.BranchMapper.toView;

@Service
public class BranchService {

    private final BranchRepository branches;
    private final AccessPolicy accessPolicy;

    public BranchService(BranchRepository branches, AccessPolicy accessPolicy) {
        this.branches = branches;
        this.accessPolicy = accessPolicy;
    }

    /** Owners see every branch of the company; employees only the ones they are assigned to. */
    @Transactional(readOnly = true)
    public List<BranchView> list() {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.BRANCH_VIEW);
        List<Branch> found = ctx.isOwner()
                ? branches.findByCompanyIdOrderByTypeAscNameAsc(ctx.companyId())
                : branches.findByCompanyIdAndIdInOrderByTypeAscNameAsc(ctx.companyId(), ctx.branchIds());
        return found.stream().filter(b -> ctx.can(Permission.BRANCH_VIEW, b.getId())).map(BranchMapper::toView).toList();
    }

    @Transactional(readOnly = true)
    public BranchView get(Long id) {
        CompanyContext ctx = accessPolicy.requireBranchPermission(Permission.BRANCH_VIEW, id);
        return toView(load(ctx.companyId(), id));
    }

    @Transactional
    public BranchView create(BranchRequest request) {
        CompanyContext ctx = accessPolicy.requireCompanyPermission(Permission.BRANCH_CREATE);
        String code = request.code().trim().toUpperCase();
        if (branches.existsByCompanyIdAndCodeIgnoreCase(ctx.companyId(), code)) {
            throw new BusinessRuleException("Branch code '" + code + "' is already used");
        }
        validateHours(request);
        Branch branch = new Branch();
        branch.setCompanyId(ctx.companyId());
        branch.setCode(code);
        branch.setType(request.type());
        applyDetails(branch, request);
        return toView(branches.save(branch));
    }

    /** The code and the default flag are fixed after creation; everything else is editable. */
    @Transactional
    public BranchView update(Long id, BranchRequest request) {
        CompanyContext ctx = accessPolicy.requireBranchPermission(Permission.BRANCH_UPDATE, id);
        Branch branch = load(ctx.companyId(), id);
        if (request.version() == null || !request.version().equals(branch.getVersion())) {
            throw new BusinessRuleException("This branch was changed by someone else. Reload and retry.");
        }
        validateHours(request);
        branch.setType(request.type());
        applyDetails(branch, request);
        return toView(branches.saveAndFlush(branch));
    }

    @Transactional
    public BranchView setStatus(Long id, RecordStatus status) {
        CompanyContext ctx = accessPolicy.requireBranchPermission(Permission.BRANCH_STATUS, id);
        Branch branch = load(ctx.companyId(), id);
        if (status != RecordStatus.ACTIVE && branch.isDefaultBranch()) {
            throw new BusinessRuleException("The default branch cannot be deactivated");
        }
        branch.setStatus(status);
        return toView(branches.saveAndFlush(branch));
    }

    private Branch load(Long companyId, Long id) {
        return branches.findByIdAndCompanyId(id, companyId)
                .orElseThrow(() -> new NotFoundException("Branch", id));
    }

    private static void validateHours(BranchRequest request) {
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
}
