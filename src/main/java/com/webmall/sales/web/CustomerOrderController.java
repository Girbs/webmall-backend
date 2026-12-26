package com.webmall.sales.web;

import com.webmall.sales.api.OrderDtos.Basket;
import com.webmall.sales.api.OrderDtos.GroupCheckout;
import com.webmall.sales.api.OrderDtos.Confirmation;
import com.webmall.sales.api.OrderDtos.Quote;
import com.webmall.sales.api.OrderDtos.CustomerOrderView;
import com.webmall.sales.api.OrderDtos.PlaceOrderRequest;
import com.webmall.sales.service.CustomerOrderService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The shopper's orders. A repeated request with the same clientReference answers 200 with the order already placed. */
@RestController
@RequestMapping("/webmall/api/v1/customers/me/orders")
public class CustomerOrderController {

    private final CustomerOrderService orders;

    public CustomerOrderController(CustomerOrderService orders) {
        this.orders = orders;
    }

    @PostMapping("/quote")
    public Quote quote(@Valid @RequestBody Basket basket) { return orders.quote(basket); }

    @PostMapping("/confirm")
    public CustomerOrderView confirm(@Valid @RequestBody Confirmation request) { return orders.confirm(request); }

    @PostMapping("/confirm-group")
    public List<CustomerOrderView> confirmGroup(@Valid @RequestBody GroupCheckout request) {
        return orders.confirmGroup(request.orders());
    }

    @GetMapping
    public List<CustomerOrderView> list() {
        return orders.list();
    }

    @GetMapping("/{id}")
    public CustomerOrderView get(@PathVariable Long id) {
        return orders.get(id);
    }

    @PostMapping
    public ResponseEntity<CustomerOrderView> place(@Valid @RequestBody PlaceOrderRequest request) {
        CustomerOrderService.Placed placed = orders.place(request);
        return ResponseEntity.status(placed.created() ? HttpStatus.CREATED : HttpStatus.OK).body(placed.order());
    }

    @PostMapping("/{id}/cancel")
    public CustomerOrderView cancel(@PathVariable Long id) {
        return orders.cancel(id);
    }
}
