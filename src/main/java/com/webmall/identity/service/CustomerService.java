package com.webmall.identity.service;

import com.webmall.identity.api.CustomerDtos.CustomerView;
import com.webmall.identity.api.CustomerDtos.RegisterCustomerRequest;
import com.webmall.identity.api.CustomerDtos.UpdateCustomerRequest;
import com.webmall.identity.domain.Customer;
import com.webmall.identity.domain.PermissionSet;
import com.webmall.identity.domain.User;
import com.webmall.identity.repository.CustomerRepository;
import com.webmall.identity.repository.PermissionSetRepository;
import com.webmall.identity.repository.UserRepository;
import com.webmall.identity.domain.PermissionDefinition;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.CustomerContext;
import com.webmall.shared.security.CustomerContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Shopper profiles belong to a single identity and never confer merchant permissions. */
@Service
public class CustomerService {

    private final CustomerRepository customers;
    private final UserRepository users;
    private final PermissionSetRepository permissionSets;

    public CustomerService(CustomerRepository customers, UserRepository users, PermissionSetRepository permissionSets) {
        this.customers = customers;
        this.users = users;
        this.permissionSets = permissionSets;
    }

    @Transactional
    public CustomerView register(RegisterCustomerRequest request) {
        String email = request.email().trim().toLowerCase(java.util.Locale.ROOT);
        Customer customer = createIfAbsent(email);
        if (customer == null) throw new BusinessRuleException("The email " + email + " is already registered");
        customer.getUser().setFullName(request.fullName());
        customer.getUser().setPhone(blankToNull(request.phone()));
        return toView(saveNew(customer));
    }

    Customer createIfAbsent(String email) {
        if (users.existsByEmailIgnoreCase(email)) return null;
        Customer customer = shopper();
        User person = new User();
        person.setEmail(email);
        customer.setUser(person);
        return customer;
    }

    Customer shopper() {
        PermissionSet standard = permissionSets.findByNameAndCustomFalse(PermissionSet.STANDARD_CUSTOMER)
                .orElseThrow(() -> new IllegalStateException(
                        "Permission set " + PermissionSet.STANDARD_CUSTOMER + " is missing; run the database migrations"));
        Customer customer = new Customer();
        customer.setPermissionSet(standard);
        return customer;
    }

    Customer saveNew(Customer customer) {
        users.save(customer.getUser());
        return customers.save(customer);
    }

    @Transactional(readOnly = true)
    public CustomerView current() {
        return toView(load(CustomerContextHolder.require()));
    }

    @Transactional
    public CustomerView update(UpdateCustomerRequest request) {
        Customer customer = load(CustomerContextHolder.require());
        if (!request.version().equals(customer.revision())) {
            throw new BusinessRuleException("Your profile was changed elsewhere. Reload and retry.");
        }
        customer.getUser().setFullName(request.fullName());
        if (customer.getUser().getFirstName().length() > 75 ||
                (customer.getUser().getLastName() != null && customer.getUser().getLastName().length() > 75))
            throw new BusinessRuleException("Names must be at most 75 characters each");
        customer.getUser().setPhone(blankToNull(request.phone()));
        return toView(customers.saveAndFlush(customer));
    }

    private Customer load(CustomerContext ctx) {
        return customers.findById(ctx.customerId()).orElseThrow(() -> new NotFoundException("Customer", ctx.customerId()));
    }

    static CustomerView toView(Customer c) {
        Set<String> permissions = c.getPermissionSet().getPermissions().stream()
                .filter(p -> p.getStatus() == RecordStatus.ACTIVE && p.getType() == PermissionDefinition.Type.CUSTOMER)
                .map(PermissionDefinition::getDeveloperName)
                .collect(Collectors.toCollection(TreeSet::new));
        return new CustomerView(c.getId(), c.getUser().getId(), c.getUser().getEmail(), c.getUser().getFullName(),
                c.getUser().getPhone(), c.getStatus(), permissions, c.getCreatedAt(), c.revision());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
