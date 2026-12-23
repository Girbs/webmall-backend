package com.webmall.shared.security;

import com.webmall.shared.exception.ForbiddenException;
import org.springframework.stereotype.Component;

/** Backend authorization checks for the customer API (the customer counterpart of {@link AccessPolicy}). */
@Component
public class CustomerAccessPolicy {

    public CustomerContext require(Permission permission) {
        CustomerContext context = CustomerContextHolder.require();
        if (!context.can(permission)) {
            throw new ForbiddenException("You do not have the permission: " + permission);
        }
        return context;
    }
}
