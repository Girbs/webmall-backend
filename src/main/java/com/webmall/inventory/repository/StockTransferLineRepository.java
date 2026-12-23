package com.webmall.inventory.repository;

import com.webmall.inventory.domain.StockTransferLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface StockTransferLineRepository extends JpaRepository<StockTransferLine, Long> {

    /** Quantity taken from each lot by transfers that are still in transit or already received (not cancelled ones). */
    @Query("select l.sourceStockId, sum(l.quantity) from StockTransferLine l where l.companyId = :companyId "
            + "and l.sourceStockId in :lotIds and l.transfer.status <> com.webmall.inventory.domain.TransferStatus.CANCELLED "
            + "group by l.sourceStockId")
    List<Object[]> outflowByLot(@Param("companyId") Long companyId, @Param("lotIds") Collection<Long> lotIds);
}
