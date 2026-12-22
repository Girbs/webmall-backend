package com.webmall.inventory.Controller;

import com.webmall.inventory.Model.ReceivingOrder;
import com.webmall.inventory.Repository.ReceivingOrderRepository;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/webmall/apiv1/receiving-order")
public class ReceivingOrderController {

    private final ReceivingOrderRepository receivingOrders;

    public ReceivingOrderController(ReceivingOrderRepository receivingOrders) {
        this.receivingOrders = receivingOrders;
    }

    @PostMapping
    public ResponseEntity<ReceivingOrder> createReceivingOrder(@RequestBody ReceivingOrder receivingOrder) {
        return ResponseEntity.ok(receivingOrders.save(receivingOrder));
    }

    @GetMapping
    public List<ReceivingOrder> getAllReceivingOrder() {
        return receivingOrders.findAll();
    }

    @GetMapping(value = "/branche/{id-branche}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<ReceivingOrder>> getAllReceivingOrderByBranche(@PathVariable("id-branche") Long idBranche) {
        return ResponseEntity.ok(receivingOrders.findAllByIdBranche(idBranche));
    }
}
