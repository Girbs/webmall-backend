package com.webmall.identity.service;

import com.webmall.company.api.CompanyRegisteredEvent;
import com.webmall.identity.domain.CompanyUser;
import com.webmall.identity.domain.PermissionSet;
import com.webmall.identity.domain.User;
import com.webmall.identity.repository.CompanyUserRepository;
import com.webmall.identity.repository.PermissionSetRepository;
import com.webmall.identity.repository.UserRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.security.Role;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Creates the owner (the person and their OWNER membership of the new company) inside the registration transaction. */
@Component
public class OwnerProvisioner {

    private final UserRepository people;
    private final CompanyUserRepository memberships;
    private final PermissionSetRepository permissionSets;

    public OwnerProvisioner(UserRepository people, CompanyUserRepository memberships,
                            PermissionSetRepository permissionSets) {
        this.people = people;
        this.memberships = memberships;
        this.permissionSets = permissionSets;
    }

    @EventListener
    @Order(2)
    public void onCompanyRegistered(CompanyRegisteredEvent event) {
        if (people.existsByEmailIgnoreCase(event.ownerEmail())) {
            throw new BusinessRuleException("The email " + event.ownerEmail() + " is already registered");
        }
        PermissionSet ownerSet = permissionSets.findByCode(Role.OWNER.permissionSetCode())
                .orElseThrow(() -> new IllegalStateException(
                        "Permission set " + Role.OWNER.permissionSetCode() + " is missing; run the database migrations"));

        User person = new User();
        person.setEmail(event.ownerEmail());
        person.setFullName(event.ownerFullName());
        person = people.save(person);

        CompanyUser owner = new CompanyUser();
        owner.setUser(person);
        owner.setCompanyId(event.companyId());
        owner.setPermissionSet(ownerSet);
        owner.setActive(true);
        memberships.save(owner);
    }
}
