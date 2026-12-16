package com.webmall.stock.repository;

import com.webmall.stock.domain.StockLevel;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Every query is tenant-scoped: there is deliberately no finder that ignores merchantId. */
public interface StockLevelRepository extends JpaRepository<StockLevel, Long> {

    /** Row lock: concurrent changes to the same location/variant wait for each other instead of overwriting. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from StockLevel s where s.merchantId = :merchantId and s.locationId = :locationId "
            + "and s.variantId = :variantId")
    Optional<StockLevel> findForUpdate(@Param("merchantId") Long merchantId, @Param("locationId") Long locationId,
                                       @Param("variantId") Long variantId);

    Optional<StockLevel> findByMerchantIdAndLocationIdAndVariantId(Long merchantId, Long locationId, Long variantId);

    /**
     * Creates the row (quantity 0) unless it exists. SELECT ... FOR UPDATE cannot lock a row that is not there yet,
     * so without this two first-time writers would both insert and one would hit the unique index. A concurrent
     * insert of the same key waits for the other transaction and then does nothing, so nobody fails.
     */
    @Modifying
    @Query(value = "insert into stock_level (merchant_id, location_id, variant_id, quantity, reserved_quantity, "
            + "avg_unit_cost, created_at, updated_at, created_by, updated_by, version) values (:merchantId, "
            + ":locationId, :variantId, 0, 0, 0, current_timestamp, current_timestamp, :by, :by, 0) "
            + "on conflict do nothing", nativeQuery = true)
    int insertIfAbsent(@Param("merchantId") Long merchantId, @Param("locationId") Long locationId,
                       @Param("variantId") Long variantId, @Param("by") String by);

    List<StockLevel> findByMerchantIdAndLocationIdIn(Long merchantId, Collection<Long> locationIds);

    List<StockLevel> findByMerchantIdAndLocationIdAndVariantIdIn(Long merchantId, Long locationId,
                                                                 Collection<Long> variantIds);

    /**
     * Rows of the given locations. {@code filterVariants} false ignores {@code variantIds} (pass any non-empty list).
     * {@code status}: ALL, OUT (nothing available), LOW (available but at or below the alert level), IN (available
     * and above the alert level or no alert level) or ATTENTION (at or below the alert level, out included).
     */
    @Query("select s from StockLevel s where s.merchantId = :merchantId and s.locationId in :locationIds "
            + "and (:filterVariants = false or s.variantId in :variantIds) and ("
            + ":status = 'ALL' "
            + "or (:status = 'OUT' and s.quantity - s.reservedQuantity <= 0) "
            + "or (:status = 'LOW' and s.quantity - s.reservedQuantity > 0 and s.reorderLevel is not null "
            + "and s.quantity - s.reservedQuantity <= s.reorderLevel) "
            + "or (:status = 'IN' and s.quantity - s.reservedQuantity > 0 and (s.reorderLevel is null "
            + "or s.quantity - s.reservedQuantity > s.reorderLevel)) "
            + "or (:status = 'ATTENTION' and s.reorderLevel is not null "
            + "and s.quantity - s.reservedQuantity <= s.reorderLevel))")
    List<StockLevel> filter(@Param("merchantId") Long merchantId, @Param("locationIds") Collection<Long> locationIds,
                            @Param("filterVariants") boolean filterVariants,
                            @Param("variantIds") Collection<Long> variantIds, @Param("status") String status);

    /** Stock value per location: [locationId, items with stock, units on hand, value at average cost]. */
    @Query("select s.locationId, count(s), sum(s.quantity), sum(s.quantity * s.avgUnitCost) from StockLevel s "
            + "where s.merchantId = :merchantId and s.locationId in :locationIds and s.quantity > 0 "
            + "group by s.locationId")
    List<Object[]> valuation(@Param("merchantId") Long merchantId, @Param("locationIds") Collection<Long> locationIds);

    /** Levels at or below their alert level (only where a level is set), emptiest first. */
    @Query("select s from StockLevel s where s.merchantId = :merchantId and s.locationId in :locationIds "
            + "and s.reorderLevel is not null and s.quantity - s.reservedQuantity <= s.reorderLevel "
            + "order by s.quantity - s.reservedQuantity asc, s.id asc")
    List<StockLevel> findLow(@Param("merchantId") Long merchantId, @Param("locationIds") Collection<Long> locationIds);

    /** Total units of each variant across the given locations, for the product-level view. */
    @Query("select s.variantId, sum(s.quantity) from StockLevel s where s.merchantId = :merchantId "
            + "and s.locationId in :locationIds and s.variantId in :variantIds group by s.variantId")
    List<Object[]> totalsByVariant(@Param("merchantId") Long merchantId,
                                   @Param("locationIds") Collection<Long> locationIds,
                                   @Param("variantIds") Collection<Long> variantIds);
}

