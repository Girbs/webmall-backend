package com.webmall.sales.web;

import com.webmall.sales.api.PaymentDtos.CustomerPaymentView;
import com.webmall.sales.api.ShipmentDtos.CustomerShipmentView;
import com.webmall.sales.service.CustomerFulfilmentService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** What the shopper can follow of an order they placed: its shipments and its payments. */
@RestController
@RequestMapping("/webmall/api/v1/customers/me/orders/{orderId}")
public class CustomerFulfilmentController {

    private final CustomerFulfilmentService fulfilment;

    public CustomerFulfilmentController(CustomerFulfilmentService fulfilment) {
        this.fulfilment = fulfilment;
    }

    @GetMapping("/shipments")
    public List<CustomerShipmentView> shipments(@PathVariable Long orderId) {
        return fulfilment.shipmentsOf(orderId);
    }

    @GetMapping("/payments")
    public List<CustomerPaymentView> payments(@PathVariable Long orderId) {
        return fulfilment.paymentsOf(orderId);
    }
}
