package com.webmall.identity.service;

import com.webmall.identity.api.CustomerLookup;
import com.webmall.identity.domain.Customer;
import com.webmall.identity.domain.CustomerAddress;
import com.webmall.identity.repository.CustomerAddressRepository;
import com.webmall.identity.repository.CustomerRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

/** {@link CustomerLookup} implementation: every address lookup goes through its owner. */
@Service
public class CustomerLookupService implements CustomerLookup {

    private final CustomerRepository customers;
    private final CustomerAddressRepository addresses;

    public CustomerLookupService(CustomerRepository customers, CustomerAddressRepository addresses) {
        this.customers = customers;
        this.addresses = addresses;
    }

    @Override
    @Transactional(readOnly = true)
    public AddressSnapshot activeAddress(Long customerId, Long addressId) {
        CustomerAddress a = addresses.findByIdAndCustomerId(addressId, customerId)
                .orElseThrow(() -> new NotFoundException("Address", addressId));
        if (!a.isActive()) {
            throw new BusinessRuleException("The delivery address '" + a.getLabel() + "' is inactive");
        }
        return new AddressSnapshot(a.getId(), a.getRecipientName(), a.getPhone(), a.getAddressLine1(),
                a.getAddressLine2(), a.getCity(), a.getRegion(), a.getPostalCode(), a.getCountry());
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, CustomerSummary> summaries(Collection<Long> customerIds) {
        if (customerIds.isEmpty()) {
            return Map.of();
        }
        return customers.findAllById(customerIds).stream()
                .collect(Collectors.toMap(Customer::getId, c -> c.getContactName() != null
                        ? new CustomerSummary(c.getId(), c.getContactName(), null, null)
                        : new CustomerSummary(c.getId(),
                        c.getUser().getFullName(), c.getUser().getEmail(), c.getUser().getPhone())));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockForOrdering(Long customerId) {
        customers.findForUpdate(customerId).orElseThrow(() -> new NotFoundException("Customer", customerId));
    }

    private static final String OWN_COMPANY = "You cannot place an order with the company you work for.";

    @Override
    @Transactional(readOnly = true)
    public void requireNotTeamOf(Long customerId, Long companyId) {
        if (customerId != null && companyId != null && customers.teamMemberships(customerId, companyId) > 0) {
            throw new BusinessRuleException(OWN_COMPANY);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public void requireNotTeamOf(String email, Long companyId) {
        if (email != null && !email.isBlank() && companyId != null
                && customers.teamMembershipsByEmail(email.trim(), companyId) > 0) {
            throw new BusinessRuleException(OWN_COMPANY);
        }
    }
}
