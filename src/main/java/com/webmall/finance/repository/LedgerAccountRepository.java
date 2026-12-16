package com.webmall.finance.repository;

import com.webmall.finance.domain.LedgerAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** Tenant-scoped: every finder takes the merchant id. */
public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, Long> {

    Optional<LedgerAccount> findByIdAndMerchantId(Long id, Long merchantId);

    Optional<LedgerAccount> findByMerchantIdAndSystemKey(Long merchantId, String systemKey);

    List<LedgerAccount> findByMerchantIdOrderByCodeAsc(Long merchantId);

    boolean existsByMerchantIdAndCode(Long merchantId, String code);

    boolean existsByMerchantId(Long merchantId);
}
