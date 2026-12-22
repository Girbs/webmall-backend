package com.webmall.inventory.Repository;

import com.webmall.inventory.Model.ReceivingOrder;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ReceivingOrderRepository extends JpaRepository<ReceivingOrder, Long> {
    List<ReceivingOrder> findAllByIdBranche(Long idBranche);
}
