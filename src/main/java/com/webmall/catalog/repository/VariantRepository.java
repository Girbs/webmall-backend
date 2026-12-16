package com.webmall.catalog.repository;

import com.webmall.catalog.domain.Variant;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface VariantRepository extends JpaRepository<Variant, Long> {

    /** SKU lookup used to reject duplicates inside one merchant (other merchants may reuse a SKU). */
    Optional<Variant> findByMerchantIdAndSkuIgnoreCase(Long merchantId, String sku);

    Optional<Variant> findByIdAndMerchantId(Long id, Long merchantId);

    List<Variant> findByMerchantIdAndIdIn(Long merchantId, Collection<Long> ids);

    /** Lower-cased LIKE pattern over the product name, brand and the variant SKU ("%" matches everything). */
    @Query("""
            select v from Variant v join fetch v.product p
            where v.merchantId = :merchantId
              and (lower(p.name) like :pattern
                   or lower(coalesce(p.brand, '')) like :pattern
                   or lower(v.sku) like :pattern)
            order by p.name asc, v.position asc, v.id asc
            """)
    List<Variant> search(@Param("merchantId") Long merchantId, @Param("pattern") String pattern, Pageable pageable);

    @Query("""
            select v.id from Variant v join v.product p
            where v.merchantId = :merchantId
              and (:categoryId is null or p.categoryId = :categoryId)
              and (:productId is null or p.id = :productId)
              and (lower(p.name) like :pattern
                   or lower(coalesce(p.brand, '')) like :pattern
                   or lower(v.sku) like :pattern)
            """)
    List<Long> findIds(@Param("merchantId") Long merchantId, @Param("categoryId") Long categoryId,
                       @Param("productId") Long productId, @Param("pattern") String pattern);

    @Query("""
            select count(v) from Variant v
            where v.merchantId = :merchantId
              and (lower(v.product.name) like :pattern
                   or lower(coalesce(v.product.brand, '')) like :pattern
                   or lower(v.sku) like :pattern)
            """)
    long countSearch(@Param("merchantId") Long merchantId, @Param("pattern") String pattern);
}
