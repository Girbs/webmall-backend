package com.webmall.inventory.repository;

import com.webmall.inventory.domain.StockAdjustment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface StockAdjustmentRepository extends JpaRepository<StockAdjustment, Long> {

    Optional<StockAdjustment> findByStockCountIdAndCompanyId(Long stockCountId, Long companyId);
}
