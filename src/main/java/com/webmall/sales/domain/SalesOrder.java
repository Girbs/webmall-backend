package com.webmall.sales.domain;

import com.webmall.shared.audit.AuditableEntity;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * What a customer bought from one company. The fulfilment branch is chosen by the system when the order is placed and
 * the stock is taken from its lots at once (one {@link OrderLine} per lot), so the company's branch staff can see it
 * and nothing else can sell the same units. Price, tax mode and shipping address are copied here and never change.
 */
@Entity
@Table(name = "sales_order")
@Getter
@Setter
@NoArgsConstructor
public class SalesOrder extends AuditableEntity {
    @Transient
    @com.fasterxml.jackson.annotation.JsonIgnore
    private final List<com.webmall.rewards.RewardService.Allocation> rewardAllocations = new ArrayList<>();


    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "company_id", nullable = false, updatable = false)
    private Long companyId;
    @Column(name = "branch_id", nullable = false, updatable = false)
    private Long branchId;
    @Column(name = "customer_id", updatable = false)
    private Long customerId;
    @Column(updatable=false) private Long agentId;

    @Column(nullable = false, length = 30, updatable = false)
    private String reference;
    @Column(name = "client_reference", length = 60, updatable = false)
    private String clientReference;

    @Column(name = "checkout_key", length = 60, updatable = false)
    private String checkoutKey;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status = OrderStatus.PLACED;

    @Column(nullable = false, length = 3, updatable = false)
    private String currency;
    @Column(name = "prices_include_tax", nullable = false, updatable = false)
    private boolean pricesIncludeTax;
    @Column(name = "tax_rate", nullable = false, precision = 7, scale = 4, updatable = false)
    private BigDecimal taxRate;
    @Column(nullable = false, precision = 19, scale = 4, updatable = true)
    private BigDecimal subtotal;
    @Column(name = "tax_total", nullable = false, precision = 19, scale = 4, updatable = true)
    private BigDecimal taxTotal;
    @Column(nullable = false, precision = 19, scale = 4, updatable = true)
    private BigDecimal total;

    @Column(name = "customer_address_id", updatable = false)
    private Long customerAddressId;
    @Column(name = "ship_recipient", length = 150, updatable = false)
    private String shipRecipient;
    @Column(name = "ship_phone", length = 40, updatable = false)
    private String shipPhone;
    @Column(name = "ship_line1", length = 200, updatable = false)
    private String shipLine1;
    @Column(name = "ship_line2", length = 200, updatable = false)
    private String shipLine2;
    @Column(name = "ship_city", length = 100, updatable = false)
    private String shipCity;
    @Column(name = "ship_region", length = 100, updatable = false)
    private String shipRegion;
    @Column(name = "ship_postal_code", length = 20, updatable = false)
    private String shipPostalCode;
    @Column(name = "ship_country", length = 2, updatable = false)
    private String shipCountry;

    @Column(length = 1000, updatable = false)
    private String notes;

    @Column(name = "placed_at", nullable = false, updatable = false)
    private Instant placedAt;
    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @Column(length=24)
    private String stage;
    private String orderType = "SALE";
    private int quoteRevision;
    private boolean scheduled;
    private Instant quotedAt;
    private Instant validUntil;
    private Instant acceptedAt;
    private String terms;
    private BigDecimal deposit = BigDecimal.ZERO;
    @Column(length=36)
    private String groupReference;
    @Column(length=400)
    private String pickupLocation;
    private Instant reservedUntil;
    private Instant expectedReady;
    private boolean reminderSent;
    @Column(length=24)
    private String serviceCase;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<OrderLine> lines = new ArrayList<>();

    public void addLine(OrderLine line) {
        line.setOrder(this);
        lines.add(line);
    }
}
