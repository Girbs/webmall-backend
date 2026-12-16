package com.webmall.finance.repository;

import com.webmall.finance.domain.SupplierBill;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Optional;

public interface SupplierBillRepository extends JpaRepository<SupplierBill, Long> {

    Optional<SupplierBill> findByIdAndMerchantId(Long id, Long merchantId);

    Optional<SupplierBill> findByMerchantIdAndPostingId(Long merchantId, Long postingId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from SupplierBill b where b.id = :id and b.merchantId = :merchantId")
    Optional<SupplierBill> findForUpdate(@Param("id") Long id, @Param("merchantId") Long merchantId);

    @Query("select b from SupplierBill b where b.merchantId = :merchantId "
            + "and (:status is null or b.status = :status) and (:supplierId is null or b.supplierId = :supplierId) "
            + "and lower(b.reference) like :pattern order by b.billDate desc, b.id desc")
    Page<SupplierBill> search(@Param("merchantId") Long merchantId, @Param("status") SupplierBill.BillStatus status,
                              @Param("supplierId") Long supplierId, @Param("pattern") String pattern,
                              Pageable pageable);

    /** Total still owed to suppliers (open and partly paid bills). */
    @Query("select coalesce(sum(b.total - b.paidAmount), 0) from SupplierBill b where b.merchantId = :merchantId "
            + "and b.status in (com.webmall.finance.domain.SupplierBill$BillStatus.OPEN, "
            + "com.webmall.finance.domain.SupplierBill$BillStatus.PARTIAL)")
    BigDecimal totalOutstanding(@Param("merchantId") Long merchantId);
}
