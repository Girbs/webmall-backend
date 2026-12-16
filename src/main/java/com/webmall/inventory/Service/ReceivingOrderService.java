package com.webmall.inventory.Service;

import com.webmall.inventory.IService.IReceivingOrderService;
import com.webmall.inventory.Model.ReceivingOrder;
import com.webmall.inventory.Repository.ReceivingOrderRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class ReceivingOrderService implements IReceivingOrderService {

    @Autowired
    private ReceivingOrderRepository receivingOrderRepository;

    @Override
    public List<ReceivingOrder> findAll() {
        return receivingOrderRepository.findAll();
    }

    @Override
    public ReceivingOrder save(ReceivingOrder receivingOrder) {
        return receivingOrderRepository.save(receivingOrder);
    }

    @Override
    public List<ReceivingOrder> getAllReceivingOrderByBranche(Long idBranche) {
        return receivingOrderRepository.findAllByIdBranche(idBranche);
    }

}
