package com.webmall.finance.repository;

import com.webmall.finance.domain.Expense;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Optional;

public interface ExpenseRepository extends JpaRepository<Expense, Long> {

    Optional<Expense> findByIdAndMerchantId(Long id, Long merchantId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from Expense e where e.id = :id and e.merchantId = :merchantId")
    Optional<Expense> findForUpdate(@Param("id") Long id, @Param("merchantId") Long merchantId);

    @Query("select e from Expense e where e.merchantId = :merchantId "
            + "and (:status is null or e.status = :status) and (:categoryId is null or e.categoryId = :categoryId) "
            + "and (:from is null or e.expenseDate >= :from) and (:to is null or e.expenseDate <= :to) "
            + "and (lower(e.reference) like :pattern or lower(coalesce(e.payee, '')) like :pattern "
            + "or lower(coalesce(e.description, '')) like :pattern) "
            + "order by e.expenseDate desc, e.id desc")
    Page<Expense> search(@Param("merchantId") Long merchantId, @Param("status") Expense.ExpenseStatus status,
                         @Param("categoryId") Long categoryId, @Param("from") LocalDate from,
                         @Param("to") LocalDate to, @Param("pattern") String pattern, Pageable pageable);
}
