package com.webmall.receiving.repository;

import com.webmall.receiving.domain.Supplier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface SupplierRepository extends JpaRepository<Supplier, Long> {

    Optional<Supplier> findByIdAndMerchantId(Long id, Long merchantId);

    List<Supplier> findByMerchantIdAndIdIn(Long merchantId, Collection<Long> ids);

    boolean existsByMerchantIdAndNameIgnoreCase(Long merchantId, String name);

    boolean existsByMerchantIdAndNameIgnoreCaseAndIdNot(Long merchantId, String name, Long id);

    /** Lower-cased LIKE pattern over name, contact and e-mail ("%" matches everything). */
    @Query("select s from Supplier s where s.merchantId = :merchantId and (:activeOnly = false or s.active = true) "
            + "and (lower(s.name) like :pattern or lower(coalesce(s.contactName, '')) like :pattern "
            + "or lower(coalesce(s.email, '')) like :pattern) order by lower(s.name) asc, s.id asc")
    Page<Supplier> search(@Param("merchantId") Long merchantId, @Param("activeOnly") boolean activeOnly,
                          @Param("pattern") String pattern, Pageable pageable);
}
