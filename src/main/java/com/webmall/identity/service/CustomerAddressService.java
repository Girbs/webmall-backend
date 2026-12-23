package com.webmall.identity.service;

import com.webmall.identity.api.CustomerDtos.AddressRequest;
import com.webmall.identity.api.CustomerDtos.AddressView;
import com.webmall.identity.domain.CustomerAddress;
import com.webmall.identity.repository.CustomerAddressRepository;
import com.webmall.identity.repository.CustomerRepository;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.CustomerAccessPolicy;
import com.webmall.shared.security.CustomerContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * The delivery addresses of the signed-in customer, and only theirs: every lookup is by the customer id of the
 * server-side context, so another customer's address is simply "not found". Exactly one active address is the default
 * (the first one becomes it). Changes lock the customer row so two requests can never leave two defaults.
 */
@Service
public class CustomerAddressService {

    private final CustomerAddressRepository addresses;
    private final CustomerRepository customers;
    private final CustomerAccessPolicy accessPolicy;

    public CustomerAddressService(CustomerAddressRepository addresses, CustomerRepository customers,
                                  CustomerAccessPolicy accessPolicy) {
        this.addresses = addresses;
        this.customers = customers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<AddressView> list() {
        CustomerContext ctx = accessPolicy.require(Permission.ORDER_PLACE);
        return addresses.findByCustomerIdOrderByDefaultAddressDescIdAsc(ctx.customerId()).stream()
                .map(CustomerAddressService::toView).toList();
    }

    @Transactional
    public AddressView create(AddressRequest request) {
        CustomerContext ctx = accessPolicy.require(Permission.ORDER_PLACE);
        customers.findForUpdate(ctx.customerId());
        CustomerAddress address = new CustomerAddress();
        address.setCustomerId(ctx.customerId());
        apply(address, request);
        boolean first = addresses.findByCustomerIdOrderByDefaultAddressDescIdAsc(ctx.customerId()).stream()
                .noneMatch(CustomerAddress::isActive);
        makeDefaultIfWanted(ctx, address, request.defaultAddress() || first);
        return toView(addresses.saveAndFlush(address));
    }

    @Transactional
    public AddressView update(Long id, AddressRequest request) {
        CustomerContext ctx = accessPolicy.require(Permission.ORDER_PLACE);
        customers.findForUpdate(ctx.customerId());
        CustomerAddress address = addresses.findByIdAndCustomerId(id, ctx.customerId())
                .orElseThrow(() -> new NotFoundException("Address", id));
        if (request.version() == null || !request.version().equals(address.getVersion())) {
            throw new BusinessRuleException("This address was changed elsewhere. Reload and retry.");
        }
        boolean wasDefault = address.isDefaultAddress();
        apply(address, request);
        if (!address.isActive()) {
            address.setDefaultAddress(false);
        }
        makeDefaultIfWanted(ctx, address, address.isActive() && (request.defaultAddress() || wasDefault));
        addresses.saveAndFlush(address);
        promoteWhenNoDefault(ctx);
        return toView(address);
    }

    /** Sets the default flag; choosing this address as default clears it on the others (the customer row is locked). */
    private void makeDefaultIfWanted(CustomerContext ctx, CustomerAddress address, boolean wanted) {
        if (!wanted) {
            address.setDefaultAddress(false);
            return;
        }
        for (CustomerAddress other : addresses.findByCustomerIdOrderByDefaultAddressDescIdAsc(ctx.customerId())) {
            if (other.isDefaultAddress() && !other.getId().equals(address.getId())) {
                other.setDefaultAddress(false);
                addresses.saveAndFlush(other);
            }
        }
        address.setDefaultAddress(true);
    }

    /** Deactivating the default address hands the flag to the oldest active one, so a shopper always has a default. */
    private void promoteWhenNoDefault(CustomerContext ctx) {
        List<CustomerAddress> all = addresses.findByCustomerIdOrderByDefaultAddressDescIdAsc(ctx.customerId());
        if (all.stream().noneMatch(CustomerAddress::isDefaultAddress)) {
            all.stream().filter(CustomerAddress::isActive).findFirst().ifPresent(a -> {
                a.setDefaultAddress(true);
                addresses.saveAndFlush(a);
            });
        }
    }

    private static void apply(CustomerAddress a, AddressRequest r) {
        a.setLabel(r.label().trim());
        a.setRecipientName(r.recipientName().trim());
        a.setPhone(blankToNull(r.phone()));
        a.setAddressLine1(r.addressLine1().trim());
        a.setAddressLine2(blankToNull(r.addressLine2()));
        a.setCity(r.city().trim());
        a.setRegion(blankToNull(r.region()));
        a.setPostalCode(r.postalCode().trim());
        a.setCountry(r.country());
        a.setStatus(r.status() == null ? RecordStatus.ACTIVE : r.status());
    }

    static AddressView toView(CustomerAddress a) {
        return new AddressView(a.getId(), a.getLabel(), a.getRecipientName(), a.getPhone(), a.getAddressLine1(),
                a.getAddressLine2(), a.getCity(), a.getRegion(), a.getPostalCode(), a.getCountry(),
                a.isDefaultAddress(), a.getStatus(), a.getUpdatedAt(), a.getVersion());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
