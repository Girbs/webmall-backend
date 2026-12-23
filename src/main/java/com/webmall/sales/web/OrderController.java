package com.webmall.sales.web;

import com.webmall.sales.api.OrderDtos.OrderView;
import com.webmall.sales.service.OrderService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The company's orders: what customers placed in the branches the caller works in. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/orders")
public class OrderController {

    private final OrderService orders;

    public OrderController(OrderService orders) {
        this.orders = orders;
    }

    @GetMapping
    public List<OrderView> list() {
        return orders.list();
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
