package com.webmall.finance.repository;

import com.webmall.finance.domain.ReconciliationSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ReconciliationSessionRepository extends JpaRepository<ReconciliationSession, Long> {

    Optional<ReconciliationSession> findByIdAndMerchantId(Long id, Long merchantId);

    List<ReconciliationSession> findByMerchantIdAndAccountIdOrderByStatementDateDescIdDesc(Long merchantId,
                                                                                         Long accountId);
}
