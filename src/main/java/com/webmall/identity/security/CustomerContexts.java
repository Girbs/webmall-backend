package com.webmall.identity.security;

import com.webmall.identity.domain.Customer;
import com.webmall.identity.domain.PermissionDefinition;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.security.CustomerContext;
import com.webmall.shared.security.Permission;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Builds the server-side {@link CustomerContext} of a customer from the database. Only ACTIVE permissions of type
 * CUSTOMER count, so a merchant permission can never reach a customer even if someone stored one in their set.
 */
public final class CustomerContexts {

    private CustomerContexts() {
    }

    /** The context of an ACTIVE customer; empty when the customer, the person or the permission set is inactive. */
    public static Optional<CustomerContext> of(Customer customer) {
        if (customer.getUser() == null || !customer.isActive() || customer.getUser().getStatus() != RecordStatus.ACTIVE
                || customer.getPermissionSet().getStatus() != RecordStatus.ACTIVE) {
            return Optional.empty();
        }
        Set<Permission> permissions = customer.getPermissionSet().getPermissions().stream()
                .filter(p -> p.getStatus() == RecordStatus.ACTIVE && p.getType() == PermissionDefinition.Type.CUSTOMER)
                .map(p -> Permission.fromDeveloperName(p.getDeveloperName()))
                .flatMap(Optional::stream)
                .collect(Collectors.toSet());
        return Optional.of(new CustomerContext(customer.getUser().getId(), customer.getId(),
                customer.getUser().getEmail(), customer.getUser().getFullName(), permissions));
    }
}