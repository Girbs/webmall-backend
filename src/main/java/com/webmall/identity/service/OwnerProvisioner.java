package com.webmall.identity.service;

import com.webmall.company.api.CompanyRegisteredEvent;
import com.webmall.identity.domain.CompanyUser;
import com.webmall.identity.domain.PermissionSet;
import com.webmall.identity.domain.User;
import com.webmall.identity.repository.CompanyUserRepository;
import com.webmall.identity.repository.PermissionSetRepository;
import com.webmall.identity.repository.UserRepository;
import com.webmall.shared.exception.BusinessRuleException;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Creates the initial user and their CompanyUser membership, holding the global Standard Company Owner permission
 * set, inside the registration transaction. The activation token is issued right after by {@link AccessLinkService}.
 */
@Component
public class OwnerProvisioner {

    private final UserRepository users;
    private final CompanyUserRepository memberships;
    private final PermissionSetRepository permissionSets;

    public OwnerProvisioner(UserRepository users, CompanyUserRepository memberships,
                            PermissionSetRepository permissionSets) {
        this.users = users;
        this.memberships = memberships;
        this.permissionSets = permissionSets;
    }

    @EventListener
    @Order(2)
    public void onCompanyRegistered(CompanyRegisteredEvent event) {
        if (users.existsByEmailIgnoreCase(event.ownerEmail())) {
            throw new BusinessRuleException("The email " + event.ownerEmail() + " is already registered");
        }
        PermissionSet ownerSet = permissionSets.findByNameAndCustomFalse(PermissionSet.STANDARD_COMPANY_OWNER)
                .orElseThrow(() -> new IllegalStateException(
                        "Permission set " + PermissionSet.STANDARD_COMPANY_OWNER + " is missing; run the database migrations"));

        User user = new User();
        user.setEmail(event.ownerEmail());
        user.setFullName(event.ownerFullName());
        user = users.save(user);

        CompanyUser owner = new CompanyUser();
        owner.setUser(user);
        owner.setCompanyId(event.companyId());
        owner.setPermissionSet(ownerSet);
        memberships.save(owner);
    }
}
