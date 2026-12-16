package com.webmall.receiving.repository;

import com.webmall.receiving.domain.ReceptionPosting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ReceptionPostingRepository extends JpaRepository<ReceptionPosting, Long> {

    Optional<ReceptionPosting> findByReceptionIdAndIdempotencyKey(Long receptionId, String idempotencyKey);

    List<ReceptionPosting> findByMerchantIdAndReceptionIdOrderByIdAsc(Long merchantId, Long receptionId);
}
