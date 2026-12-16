package com.webmall.catalog.api;

import com.webmall.shared.api.PageView;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Read-only facade other modules (stock, orders, pos, ...) use to look at the catalog, so they depend on this
 * interface instead of the catalog module's entities or repositories. Every method is scoped to one merchant.
 */
public interface CatalogLookup {

    Optional<VariantRef> findVariant(Long merchantId, Long variantId);

    /** Unknown ids (or ids of another merchant) are simply missing from the result. */
    List<VariantRef> findVariants(Long merchantId, Collection<Long> variantIds);

    /** Selling prices and declared costs; unknown ids (or ids of another merchant) are missing from the result. */
    List<VariantPricing> findPricing(Long merchantId, Collection<Long> variantIds);

    /**
     * Ids of the variants matching the filters (null = any): text over product name, brand and SKU, the product's
     * category, or one product. Used by stock screens to filter in the database instead of in memory.
     */
    List<Long> findVariantIds(Long merchantId, String text, Long categoryId, Long productId);

    /** Variants whose product name, brand or SKU contains the text (blank = all), ordered by product then position. */
    PageView<VariantRef> searchVariants(Long merchantId, String text, int page, int size);
}
