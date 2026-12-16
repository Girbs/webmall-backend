package com.webmall.identity.service;

import com.webmall.identity.domain.MerchantUser;
import com.webmall.identity.repository.MerchantUserRepository;
import com.webmall.merchant.api.MerchantRegisteredEvent;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.security.Role;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Creates the owner account inside the merchant-registration transaction. */
@Component
public class OwnerProvisioner {

    private final MerchantUserRepository users;

    public OwnerProvisioner(MerchantUserRepository users) {
        this.users = users;
    }

    @EventListener
    @Order(2)
    public void onMerchantRegistered(MerchantRegisteredEvent event) {
        if (users.existsByEmailIgnoreCase(event.ownerEmail())) {
            throw new BusinessRuleException("The email " + event.ownerEmail() + " is already registered");
        }
        MerchantUser owner = new MerchantUser();
        owner.setMerchantId(event.merchantId());
        owner.setEmail(event.ownerEmail());
        owner.setFullName(event.ownerFullName());
        owner.setRole(Role.OWNER);
        owner.setActive(true);
        users.save(owner);
    }
}
