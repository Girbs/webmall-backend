package com.webmall.inventory.repository;

import com.webmall.inventory.domain.StockAdjustmentItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface StockAdjustmentItemRepository extends JpaRepository<StockAdjustmentItem, Long> {

    /** Quantity that deficit adjustments took out of each lot. Adjustments are final, so all of them count. */
    @Query(value = """
            select stock_id, sum(quantity) from lot_outflow
            where company_id=:companyId and stock_id in (:lotIds) and movement='DEFICIT'
            group by stock_id
            """, nativeQuery = true)
    List<Object[]> deficitByLot(@Param("companyId") Long companyId, @Param("lotIds") Collection<Long> lotIds);
}
