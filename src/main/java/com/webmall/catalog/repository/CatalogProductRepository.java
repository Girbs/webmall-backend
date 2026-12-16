package com.webmall.catalog.repository;

import com.webmall.catalog.domain.CatalogProduct;
import com.webmall.catalog.domain.ProductStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/** Every query is tenant-scoped: there is deliberately no finder that ignores merchantId. */
public interface CatalogProductRepository extends JpaRepository<CatalogProduct, Long> {

    Optional<CatalogProduct> findByIdAndMerchantId(Long id, Long merchantId);

    /**
     * Filters: status and category (null = any) and a lower-cased LIKE pattern matched against the product name,
     * brand or any variant SKU. The pattern is never null ("%" matches everything), which keeps the SQL portable.
     */
    @Query("""
            select p from CatalogProduct p
            where p.merchantId = :merchantId
              and (:status is null or p.status = :status)
              and (:categoryId is null or p.categoryId = :categoryId)
              and (lower(p.name) like :pattern
                   or lower(coalesce(p.brand, '')) like :pattern
                   or exists (select 1 from Variant v where v.product = p and lower(v.sku) like :pattern))
            """)
    Page<CatalogProduct> search(@Param("merchantId") Long merchantId, @Param("status") ProductStatus status,
                         @Param("categoryId") Long categoryId, @Param("pattern") String pattern, Pageable pageable);

    long countByMerchantIdAndCategoryId(Long merchantId, Long categoryId);
}
