package com.webmall.sales.web;

import com.webmall.sales.api.OrderDtos.CheckoutRequest;
import com.webmall.sales.api.OrderDtos.OrderSummary;
import com.webmall.sales.api.OrderDtos.OrderView;
import com.webmall.sales.api.OrderDtos.Quote;
import com.webmall.sales.api.OrderDtos.QuoteRequest;
import com.webmall.sales.service.CheckoutService;
import com.webmall.sales.service.OrderService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The company's orders: what customers placed in the branches the caller works in. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/orders")
public class OrderController {

    private final OrderService orders;

    private final CheckoutService checkout;

    public OrderController(OrderService orders, CheckoutService checkout) {
        this.checkout = checkout;
        this.orders = orders;
    }

    @PostMapping("/quote")
    public Quote quote(@Valid @RequestBody QuoteRequest request) {
        return checkout.quote(request);
    }

    @PostMapping("/checkout")
    public OrderView checkout(@Valid @RequestBody CheckoutRequest request) {
        return checkout.checkout(request);
    }

    @GetMapping
    public List<OrderView> list(@RequestParam(defaultValue = "false") boolean unpaid) {
        return unpaid ? orders.unpaid() : orders.list();
    }

    @GetMapping("/summary")
    public List<OrderSummary> summary(@RequestParam(required = false) Long branchId,
                                                                    @RequestParam(defaultValue = "30") int days) {
        return orders.summary(branchId, days);
    }

    @GetMapping("/{id}")
    public OrderView get(@PathVariable Long id) {
        return orders.get(id);
    }

    @PostMapping("/{id}/cancel")
    public OrderView cancel(@PathVariable Long id) {
        return orders.cancel(id);
    }
}
