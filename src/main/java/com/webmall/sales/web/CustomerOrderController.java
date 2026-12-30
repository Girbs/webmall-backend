package com.webmall.sales.web;

import com.webmall.sales.api.OrderDtos.Basket;
import com.webmall.sales.api.OrderDtos.GroupCheckout;
import com.webmall.sales.api.OrderDtos.Confirmation;
import com.webmall.sales.api.OrderDtos.Quote;
import com.webmall.sales.api.OrderDtos.CustomerOrderView;
import com.webmall.sales.api.OrderDtos.PlaceOrderRequest;
import com.webmall.sales.service.CustomerOrderService;
import jakarta.validation.Valid;
import com.webmall.sales.service.OrderWorkflow;
import com.webmall.sales.service.OrderActivity;
import org.springframework.http.ResponseEntity;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The shopper's orders. A repeated request with the same clientReference answers 200 with the order already placed. */
@RestController
@RequestMapping("/webmall/api/v1/customers/me/orders")
public class CustomerOrderController {

    private final com.webmall.sales.service.PromotionCheckout promotions;
    private final CustomerOrderService orders;
    private final com.webmall.identity.service.CustomerAccess access;

    @PostMapping("/promotions")
    public com.webmall.sales.service.PromotionCheckout.Result promotions(
            @Valid @RequestBody com.webmall.sales.service.PromotionCheckout.Request request) {
        access.limitCodes("user:" + com.webmall.shared.security.CustomerContextHolder.require().userId());
        return promotions.review(request);
    }


    private final OrderWorkflow workflow;
    private final OrderActivity activity;

    public CustomerOrderController(com.webmall.sales.service.PromotionCheckout promotions, CustomerOrderService orders, OrderWorkflow workflow, OrderActivity activity,
                                   com.webmall.identity.service.CustomerAccess access) {
        this.access=access;
        this.workflow=workflow;
        this.activity=activity;
        this.promotions=promotions;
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

    @GetMapping("/{id}/activity")
    public List<OrderActivity.Entry> activity(@PathVariable Long id) {
        orders.get(id);
        return activity.history(id);
    }

    @PostMapping(value="/{id}/activity",consumes="application/json")
    public void update(@PathVariable Long id,@Valid @RequestBody OrderWorkflow.Action action) {
        workflow.customer(id,action);
    }

    @GetMapping("/pickup")
    public List<OrderActivity.Pickup> pickup(@RequestParam String merchant) {
        return workflow.pickups(merchant);
    }
}
