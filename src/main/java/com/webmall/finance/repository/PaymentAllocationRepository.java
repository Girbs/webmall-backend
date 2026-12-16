package com.webmall.finance.repository;

import com.webmall.finance.domain.PaymentAllocation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PaymentAllocationRepository extends JpaRepository<PaymentAllocation, Long> {

    List<PaymentAllocation> findByMerchantIdAndTransactionId(Long merchantId, Long transactionId);

    List<PaymentAllocation> findByMerchantIdAndTransactionIdIn(Long merchantId, java.util.Collection<Long> ids);

    List<PaymentAllocation> findByMerchantIdAndTargetTypeAndTargetIdOrderByIdAsc(
            Long merchantId, PaymentAllocation.Target targetType, Long targetId);
}
