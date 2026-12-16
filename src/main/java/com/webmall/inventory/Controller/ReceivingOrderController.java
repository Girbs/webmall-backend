package com.webmall.inventory.Controller;

import com.webmall.inventory.IController.IReceivingOrderController;
import com.webmall.inventory.Model.ReceivingOrder;
import com.webmall.inventory.Service.ReceivingOrderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class ReceivingOrderController implements IReceivingOrderController {

    @Autowired
    private ReceivingOrderService receivingOrderService;

    @Override
    public ResponseEntity<ReceivingOrder> createReceivingOrder(ReceivingOrder receivingOrder) {

        ReceivingOrder receivingOrderdb = receivingOrderService.save(receivingOrder);
        return ResponseEntity.ok(receivingOrderdb);
    }

    @Override
    public List<ReceivingOrder> getAllReceivingOrder() {
            return receivingOrderService.findAll();
    }

    @Override
    public ResponseEntity<List<ReceivingOrder>> getAllReceivingOrderByBranche(Long idBranche) {
        return ResponseEntity.ok(receivingOrderService.getAllReceivingOrderByBranche(idBranche));
    }

}
