package com.webmall.sales.repository;

import com.webmall.sales.domain.SalesOrder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Orders are reached either through their company (the merchant side) or through their customer (the shopper side):
 * there is deliberately no finder by id alone.
 */
public interface SalesOrderRepository extends JpaRepository<SalesOrder, Long> {

    Optional<SalesOrder> findByCompanyIdAndBranchIdAndCheckoutKey(Long companyId, Long branchId, String checkoutKey);

    String BALANCE = """
            o.total - coalesce((select sum(p.amount) from Payment p where p.companyId = o.companyId
              and p.branchId = o.branchId and p.orderId = o.id and p.status = com.webmall.sales.domain.PaymentStatus.RECEIVED), 0)
            """;
    String DUE = """
            from SalesOrder o where o.companyId = :company and (:allBranches = true or o.branchId in :branches)
              and o.status <> com.webmall.sales.domain.OrderStatus.CANCELLED and
            """ + BALANCE + " > 0 ";

    interface Outstanding {
        String getCurrency();
        Long getOrders();
        java.math.BigDecimal getAmount();
    }

    @Query("select o.currency as currency, count(o) as orders, sum(" + BALANCE + ") as amount "
            + DUE + "group by o.currency order by o.currency")
    List<Outstanding> outstanding(@Param("company") Long company, @Param("allBranches") boolean allBranches,
                                  @Param("branches") Collection<Long> branches);

    @Query("select o " + DUE + "order by o.id desc")
    List<SalesOrder> unpaid(@Param("company") Long company, @Param("allBranches") boolean allBranches,
                            @Param("branches") Collection<Long> branches);

    interface OrderFact {
        Long getBranchId();
        Long getCustomerId();
        String getCurrency();
        java.time.Instant getPlacedAt();
        com.webmall.sales.domain.OrderStatus getStatus();
        java.math.BigDecimal getTotal();
        java.math.BigDecimal getTaxTotal();
        java.math.BigDecimal getCollected();
    }

    @Query("""
            select o.branchId as branchId, o.customerId as customerId, o.currency as currency,
                   o.placedAt as placedAt, o.status as status, o.total as total, o.taxTotal as taxTotal,
                   (select sum(p.amount) from Payment p where p.companyId = o.companyId and p.orderId = o.id
                     and p.branchId = o.branchId and p.status = com.webmall.sales.domain.PaymentStatus.RECEIVED) as collected
            from SalesOrder o where o.companyId = :company and o.placedAt >= :start and o.placedAt < :end
              and (:allBranches = true or o.branchId in :branches)
            order by o.branchId, o.currency, o.placedAt
            """)
    List<OrderFact> performance(@Param("company") Long company, @Param("allBranches") boolean allBranches,
                                @Param("branches") Collection<Long> branches, @Param("start") java.time.Instant start,
                                @Param("end") java.time.Instant end);

    List<SalesOrder> findByCompanyIdOrderByIdDesc(Long companyId);

    List<SalesOrder> findByCompanyIdAndBranchIdInOrderByIdDesc(Long companyId, Collection<Long> branchIds);

    List<SalesOrder> findByCustomerIdOrderByIdDesc(Long customerId);

    Optional<SalesOrder> findByIdAndCompanyId(Long id, Long companyId);

    Optional<SalesOrder> findByIdAndCustomerId(Long id, Long customerId);

    Optional<SalesOrder> findByCustomerIdAndClientReference(Long customerId, String clientReference);

    /** Serializes cancel (and later shipping) on one order: a second request waits and then sees the new status. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from SalesOrder o where o.id = :id and o.companyId = :companyId")
    Optional<SalesOrder> findForUpdateOfCompany(@Param("id") Long id, @Param("companyId") Long companyId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from SalesOrder o where o.id = :id and o.customerId = :customerId")
    Optional<SalesOrder> findForUpdateOfCustomer(@Param("id") Long id, @Param("customerId") Long customerId);
}
