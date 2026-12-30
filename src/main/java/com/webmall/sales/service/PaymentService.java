package com.webmall.sales.service;

import com.webmall.sales.api.PaymentDtos.CollectionSummary;
import com.webmall.sales.api.PaymentDtos.PaymentView;
import com.webmall.sales.api.PaymentDtos.RecordPaymentRequest;
import com.webmall.sales.domain.OrderStatus;
import com.webmall.sales.domain.Payment;
import com.webmall.sales.domain.PaymentStatus;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.sales.repository.PaymentRepository;
import com.webmall.sales.repository.SalesOrderRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.ForbiddenException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.BranchScope;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.CompanyContextHolder;
import com.webmall.shared.security.Permission;
import com.webmall.shared.sequence.DocumentNumbers;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.TreeMap;

/**
 * The money a company received for its orders. Nothing here moves money: staff record what came in (cash, a card
 * terminal, a bank transfer) against an order in their branch. The order row is locked first, so two payments recorded
 * at once can never add up to more than the order total; a payment is never deleted, only voided. The same
 * {@code clientReference} for the same order returns the payment already recorded.
 */
@Service
public class PaymentService {
    private final com.webmall.rewards.Rewards rewards;
    private final ResourceCalendar calendar;
    private final OrderActivity activity;

    public record Recorded(PaymentView payment, boolean created) {
    }

    private static final String PREFIX = "PAY";

    private final PaymentRepository payments;
    private final SalesOrderRepository orders;
    private final DocumentNumbers numbers;
    private final AccessPolicy accessPolicy;

