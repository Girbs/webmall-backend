package com.webmall.finance.repository;

import com.webmall.finance.domain.FinancialAccount;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface FinancialAccountRepository extends JpaRepository<FinancialAccount, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from FinancialAccount a where a.id = :id and a.merchantId = :merchantId")
    Optional<FinancialAccount> findForUpdate(@Param("id") Long id, @Param("merchantId") Long merchantId);

    Optional<FinancialAccount> findByIdAndMerchantId(Long id, Long merchantId);

    List<FinancialAccount> findByMerchantIdOrderByNameAsc(Long merchantId);

    boolean existsByMerchantIdAndNameIgnoreCase(Long merchantId, String name);
}
