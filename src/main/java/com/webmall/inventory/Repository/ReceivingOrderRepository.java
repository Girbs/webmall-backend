/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package com.webmall.inventory.Repository;

import com.webmall.inventory.Model.ReceivingOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 *
 * @author gbijou
 */
@Repository
public interface ReceivingOrderRepository extends JpaRepository<ReceivingOrder, Long> {
    List<ReceivingOrder> findAllByIdBranche(Long idBranche);
}
