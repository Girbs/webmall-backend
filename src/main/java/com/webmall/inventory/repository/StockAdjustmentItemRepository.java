package com.webmall.inventory.repository;

import com.webmall.inventory.domain.StockAdjustmentItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface StockAdjustmentItemRepository extends JpaRepository<StockAdjustmentItem, Long> {

    /** Quantity that deficit adjustments took out of each lot. Adjustments are final, so all of them count. */
    @Query("select i.sourceStockId, sum(i.quantity) from StockAdjustmentItem i where i.companyId = :companyId "
            + "and i.kind = com.webmall.inventory.domain.AdjustmentKind.DEFICIT and i.sourceStockId in :lotIds "
            + "group by i.sourceStockId")
    List<Object[]> deficitByLot(@Param("companyId") Long companyId, @Param("lotIds") Collection<Long> lotIds);
}
