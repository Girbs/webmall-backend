package com.webmall.receiving.service;

import com.webmall.receiving.api.SupplierRequest;
import com.webmall.receiving.api.SupplierView;
import com.webmall.receiving.domain.Supplier;
import com.webmall.receiving.repository.SupplierRepository;
import com.webmall.shared.api.PageView;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/** Suppliers of one merchant: who the goods are bought from. Names are unique per merchant, ignoring case. */
@Service
public class SupplierService {

    private final SupplierRepository suppliers;
    private final AccessPolicy accessPolicy;

    public SupplierService(SupplierRepository suppliers, AccessPolicy accessPolicy) {
        this.suppliers = suppliers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public PageView<SupplierView> list(String search, boolean activeOnly, int page, int size) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_VIEW);
        String pattern = "%" + (search == null ? "" : search.trim().toLowerCase(Locale.ROOT)) + "%";
        int safeSize = Math.min(Math.max(size, 1), 100);
        Page<Supplier> found = suppliers.search(ctx.merchantId(), activeOnly, pattern,
                PageRequest.of(Math.max(page, 0), safeSize));
        return new PageView<>(found.getContent().stream().map(SupplierService::view).toList(), found.getNumber(),
                found.getSize(), found.getTotalElements(), found.getTotalPages());
    }

    @Transactional(readOnly = true)
    public SupplierView get(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.INVENTORY_VIEW);
        return view(load(ctx, id));
    }

    @Transactional
    public SupplierView create(SupplierRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.RECEPTION_MANAGE);
        String name = request.name().trim();
        if (suppliers.existsByMerchantIdAndNameIgnoreCase(ctx.merchantId(), name)) {
            throw new BusinessRuleException("A supplier named '" + name + "' already exists");
        }
        Supplier supplier = new Supplier(ctx.merchantId());
        apply(supplier, request);
        return view(suppliers.saveAndFlush(supplier));
    }

    @Transactional
    public SupplierView update(Long id, SupplierRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.RECEPTION_MANAGE);
        Supplier supplier = load(ctx, id);
        if (request.version() != null && !request.version().equals(supplier.getVersion())) {
            throw new BusinessRuleException("This supplier was changed by someone else. Reload it and try again.");
        }
        String name = request.name().trim();
        if (suppliers.existsByMerchantIdAndNameIgnoreCaseAndIdNot(ctx.merchantId(), name, id)) {
            throw new BusinessRuleException("A supplier named '" + name + "' already exists");
        }
        apply(supplier, request);
        return view(suppliers.saveAndFlush(supplier));
    }

    private Supplier load(MerchantContext ctx, Long id) {
        return suppliers.findByIdAndMerchantId(id, ctx.merchantId())
                .orElseThrow(() -> new NotFoundException("Supplier", id));
    }

    private static void apply(Supplier s, SupplierRequest r) {
        s.setName(r.name().trim());
        s.setContactName(ReceivingSupport.clean(r.contactName()));
        s.setEmail(ReceivingSupport.clean(r.email()));
        s.setPhone(ReceivingSupport.clean(r.phone()));
        s.setAddress(ReceivingSupport.clean(r.address()));
        s.setTaxId(ReceivingSupport.clean(r.taxId()));
        s.setPaymentTerms(ReceivingSupport.clean(r.paymentTerms()));
        s.setNotes(ReceivingSupport.clean(r.notes()));
        if (r.active() != null) {
            s.setActive(r.active());
        }
    }

    private static SupplierView view(Supplier s) {
        return new SupplierView(s.getId(), s.getName(), s.getContactName(), s.getEmail(), s.getPhone(),
                s.getAddress(), s.getTaxId(), s.getPaymentTerms(), s.getNotes(), s.isActive(), s.getCreatedAt(),
                s.getUpdatedAt(), s.getVersion());
    }
}
