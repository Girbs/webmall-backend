package com.webmall.stock.repository;

import com.webmall.stock.domain.ReservationStatus;
import com.webmall.stock.domain.StockReservation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StockReservationRepository extends JpaRepository<StockReservation, Long> {

    List<StockReservation> findByMerchantIdAndSourceTypeAndSourceIdAndStatus(Long merchantId, String sourceType,
                                                                             Long sourceId, ReservationStatus status);

    List<StockReservation> findByMerchantIdAndSourceTypeAndSourceId(Long merchantId, String sourceType, Long sourceId);
}
