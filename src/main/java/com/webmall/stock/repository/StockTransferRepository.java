package com.webmall.stock.repository;

import com.webmall.stock.domain.StockTransfer;
import com.webmall.stock.domain.TransferStatus;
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

/** Tenant-scoped, and limited to transfers that touch a location the caller may see. */
public interface StockTransferRepository extends JpaRepository<StockTransfer, Long> {

    Optional<StockTransfer> findByIdAndMerchantId(Long id, Long merchantId);

    /** Locks the document so two people cannot receive or cancel the same transfer at once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from StockTransfer t where t.id = :id and t.merchantId = :merchantId")
    Optional<StockTransfer> findForUpdate(@Param("id") Long id, @Param("merchantId") Long merchantId);

    @Query("select t from StockTransfer t where t.merchantId = :merchantId "
            + "and (t.fromLocationId in :locationIds or t.toLocationId in :locationIds) "
            + "and (:status is null or t.status = :status) order by t.dispatchedAt desc, t.id desc")
    Page<StockTransfer> search(@Param("merchantId") Long merchantId, @Param("locationIds") Collection<Long> locationIds,
                               @Param("status") TransferStatus status, Pageable pageable);

    /** Units still travelling to each (location, variant): [locationId, variantId, units]. */
    @Query("select t.toLocationId, l.variantId, sum(l.quantity) from StockTransfer t join t.lines l "
            + "where t.merchantId = :merchantId and t.status = com.webmall.stock.domain.TransferStatus.DISPATCHED "
            + "and t.toLocationId in :locationIds group by t.toLocationId, l.variantId")
    List<Object[]> inTransit(@Param("merchantId") Long merchantId, @Param("locationIds") Collection<Long> locationIds);
}
