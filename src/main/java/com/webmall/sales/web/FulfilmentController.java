package com.webmall.sales.web;

import com.webmall.sales.api.PaymentDtos.CollectionSummary;
import com.webmall.sales.api.PaymentDtos.PaymentView;
import com.webmall.sales.api.PaymentDtos.RecordPaymentRequest;
import com.webmall.sales.api.ShipmentDtos.ShipRequest;
import com.webmall.sales.api.ShipmentDtos.ShipmentView;
import com.webmall.sales.service.PaymentService;
import com.webmall.sales.service.ShipmentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Shipments and payments of the company's orders. A repeated request with the same clientReference answers 200. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me")
public class FulfilmentController {

    private final ShipmentService shipments;
    private final PaymentService payments;

    public FulfilmentController(ShipmentService shipments, PaymentService payments) {
        this.shipments = shipments;
        this.payments = payments;
    }

    @GetMapping("/shipments")
    public List<ShipmentView> shipments() {
        return shipments.list();
    }

    @GetMapping("/shipments/{id}")
    public ShipmentView shipment(@PathVariable Long id) {
        return shipments.get(id);
    }

    @PostMapping("/orders/{orderId}/shipments")
    public ResponseEntity<ShipmentView> ship(@PathVariable Long orderId, @Valid @RequestBody ShipRequest request) {
        ShipmentService.Shipped shipped = shipments.ship(orderId, request);
        return ResponseEntity.status(shipped.created() ? HttpStatus.CREATED : HttpStatus.OK).body(shipped.shipment());
    }

    @PostMapping("/shipments/{id}/deliver")
    public ShipmentView deliver(@PathVariable Long id) {
        return shipments.deliver(id);
    }

    @GetMapping("/payments")
    public List<PaymentView> payments() {
        return payments.list();
    }

    @GetMapping("/payments/summary")
    public List<CollectionSummary> collections(@RequestParam(required = false) Long branchId,
                                               @RequestParam(defaultValue = "30") int days) {
        return payments.collections(branchId, days);
    }

    @GetMapping("/payments/{id}")
    public PaymentView payment(@PathVariable Long id) {
        return payments.get(id);
    }

    @PostMapping("/orders/{orderId}/payments")
    public ResponseEntity<PaymentView> recordPayment(@PathVariable Long orderId,
                                                     @Valid @RequestBody RecordPaymentRequest request) {
        PaymentService.Recorded recorded = payments.record(orderId, request);
        return ResponseEntity.status(recorded.created() ? HttpStatus.CREATED : HttpStatus.OK).body(recorded.payment());
    }

    @PostMapping("/payments/{id}/refunds")
    public void refund(@PathVariable Long id,@Valid @RequestBody com.webmall.rewards.Rewards.Refund request) {
        payments.refund(id,request);
    }

    @GetMapping("/payments/{id}/refunds")
    public java.util.List<com.webmall.rewards.Rewards.Returned> refunds(@PathVariable Long id) {
        return payments.refunds(id);
    }

    @PostMapping("/payments/{id}/void")
    public PaymentView voidPayment(@PathVariable Long id) {
        return payments.voidPayment(id);
    }
}
