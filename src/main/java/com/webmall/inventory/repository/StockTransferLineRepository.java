package com.webmall.inventory.repository;

import com.webmall.inventory.domain.StockTransferLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface StockTransferLineRepository extends JpaRepository<StockTransferLine, Long> {

    /** Quantity taken from each lot by transfers that are still in transit or already received (not cancelled ones). */
    @Query(value = """
            select stock_id, sum(quantity) from lot_outflow
            where company_id=:companyId and stock_id in (:lotIds) and movement='TRANSFER'
            group by stock_id
            """, nativeQuery = true)
    List<Object[]> outflowByLot(@Param("companyId") Long companyId, @Param("lotIds") Collection<Long> lotIds);
}
