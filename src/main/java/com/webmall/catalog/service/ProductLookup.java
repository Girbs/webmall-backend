package com.webmall.catalog.service;

import com.webmall.catalog.domain.Product;

import java.util.Collection;
import java.util.Map;

/**
 * What the inventory, order and reception modules need from the catalog. They depend on this interface, not on the
 * catalog's repositories, and every lookup is filtered by company so one tenant cannot reach another's products.
 */
public interface ProductLookup {
    long directService(long company);

    /** The product of this company, or {@link com.webmall.shared.exception.NotFoundException}. */
    Product require(Long companyId, Long productId);

    /** Serialize new receipt drafts with tracking and configuration changes. */
    Map<Long, Product> receiving(Long companyId, Collection<Long> variantIds);

    /** The products of this company among the ids, by id; unknown or foreign ids are simply absent. */
    Map<Long, Product> byIds(Long companyId, Collection<Long> productIds);
}

