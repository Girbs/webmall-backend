package com.webmall.inventory.repository;

import com.webmall.inventory.domain.StockAdjustment;
import org.springframework.data.jpa.repository.JpaRepository;

import org.springframework.data.jpa.repository.EntityGraph;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface StockAdjustmentRepository extends JpaRepository<StockAdjustment, Long> {

    @EntityGraph(attributePaths = "items")
    List<StockAdjustment> findByCompanyIdAndStockCountIdIn(Long companyId, Collection<Long> ids);

    Optional<StockAdjustment> findByStockCountIdAndCompanyId(Long stockCountId, Long companyId);
}
