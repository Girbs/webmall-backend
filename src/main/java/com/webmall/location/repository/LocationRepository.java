package com.webmall.location.repository;

import com.webmall.location.domain.Location;
import com.webmall.location.domain.LocationType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Every query is tenant-scoped: there is deliberately no finder that ignores merchantId. */
public interface LocationRepository extends JpaRepository<Location, Long> {

    List<Location> findByMerchantIdOrderByTypeAscNameAsc(Long merchantId);

    List<Location> findByMerchantIdAndIdInOrderByTypeAscNameAsc(Long merchantId, Collection<Long> ids);

    Optional<Location> findByIdAndMerchantId(Long id, Long merchantId);

    boolean existsByMerchantIdAndCodeIgnoreCase(Long merchantId, String code);

    boolean existsByMerchantIdAndCodeIgnoreCaseAndIdNot(Long merchantId, String code, Long id);

    long countByMerchantIdAndTypeAndActiveTrue(Long merchantId, LocationType type);

    long countByParentId(Long parentId);
}
