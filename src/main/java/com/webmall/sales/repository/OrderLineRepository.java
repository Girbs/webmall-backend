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

    // Reconstruct the reservation at capture even after partial dispatch or cancellation.
    @Query("""
            select l.stockId, l.quantity, sum(case when shipment.shippedAt <= :at then s.quantity else 0 end)
            from OrderLine l left join ShipmentLine s on s.orderLineId = l.id and s.companyId = l.companyId
            left join s.shipment shipment
            where l.companyId = :companyId and l.stockId in :lotIds and l.order.placedAt <= :at
              and (l.order.cancelledAt is null or l.order.cancelledAt > :at)
            group by l.id, l.stockId, l.quantity
            """)
    List<Object[]> pendingAt(@Param("companyId") Long companyId, @Param("lotIds") Collection<Long> lotIds,
                             @Param("at") java.time.Instant at);

    /** Quantity reserved from each lot by orders that are not cancelled (shipping does not change it: it already left). */
    @Query("select l.stockId, sum(l.quantity) from OrderLine l where l.companyId = :companyId "
            + "and l.stockId in :lotIds and l.order.status <> com.webmall.sales.domain.OrderStatus.CANCELLED "
            + "group by l.stockId")
    List<Object[]> outflowByLot(@Param("companyId") Long companyId, @Param("lotIds") Collection<Long> lotIds);
}
