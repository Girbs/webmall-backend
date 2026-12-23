package com.webmall.sales.repository;

import com.webmall.sales.domain.Shipment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Every finder is scoped to a company; the shopper side reaches shipments through an order it owns. */
public interface ShipmentRepository extends JpaRepository<Shipment, Long> {

    List<Shipment> findByCompanyIdOrderByIdDesc(Long companyId);

    List<Shipment> findByCompanyIdAndBranchIdInOrderByIdDesc(Long companyId, Collection<Long> branchIds);

    List<Shipment> findByCompanyIdAndOrderIdOrderByIdAsc(Long companyId, Long orderId);

    Optional<Shipment> findByIdAndCompanyId(Long id, Long companyId);

    Optional<Shipment> findByOrderIdAndClientReference(Long orderId, String clientReference);

    /** Serializes confirming a delivery twice: the second request waits and then sees the new status. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Shipment s where s.id = :id and s.companyId = :companyId")
    Optional<Shipment> findForUpdate(@Param("id") Long id, @Param("companyId") Long companyId);

    /** Units of each order line already carried by shipments. */
    @Query("select l.orderLineId, sum(l.quantity) from ShipmentLine l where l.orderId = :orderId group by l.orderLineId")
    List<Object[]> shippedByOrderLine(@Param("orderId") Long orderId);
}
