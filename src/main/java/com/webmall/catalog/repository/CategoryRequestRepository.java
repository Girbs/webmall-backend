package com.webmall.catalog.repository;

import com.webmall.catalog.domain.CategoryRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CategoryRequestRepository extends JpaRepository<CategoryRequest, Long> {

    List<CategoryRequest> findByMerchantIdOrderByCreatedAtDesc(Long merchantId);

    boolean existsByMerchantIdAndNameIgnoreCaseAndStatus(Long merchantId, String name,
                                                         com.webmall.catalog.domain.SuggestionStatus status);
}
