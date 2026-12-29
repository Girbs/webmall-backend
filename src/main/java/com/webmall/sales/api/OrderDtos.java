package com.webmall.sales.api;

import com.webmall.sales.domain.OrderStatus;
import com.webmall.sales.domain.PaymentMethod;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Request and read models of orders. The shopper and the company see the same order differently: the shopper never
 * sees branches, lots or costs; the company sees who ordered, where from, and what each lot cost.
 */
public final class OrderDtos {

    private OrderDtos() {
    }

    public record OrderSummary(Long branchId, String currency, long orders, long pendingDispatch, long shipped,
                               long cancelled, long customers, BigDecimal orderValue, BigDecimal tax,
                               BigDecimal previousValue, BigDecimal collected, BigDecimal outstanding,
                               BigDecimal netOrderValue, List<BigDecimal> dailyOrderValue) {
    }

    public record QuoteRequest(@NotNull Long branchId, @NotEmpty @Size(max = 200)
                               List<@NotNull @Valid OrderLineRequest> lines,
                               @Size(max=10) List<@NotBlank @Size(max=48) String> codes) {
        public QuoteRequest(Long branchId,List<OrderLineRequest> lines) { this(branchId,lines,null); }
    }

    public record Quote(String currency, BigDecimal subtotal, BigDecimal tax, BigDecimal total, boolean pricesIncludeTax,
                        java.util.Map<String,BigDecimal> discounts, boolean allowsCoupons) {
        public Quote(String currency,BigDecimal subtotal,BigDecimal tax,BigDecimal total,boolean pricesIncludeTax,
                     java.util.Map<String,BigDecimal> discounts) {
            this(currency,subtotal,tax,total,pricesIncludeTax,discounts,true);
        }
        public Quote(String currency,BigDecimal subtotal,BigDecimal tax,BigDecimal total,boolean pricesIncludeTax) {
            this(currency,subtotal,tax,total,pricesIncludeTax,java.util.Map.of());
        }
    }

    public record CheckoutRequest(@NotNull Long branchId, @NotBlank @Size(max = 60) String key,
                                  @NotNull PaymentMethod method, @NotNull @DecimalMin("0.01") BigDecimal amount,
                                  @NotNull @Size(min = 3, max = 3) String currency,
                                  @Size(max=10) List<@NotBlank @Size(max=48) String> codes,
                                  @Valid com.webmall.identity.service.Acquisition.Buyer buyer,
                                  @NotEmpty @Size(max = 200) List<@NotNull @Valid OrderLineRequest> lines) {
    }

    public record OrderLineRequest(
            @NotNull Long productId,
            @NotNull @DecimalMin(value = "0.0001", message = "must be greater than zero") BigDecimal quantity) {
    }

    /**
     * {@code clientReference} is chosen by the shopper's app: sending the same one again returns the order already
     * placed instead of placing a second one. The fulfilment branch is never part of the request.
     */
    public record PlaceOrderRequest(
            @NotNull Long companyId,
            @NotNull Long addressId,
            @Size(max = 60) String clientReference,
            @Size(max = 1000) String notes,
            @NotEmpty @Valid List<OrderLineRequest> lines) {
    }

    public record Progress(String stage, String groupReference, String pickupLocation, Instant reservedUntil,
                           Instant expectedReady, String serviceCase, String orderType, int quoteRevision,
                           Instant quotedAt, Instant validUntil, Instant acceptedAt, String terms, BigDecimal deposit) {}

    public record Basket(@NotBlank @Size(max=80) String merchant, @NotNull Long addressId,
                         @NotEmpty @Size(max=100) List<@NotNull @Valid OrderLineRequest> lines, Long pickupBranch) {}

    public record GroupCheckout(@NotNull @Size(min=2,max=25) List<@Valid @NotNull Confirmation> orders) {}

    public record Confirmation(@NotNull @Valid Basket basket, @NotBlank @Size(max=60) String clientReference,
                               @NotBlank String currency, @NotNull BigDecimal total) {}

    public record ShippingAddress(String recipientName, String phone, String addressLine1, String addressLine2,
                                  String city, String region, String postalCode, String country) {
    }

    public record CustomerOrderLineView(Long productId, String sku, String name, BigDecimal quantity,
                                        BigDecimal unitPrice, BigDecimal lineTotal) {
    }

    /** An order as the shopper sees it, one line per product. */
    public record CustomerOrderView(Long id, String reference, Long companyId, String companyName, OrderStatus status,
                                    String currency, boolean pricesIncludeTax, BigDecimal taxRate, BigDecimal subtotal,
                                    BigDecimal taxTotal, BigDecimal total, ShippingAddress shipTo, String notes,
                                    Instant placedAt, Instant cancelledAt, List<CustomerOrderLineView> lines,
                                    Long version, Progress progress) {
        @com.fasterxml.jackson.annotation.JsonProperty
        public BigDecimal platformContribution() {
            return (pricesIncludeTax ? subtotal : subtotal.add(taxTotal)).subtract(total).max(BigDecimal.ZERO);
        }
    }

    public record CustomerInfo(Long id, String fullName, String email, String phone) {
    }

    /** One lot an order took stock from. */
    public record OrderLineView(Long id, Long productId, String sku, String name, Long stockId, BigDecimal quantity,
                                BigDecimal unitPrice, BigDecimal unitCost, BigDecimal lineTotal) {
    }

    /** An order as the company sees it: who ordered, from which branch, lot by lot. */
    public record OrderView(Long id, String reference, Long branchId, CustomerInfo customer, OrderStatus status,
                            String currency, boolean pricesIncludeTax, BigDecimal taxRate, BigDecimal subtotal,
                            BigDecimal taxTotal, BigDecimal total, ShippingAddress shipTo, String notes,
                            Instant placedAt, Instant cancelledAt, List<OrderLineView> lines, Long version, Progress progress) {
        @com.fasterxml.jackson.annotation.JsonProperty
        public BigDecimal platformContribution() {
            return (pricesIncludeTax ? subtotal : subtotal.add(taxTotal)).subtract(total).max(BigDecimal.ZERO);
        }
    }
}
