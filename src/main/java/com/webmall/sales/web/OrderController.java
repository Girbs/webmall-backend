package com.webmall.sales.web;

import com.webmall.sales.api.OrderDtos.CheckoutRequest;
import com.webmall.sales.api.OrderDtos.OrderSummary;
import com.webmall.sales.api.OrderDtos.OrderView;
import com.webmall.sales.api.OrderDtos.Quote;
import com.webmall.sales.api.OrderDtos.QuoteRequest;
import com.webmall.sales.service.CheckoutService;
import com.webmall.sales.service.OrderService;
import jakarta.validation.Valid;
import com.webmall.sales.service.OrderWorkflow;
import com.webmall.sales.service.OrderActivity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The company's orders: what customers placed in the branches the caller works in. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/orders")
public class OrderController {

    private final OrderService orders;

    private final CheckoutService checkout;

    private final OrderWorkflow workflow;
    private final OrderActivity activity;

    public OrderController(OrderService orders, CheckoutService checkout, OrderWorkflow workflow, OrderActivity activity) {
        this.workflow=workflow;
        this.activity=activity;
        this.checkout = checkout;
        this.orders = orders;
    }

    public record Search(@jakarta.validation.constraints.NotNull Long branchId,
                         @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(max=254) String contact) {}

    @GetMapping("/acquisition")
    public List<com.webmall.identity.service.Acquisition.AcquisitionRow> performance() {
        return checkout.performance();
    }

    @PostMapping("/resend")
    public void resend(@Valid @RequestBody Search request) {
        checkout.resend(request.branchId(),request.contact());
    }

    @PostMapping("/lookup")
    public com.webmall.identity.service.Acquisition.Match lookup(@Valid @RequestBody Search request) {
        return checkout.lookup(request.branchId(),request.contact());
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

    @GetMapping("/pending-replies")
    public List<OrderWorkflow.PendingReply> pendingReplies(@RequestParam(required = false) Long branchId) {
        return workflow.pendingReplies(branchId);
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

    @GetMapping("/{id}/activity")
    public List<OrderActivity.Entry> activity(@PathVariable Long id) {
        orders.get(id);
        return activity.history(id);
    }

    @PostMapping(value="/{id}/activity",consumes="application/json")
    public void update(@PathVariable Long id,@Valid @RequestBody OrderWorkflow.Action action) {
        workflow.seller(id,action);
    }

    @GetMapping("/pickup")
    public List<OrderActivity.Pickup> pickup() {
        return workflow.settings();
    }

    @PostMapping(value="/pickup/{branch}",consumes="application/json")
    public void configure(@PathVariable Long branch,@Valid @RequestBody OrderWorkflow.Location location) {
        workflow.configure(branch,location);
    }
}
