package com.webmall.inventory.IController;

import com.webmall.inventory.Model.ReceivingOrder;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;


@RequestMapping("/webmall/apiv1/receiving-order")
public interface IReceivingOrderController {

    @PostMapping
    public ResponseEntity<ReceivingOrder> createReceivingOrder(@RequestBody ReceivingOrder receivingOrder);
    @GetMapping
    public List<ReceivingOrder> getAllReceivingOrder();

    @GetMapping(value = "/branche/{id-branche}", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<ReceivingOrder>> getAllReceivingOrderByBranche(@PathVariable("id-branche") Long idBranche);
}
