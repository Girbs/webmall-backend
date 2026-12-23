package com.webmall.catalog.service;

import com.webmall.catalog.api.CatalogDtos.SupplierRequest;
import com.webmall.catalog.api.CatalogDtos.SupplierView;
import com.webmall.catalog.domain.Supplier;
import com.webmall.catalog.repository.SupplierRepository;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class SupplierService implements SupplierLookup {

    private final SupplierRepository suppliers;
    private final AccessPolicy accessPolicy;

    public SupplierService(SupplierRepository suppliers, AccessPolicy accessPolicy) {
        this.suppliers = suppliers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<SupplierView> list() {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.SUPPLIER_VIEW);
        return suppliers.findByCompanyIdOrderByNameAsc(ctx.companyId()).stream().map(SupplierService::toView).toList();
    }

    @Transactional
    public SupplierView create(SupplierRequest request) {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.SUPPLIER_MANAGE);
        String name = request.name().trim();
        if (suppliers.existsByCompanyIdAndNameIgnoreCase(ctx.companyId(), name)) {
            throw new BusinessRuleException("A supplier named '" + name + "' already exists");
        }
        Supplier supplier = new Supplier();
        supplier.setCompanyId(ctx.companyId());
        supplier.setName(name);
        apply(supplier, request);
        return toView(suppliers.save(supplier));
    }

    @Transactional
    public SupplierView update(Long id, SupplierRequest request) {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.SUPPLIER_MANAGE);
        Supplier supplier = load(ctx.companyId(), id);
        if (request.version() == null || !request.version().equals(supplier.getVersion())) {
            throw new BusinessRuleException("This supplier was changed by someone else. Reload and retry.");
        }
        String name = request.name().trim();
        if (suppliers.existsByCompanyIdAndNameIgnoreCaseAndIdNot(ctx.companyId(), name, id)) {
            throw new BusinessRuleException("A supplier named '" + name + "' already exists");
        }
        supplier.setName(name);
        apply(supplier, request);
        return toView(suppliers.saveAndFlush(supplier));
    }

    @Override
    @Transactional(readOnly = true)
    public Supplier require(Long companyId, Long supplierId) {
        return load(companyId, supplierId);
    }

    private Supplier load(Long companyId, Long id) {
        return suppliers.findByIdAndCompanyId(id, companyId).orElseThrow(() -> new NotFoundException("Supplier", id));
    }

    private void apply(Supplier s, SupplierRequest r) {
        s.setContactName(blank(r.contactName()));
        s.setEmail(blank(r.email()));
        s.setPhone(blank(r.phone()));
        s.setAddressLine1(blank(r.addressLine1()));
        s.setCity(blank(r.city()));
        s.setRegion(blank(r.region()));
        s.setCountry(blank(r.country()));
        s.setTaxId(blank(r.taxId()));
        s.setNotes(blank(r.notes()));
        s.setStatus(r.status() == null ? RecordStatus.ACTIVE : r.status());
    }

    static SupplierView toView(Supplier s) {
        return new SupplierView(s.getId(), s.getName(), s.getContactName(), s.getEmail(), s.getPhone(),
                s.getAddressLine1(), s.getCity(), s.getRegion(), s.getCountry(), s.getTaxId(), s.getNotes(),
                s.getStatus(), s.getUpdatedAt(), s.getVersion());
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
