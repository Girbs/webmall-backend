package com.webmall.stock.repository;

import com.webmall.stock.domain.MovementType;
import com.webmall.stock.domain.StockMovement;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/** Append-only history. Tenant-scoped and limited to the locations the caller may see. */
public interface StockMovementRepository extends JpaRepository<StockMovement, Long> {

    /** Null filters mean "any". Newest first. */
    @Query("select m from StockMovement m where m.merchantId = :merchantId and m.locationId in :locationIds "
            + "and (:variantId is null or m.variantId = :variantId) "
            + "and (:locationId is null or m.locationId = :locationId) "
            + "and (:type is null or m.type = :type) "
            + "order by m.createdAt desc, m.id desc")
    Page<StockMovement> history(@Param("merchantId") Long merchantId, @Param("locationIds") Collection<Long> locationIds,
                                @Param("locationId") Long locationId, @Param("variantId") Long variantId,
                                @Param("type") MovementType type, Pageable pageable);

    /**
     * Sums of the history per location, variant, type and reason: [locationId, variantId, type, reason, units].
     * The overview derives its cumulative counters (received, sold, damaged, returned) from these, so they always
     * agree with the ledger.
     */
    @Query("select m.locationId, m.variantId, m.type, m.reason, sum(m.quantityChange) from StockMovement m "
            + "where m.merchantId = :merchantId and m.locationId in :locationIds and m.variantId in :variantIds "
            + "group by m.locationId, m.variantId, m.type, m.reason")
    List<Object[]> ledgerTotals(@Param("merchantId") Long merchantId, @Param("locationIds") Collection<Long> locationIds,
                                @Param("variantIds") Collection<Long> variantIds);
}
