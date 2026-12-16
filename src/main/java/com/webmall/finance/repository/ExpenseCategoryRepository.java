package com.webmall.finance.repository;

import com.webmall.finance.domain.ExpenseCategory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ExpenseCategoryRepository extends JpaRepository<ExpenseCategory, Long> {

    Optional<ExpenseCategory> findByIdAndMerchantId(Long id, Long merchantId);

    List<ExpenseCategory> findByMerchantIdOrderByNameAsc(Long merchantId);

    boolean existsByMerchantId(Long merchantId);

    boolean existsByMerchantIdAndNameIgnoreCase(Long merchantId, String name);
}
