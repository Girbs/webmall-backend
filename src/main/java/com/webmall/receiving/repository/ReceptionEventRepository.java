package com.webmall.receiving.repository;

import com.webmall.receiving.domain.ReceptionEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReceptionEventRepository extends JpaRepository<ReceptionEvent, Long> {

    List<ReceptionEvent> findByMerchantIdAndReceptionIdOrderByCreatedAtAscIdAsc(Long merchantId, Long receptionId);
}
