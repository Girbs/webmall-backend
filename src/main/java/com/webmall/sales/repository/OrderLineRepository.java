package com.webmall.sales.repository;

import com.webmall.sales.domain.OrderLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface OrderLineRepository extends JpaRepository<OrderLine, Long> {

    /** Quantity reserved from each lot by orders that are not cancelled (shipping does not change it: it already left). */
    @Query("select l.stockId, sum(l.quantity) from OrderLine l where l.companyId = :companyId "
            + "and l.stockId in :lotIds and l.order.status <> com.webmall.sales.domain.OrderStatus.CANCELLED "
            + "group by l.stockId")
    List<Object[]> outflowByLot(@Param("companyId") Long companyId, @Param("lotIds") Collection<Long> lotIds);
}
