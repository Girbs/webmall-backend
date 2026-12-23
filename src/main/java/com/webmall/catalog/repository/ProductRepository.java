package com.webmall.catalog.repository;

import com.webmall.catalog.domain.Product;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Every query is tenant-scoped: there is deliberately no finder that ignores companyId. */
public interface ProductRepository extends JpaRepository<Product, Long> {

    List<Product> findByCompanyIdOrderByNameAsc(Long companyId);

    List<Product> findByCompanyIdAndIdIn(Long companyId, Collection<Long> ids);

    Optional<Product> findByIdAndCompanyId(Long id, Long companyId);

    boolean existsByCompanyIdAndSkuIgnoreCase(Long companyId, String sku);
}
