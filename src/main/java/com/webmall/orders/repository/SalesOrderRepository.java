package com.webmall.orders.repository;

import com.webmall.orders.domain.Fulfilment;
import com.webmall.orders.domain.OrderStatus;
import com.webmall.orders.domain.SalesOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Tenant-scoped: every query takes the merchant id. */
public interface SalesOrderRepository extends JpaRepository<SalesOrder, Long> {

    Optional<SalesOrder> findByIdAndMerchantId(Long id, Long merchantId);

    /** Serializes everything that changes one order (confirming, completing, cancelling ...). */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from SalesOrder o where o.id = :id and o.merchantId = :merchantId")
    Optional<SalesOrder> findForUpdate(@Param("id") Long id, @Param("merchantId") Long merchantId);

    /** Null filters mean "any". The pattern is lower-cased LIKE over the reference and the customer name. */
    @Query("select o from SalesOrder o where o.merchantId = :merchantId and o.locationId in :locationIds "
            + "and (:locationId is null or o.locationId = :locationId) "
            + "and (:status is null or o.status = :status) "
            + "and (:fulfilment is null or o.fulfilment = :fulfilment) "
            + "and (lower(o.reference) like :pattern or lower(o.customerName) like :pattern) "
            + "order by o.createdAt desc, o.id desc")
    Page<SalesOrder> search(@Param("merchantId") Long merchantId, @Param("locationIds") Collection<Long> locationIds,
                            @Param("locationId") Long locationId, @Param("status") OrderStatus status,
                            @Param("fulfilment") Fulfilment fulfilment, @Param("pattern") String pattern,
                            Pageable pageable);

    /** [status, number of orders, value] per status. */
    @Query("select o.status, count(o), coalesce(sum(o.total), 0) from SalesOrder o "
            + "where o.merchantId = :merchantId and o.locationId in :locationIds "
            + "and (:locationId is null or o.locationId = :locationId) group by o.status")
    List<Object[]> totalsByStatus(@Param("merchantId") Long merchantId,
                                  @Param("locationIds") Collection<Long> locationIds,
                                  @Param("locationId") Long locationId);

    /** What customers still owe on orders that are alive (not cancelled or refunded). */
    @Query("select coalesce(sum(o.total), 0) from SalesOrder o "
            + "where o.merchantId = :merchantId and o.locationId in :locationIds "
            + "and (:locationId is null or o.locationId = :locationId) "
            + "and o.paymentStatus = com.webmall.orders.domain.PaymentStatus.UNPAID "
            + "and o.status not in (com.webmall.orders.domain.OrderStatus.CANCELLED, "
            + "com.webmall.orders.domain.OrderStatus.REFUNDED)")
    java.math.BigDecimal unpaidTotal(@Param("merchantId") Long merchantId,
                                     @Param("locationIds") Collection<Long> locationIds,
                                     @Param("locationId") Long locationId);
}
