package com.webmall.orders.repository;

import com.webmall.orders.domain.SalesOrderEvent;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SalesOrderEventRepository extends JpaRepository<SalesOrderEvent, Long> {

    List<SalesOrderEvent> findByMerchantIdAndOrderIdOrderByCreatedAtAscIdAsc(Long merchantId, Long orderId);
}
