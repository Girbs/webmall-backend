package com.webmall.inventory.IService;

import com.webmall.inventory.Model.ReceivingOrder;

import java.util.List;

public interface IReceivingOrderService {

    public List<ReceivingOrder> findAll();
    public ReceivingOrder save(ReceivingOrder receivingOrder);


    List<ReceivingOrder> getAllReceivingOrderByBranche(Long idBranche);
}
