package com.webmall.catalog.repository;

import com.webmall.catalog.domain.ProductCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** The category tree is global (no company), so these finders are intentionally not tenant-scoped. */
public interface ProductCategoryRepository extends JpaRepository<ProductCategory, Long> {

    List<ProductCategory> findAllByCategoryTypeOrderBySortOrderAscNameAsc(String type);
    boolean existsByIdAndCategoryType(Long id, String type);
}
