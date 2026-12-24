package com.webmall.sales.repository;

import com.webmall.sales.domain.OrderLine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface OrderLineRepository extends JpaRepository<OrderLine, Long> {

    // Group per allocation before summing by lot so split shipments never repeat the ordered quantity.
    @Query("""
            select l.stockId, l.quantity, sum(s.quantity)
            from OrderLine l left join ShipmentLine s on s.orderLineId = l.id and s.companyId = l.companyId
            where l.companyId = :companyId and l.stockId in :lotIds
              and l.order.status in (com.webmall.sales.domain.OrderStatus.PLACED,
                                     com.webmall.sales.domain.OrderStatus.PARTIALLY_SHIPPED)
            group by l.id, l.stockId, l.quantity
            """)
    List<Object[]> pendingDispatch(@Param("companyId") Long companyId, @Param("lotIds") Collection<Long> lotIds);

    /** Quantity reserved from each lot by orders that are not cancelled (shipping does not change it: it already left). */
    @Query("select l.stockId, sum(l.quantity) from OrderLine l where l.companyId = :companyId "
            + "and l.stockId in :lotIds and l.order.status <> com.webmall.sales.domain.OrderStatus.CANCELLED "
            + "group by l.stockId")
    List<Object[]> outflowByLot(@Param("companyId") Long companyId, @Param("lotIds") Collection<Long> lotIds);
}
