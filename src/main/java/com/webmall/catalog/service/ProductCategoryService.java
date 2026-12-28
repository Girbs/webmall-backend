package com.webmall.catalog.service;

import com.webmall.catalog.api.CatalogDtos.CategoryView;
import com.webmall.catalog.repository.ProductCategoryRepository;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Read-only access to the global category tree: companies classify products with it but never change it. */
@Service
public class ProductCategoryService {

    private final ProductCategoryRepository categories;
    private final AccessPolicy accessPolicy;

    public ProductCategoryService(ProductCategoryRepository categories, AccessPolicy accessPolicy) {
        this.categories = categories;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<CategoryView> list() {
        accessPolicy.requirePermission(Permission.PRODUCT_VIEW);
        return categories.findAllByCategoryTypeOrderBySortOrderAscNameAsc("PRODUCT").stream()
                .filter(c -> c.getStatus() == RecordStatus.ACTIVE)
                .map(c -> new CategoryView(c.getId(), c.getParentId(), c.getName(), c.getSlug(), c.getSortOrder()))
                .toList();
    }
}
