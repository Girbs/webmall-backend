package com.webmall.receiving.repository;

import com.webmall.receiving.domain.Reception;
import com.webmall.receiving.domain.ReceptionStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Tenant-scoped: every query takes the merchant id. */
public interface ReceptionRepository extends JpaRepository<Reception, Long> {

    Optional<Reception> findByIdAndMerchantId(Long id, Long merchantId);

    /** Serializes everything that changes one reception (posting, editing, cancelling). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reception r where r.id = :id and r.merchantId = :merchantId")
    Optional<Reception> findForUpdate(@Param("id") Long id, @Param("merchantId") Long merchantId);

    boolean existsByMerchantIdAndSupplierId(Long merchantId, Long supplierId);

    /** Null filters mean "any". The pattern is lower-cased LIKE over the reference and the purchase order. */
    @Query("select r from Reception r where r.merchantId = :merchantId and r.locationId in :locationIds "
            + "and (:locationId is null or r.locationId = :locationId) "
            + "and (:status is null or r.status = :status) "
            + "and (:supplierId is null or r.supplierId = :supplierId) "
            + "and (:includeDrafts = true or r.status <> com.webmall.receiving.domain.ReceptionStatus.DRAFT) "
            + "and (:openOnly = false or r.status in (com.webmall.receiving.domain.ReceptionStatus.PENDING, "
            + "com.webmall.receiving.domain.ReceptionStatus.PARTIALLY_RECEIVED)) "
            + "and (lower(r.reference) like :pattern or lower(coalesce(r.purchaseOrderRef, '')) like :pattern) "
            + "order by r.createdAt desc, r.id desc")
    Page<Reception> search(@Param("merchantId") Long merchantId, @Param("locationIds") Collection<Long> locationIds,
                           @Param("locationId") Long locationId, @Param("status") ReceptionStatus status,
                           @Param("supplierId") Long supplierId, @Param("pattern") String pattern,
                           @Param("includeDrafts") boolean includeDrafts, @Param("openOnly") boolean openOnly,
                           Pageable pageable);

    /**
     * Lines of open receptions that still expect units: [locationId, variantId, receptionId, reference, status,
     * units]. Open means confirmed with the supplier and not complete (pending or partly received).
     */
    @Query("select r.locationId, l.variantId, r.id, r.reference, r.status, "
            + "l.expectedQuantity - l.receivedQuantity - l.rejectedQuantity "
            + "from Reception r join r.lines l where r.merchantId = :merchantId and r.locationId in :locationIds "
            + "and r.status in (com.webmall.receiving.domain.ReceptionStatus.PENDING, "
            + "com.webmall.receiving.domain.ReceptionStatus.PARTIALLY_RECEIVED) "
            + "and l.expectedQuantity - l.receivedQuantity - l.rejectedQuantity > 0 "
            + "order by r.createdAt asc, r.id asc")
    List<Object[]> openLines(@Param("merchantId") Long merchantId,
                             @Param("locationIds") Collection<Long> locationIds);
}
