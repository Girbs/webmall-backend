package com.webmall.branch.service;

import com.webmall.branch.domain.Branch;
import com.webmall.branch.domain.BranchType;
import com.webmall.branch.domain.OperatingHours;
import com.webmall.branch.repository.BranchRepository;
import com.webmall.company.api.CompanyRegisteredEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalTime;

/**
 * Creates the default branch when a company registers. It runs synchronously inside the registration
 * transaction (plain @EventListener), so a company never exists without its default branch.
 */
@Component
public class DefaultBranchProvisioner {

    public static final String DEFAULT_BRANCH_CODE = "MAIN";

    private final BranchRepository branches;

    public DefaultBranchProvisioner(BranchRepository branches) {
        this.branches = branches;
    }

    @EventListener
    @Order(1)
    public void onCompanyRegistered(CompanyRegisteredEvent event) {
        Branch branch = new Branch();
        branch.setCompanyId(event.companyId());
        branch.setCode(DEFAULT_BRANCH_CODE);
        branch.setName(event.displayName() + " - Main Branch");
        branch.setType(BranchType.BRANCH);
        branch.setDefaultBranch(true);
        branch.setActive(true);
        branch.setEmail(event.email());
        branch.setPhone(event.phone());
        branch.setCountry(event.country());
        for (int day = 1; day <= 7; day++) {
            boolean weekend = day >= 6;
            branch.getOperatingHours().add(new OperatingHours(day, weekend,
                    weekend ? null : LocalTime.of(9, 0), weekend ? null : LocalTime.of(17, 0)));
        }
        branches.save(branch);
    }
}
