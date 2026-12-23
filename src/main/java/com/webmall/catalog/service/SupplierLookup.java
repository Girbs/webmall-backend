package com.webmall.catalog.service;

import com.webmall.catalog.domain.Supplier;

/** What the reception module needs from the suppliers; always filtered by company. */
public interface SupplierLookup {

    /** The supplier of this company, or {@link com.webmall.shared.exception.NotFoundException}. */
    Supplier require(Long companyId, Long supplierId);
}
