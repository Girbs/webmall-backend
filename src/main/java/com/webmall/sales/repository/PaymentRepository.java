package com.webmall.sales.repository;

import com.webmall.sales.domain.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Every finder is scoped to a company; the shopper side reaches payments through an order it owns. */
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    @Query("""
            select p from Payment p where p.companyId = :company and p.receivedAt >= :start and p.receivedAt < :end
              and (:allBranches = true or p.branchId in :branches)
            """)
    List<Payment> inPeriod(@Param("company") Long company, @Param("allBranches") boolean allBranches,
                           @Param("branches") Collection<Long> branches, @Param("start") java.time.Instant start,
                           @Param("end") java.time.Instant end);

    List<Payment> findByCompanyIdOrderByIdDesc(Long companyId);

    List<Payment> findByCompanyIdAndBranchIdInOrderByIdDesc(Long companyId, Collection<Long> branchIds);

    List<Payment> findByCompanyIdAndOrderIdOrderByIdAsc(Long companyId, Long orderId);

    Optional<Payment> findByIdAndCompanyId(Long id, Long companyId);

    Optional<Payment> findByOrderIdAndClientReference(Long orderId, String clientReference);

    /** Serializes voiding a payment twice: the second request waits and then sees the new status. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id and p.companyId = :companyId")
    Optional<Payment> findForUpdate(@Param("id") Long id, @Param("companyId") Long companyId);

    /** Money received for an order, voided payments left out. */
    @Query("select coalesce(sum(p.amount), 0) from Payment p where p.orderId = :orderId "
            + "and p.status = com.webmall.sales.domain.PaymentStatus.RECEIVED")
    BigDecimal receivedFor(@Param("orderId") Long orderId);
}
