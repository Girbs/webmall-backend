package com.webmall.orders.web;

import com.webmall.orders.api.OrderPreview;
import com.webmall.orders.api.OrderReasonRequest;
import com.webmall.orders.api.OrderRequest;
import com.webmall.orders.api.OrderStats;
import com.webmall.orders.api.OrderSummary;
import com.webmall.orders.api.OrderView;
import com.webmall.orders.api.PaymentRequest;
import com.webmall.orders.api.RefundRequest;
import com.webmall.orders.domain.Fulfilment;
import com.webmall.orders.domain.OrderStatus;
import com.webmall.orders.service.OrderFlowService;
import com.webmall.orders.service.OrderPaymentService;
import com.webmall.orders.service.OrderQueryService;
import com.webmall.orders.service.OrderService;
import com.webmall.shared.api.PageView;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Customer orders of the authenticated merchant. The merchant comes from the security context, not the URL. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/orders")
public class OrderController {

    private final OrderService orders;
    private final OrderQueryService queries;
    private final OrderFlowService flow;
    private final OrderPaymentService payments;

    public OrderController(OrderService orders, OrderQueryService queries, OrderFlowService flow,
                           OrderPaymentService payments) {
        this.orders = orders;
        this.queries = queries;
        this.flow = flow;
        this.payments = payments;
    }

    @GetMapping
    public PageView<OrderSummary> list(@RequestParam(required = false) Long locationId,
                                       @RequestParam(required = false) OrderStatus status,
                                       @RequestParam(required = false) Fulfilment fulfilment,
                                       @RequestParam(required = false) String search,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return queries.list(locationId, status, fulfilment, search, page, size);
    }

    @GetMapping("/stats")
    public OrderStats stats(@RequestParam(required = false) Long locationId) {
        return queries.stats(locationId);
    }

    @GetMapping("/{id}")
    public OrderView get(@PathVariable Long id) {
        return orders.get(id);
    }

    @PostMapping("/preview")
    public OrderPreview preview(@Valid @RequestBody OrderRequest request) {
        return orders.preview(request);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderView create(@Valid @RequestBody OrderRequest request) {
        return orders.create(request);
    }

    @PutMapping("/{id}")
    public OrderView update(@PathVariable Long id, @Valid @RequestBody OrderRequest request) {
        return orders.update(id, request);
    }

    @PostMapping("/{id}/confirm")
    public OrderView confirm(@PathVariable Long id) {
        return flow.confirm(id);
    }

    @PostMapping("/{id}/pack")
    public OrderView pack(@PathVariable Long id) {
        return flow.pack(id);
    }

    @PostMapping("/{id}/complete")
    public OrderView complete(@PathVariable Long id) {
        return flow.complete(id);
    }

    @PostMapping("/{id}/cancel")
    public OrderView cancel(@PathVariable Long id, @Valid @RequestBody OrderReasonRequest request) {
        return flow.cancel(id, request);
    }

    @PostMapping("/{id}/pay")
    public OrderView pay(@PathVariable Long id, @Valid @RequestBody PaymentRequest request) {
        return payments.pay(id, request);
    }

    @PostMapping("/{id}/refund")
    public OrderView refund(@PathVariable Long id, @Valid @RequestBody RefundRequest request) {
        return payments.refund(id, request);
    }
}