    public PaymentService(com.webmall.rewards.Rewards rewards, PaymentRepository payments, SalesOrderRepository orders, DocumentNumbers numbers,
                          AccessPolicy accessPolicy, OrderActivity activity, ResourceCalendar calendar) {
        this.calendar=calendar;
        this.rewards=rewards;
        this.activity=activity;
        this.payments = payments;
        this.orders = orders;
        this.numbers = numbers;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<PaymentView> list() {
        CompanyContext ctx = CompanyContextHolder.require();
        BranchScope scope = accessPolicy.branchScope(Permission.PAYMENT_VIEW);
        List<Payment> found = scope.all()
                ? payments.findByCompanyIdOrderByIdDesc(ctx.companyId())
                : payments.findByCompanyIdAndBranchIdInOrderByIdDesc(ctx.companyId(), scope.branchIds());
        return found.stream().map(PaymentService::toView).toList();
    }

    /** Rolling periods by receipt timestamp, excluding subsequently voided payments from both periods. */
    @Transactional(readOnly = true)
    public List<CollectionSummary> collections(Long branchId, int days) {
        if (days != 7 && days != 30 && days != 90) {
            throw new BusinessRuleException("Choose a 7, 30 or 90 day period");
        }
        if (branchId != null) accessPolicy.requireBranchPermission(Permission.PAYMENT_VIEW, branchId);
        Instant end = Instant.now();
        Instant start = end.minus(days, ChronoUnit.DAYS);
        Instant previous = start.minus(days, ChronoUnit.DAYS);
        var totals = new TreeMap<String, CollectionSummary>();
        BranchScope scope = accessPolicy.branchScope(Permission.PAYMENT_VIEW);
        var period = payments.inPeriod(CompanyContextHolder.require().companyId(), branchId == null && scope.all(),
                branchId == null ? scope.branchIds() : java.util.Set.of(branchId), previous, end);
        for (Payment payment : period) {
            PaymentView p = toView(payment);
            boolean current = !p.receivedAt().isBefore(start);
            boolean received = p.status() == PaymentStatus.RECEIVED;
            if (!current && !received) continue;
            CollectionSummary t = totals.computeIfAbsent(p.currency(), currency ->
                    new CollectionSummary(currency, 0, BigDecimal.ZERO, BigDecimal.ZERO, 0, BigDecimal.ZERO));
            totals.put(p.currency(), new CollectionSummary(p.currency(),
                    t.receipts() + (current && received ? 1 : 0),
                    current && received ? t.collected().add(p.amount()) : t.collected(),
                    !current ? t.previous().add(p.amount()) : t.previous(),
                    t.voided() + (received ? 0 : 1),
                    received ? t.voidedAmount() : t.voidedAmount().add(p.amount())));
        }
        return List.copyOf(totals.values());
    }

    @Transactional(readOnly = true)
    public PaymentView get(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        Payment payment = payments.findByIdAndCompanyId(id, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Payment", id));
        if (!accessPolicy.branchScope(Permission.PAYMENT_VIEW).contains(payment.getBranchId())) {
            throw new ForbiddenException("You do not work in the branch of this payment");
        }
        return toView(payment);
    }

    /** Records money received for an order, never more than what is still owed; a cancelled order takes no payment. */
    @Transactional
    public Recorded record(Long orderId, RecordPaymentRequest request) {
        CompanyContext ctx = CompanyContextHolder.require();
        SalesOrder order = orders.findForUpdateOfCompany(orderId, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Order", orderId));
        accessPolicy.requireBranchPermission(Permission.PAYMENT_MANAGE, order.getBranchId());
        String clientReference = request.clientReference() == null || request.clientReference().isBlank()
                ? null : request.clientReference().trim();
        if (clientReference != null) {
            var earlier = payments.findByOrderIdAndClientReference(orderId, clientReference);
            if (earlier.isPresent()) {
                return new Recorded(toView(earlier.get()), false);
            }
        }
        if (order.getStatus() == OrderStatus.CANCELLED) {
            throw new BusinessRuleException("A cancelled order takes no payment");
        }
        BigDecimal amount = request.amount().setScale(4, RoundingMode.HALF_UP);
        // A payment is in the currency's minor unit (audit F-09). An order placed before that rule can carry a
        // four-decimal total, and then its payments may use the same precision so it can still be settled exactly.
        int allowed = com.webmall.shared.domain.MinorUnits.precision(order.getTotal(), order.getCurrency());
        if (request.amount().stripTrailingZeros().scale() > allowed)
            throw new BusinessRuleException("Enter the amount received with at most " + allowed + " decimals for "
                    + order.getCurrency());
        if (!"SALE".equals(order.getOrderType()) && order.getAcceptedAt()==null)
            throw new BusinessRuleException("The customer must accept the quote before payment");
        if (order.isScheduled() && "ACCEPTED".equals(order.getStage())
                && order.getDeposit().signum()>0 && !order.getValidUntil().isAfter(Instant.now()))
            throw new BusinessRuleException("The booking hold has expired");
        OrderActivity.checkTime(order);
        BigDecimal owed = order.getTotal().subtract(payments.receivedFor(orderId));
        if (amount.compareTo(owed) > 0) {
            throw new BusinessRuleException("This payment is more than what is still owed on the order ("
                    + owed.stripTrailingZeros().toPlainString() + " " + order.getCurrency() + ")");
        }
        Payment payment = new Payment();
        payment.setCompanyId(order.getCompanyId());
        payment.setBranchId(order.getBranchId());
        payment.setOrderId(orderId);
        payment.setCustomerId(order.getCustomerId());
        payment.setClientReference(clientReference);
        payment.setMethod(request.method());
        payment.setAmount(amount);
        payment.setCurrency(order.getCurrency());
        payment.setNote(request.note() == null || request.note().isBlank() ? null : request.note().trim());
        payment.setReceivedAt(Instant.now());
        payment.setReference(numbers.next(order.getCompanyId(), PREFIX));
        if(order.getStage()!=null) {
            activity.deadline(order,null);
            activity.record(order,"PAYMENT_RECEIVED",null,true,false);
        }
        payments.saveAndFlush(payment);
        if (order.isScheduled() && "ACCEPTED".equals(order.getStage())
                && order.getDeposit().signum()>0 && payments.receivedFor(orderId).compareTo(order.getDeposit())>=0) {
            calendar.confirm(order);
            activity.transition(order,"CONFIRMED",null);
        }
        rewards.qualify(order.getCustomerId());
        rewards.completed(order,payments.receivedFor(orderId));
        return new Recorded(toView(payment), true);
    }

    @Transactional
    public void refund(Long id,com.webmall.rewards.Rewards.Refund request) {
        var ctx=CompanyContextHolder.require();
        var payment=payments.findForUpdate(id,ctx.companyId()).orElseThrow(()->new NotFoundException("Payment",id));
        accessPolicy.requireBranchPermission(Permission.PAYMENT_MANAGE,payment.getBranchId());
        var order=orders.findForUpdateOfCompany(payment.getOrderId(),ctx.companyId()).orElseThrow();
        if(payment.getStatus()!=PaymentStatus.RECEIVED || !"COMPLETED".equals(order.getStage())
            || payments.receivedFor(order.getId()).compareTo(order.getTotal())!=0)
            throw new BusinessRuleException("Only fully paid, completed orders can be refunded.");
        rewards.refund(order,payment,ctx.userId(),request);
    }

    @Transactional(readOnly=true)
    public java.util.List<com.webmall.rewards.Rewards.Returned> refunds(long id) {
        return rewards.refunds(get(id).orderId());
    }

    /** Voiding twice is harmless. A voided payment stays for history and counts for nothing. */
    @Transactional
    public PaymentView voidPayment(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        Payment payment = payments.findForUpdate(id, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Payment", id));
        accessPolicy.requireBranchPermission(Permission.PAYMENT_MANAGE, payment.getBranchId());
        if (payment.getStatus() == PaymentStatus.RECEIVED) {
            var order=orders.findForUpdateOfCompany(payment.getOrderId(),ctx.companyId()).orElseThrow();
            if(!rewards.refunds(order.getId()).isEmpty())
                throw new BusinessRuleException("An order with recorded refunds cannot be voided.");
            payment.setStatus(PaymentStatus.VOIDED);
            payment.setVoidedAt(Instant.now());
            rewards.reverse(order.getId());
            payments.saveAndFlush(payment);
            if(order.getStage()!=null) {
                if("SALE".equals(order.getOrderType()) && order.getStatus()==OrderStatus.PLACED && payments.receivedFor(order.getId()).signum()==0)
                    activity.deadline(order,activity.payment);
                activity.record(order,"PAYMENT_VOIDED",null,true,false);
            }
        }
        return toView(payment);
    }

    static PaymentView toView(Payment p) {
        return new PaymentView(p.getId(), p.getReference(), p.getOrderId(), p.getBranchId(), p.getMethod(),
                p.getStatus(), p.getAmount(), p.getCurrency(), p.getNote(), p.getReceivedAt(), p.getVoidedAt(),
                p.getVersion());
    }
}
