package com.webmall.sales.service;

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
import java.util.List;

/**
 * The money a company received for its orders. Nothing here moves money: staff record what came in (cash, a card
 * terminal, a bank transfer) against an order in their branch. The order row is locked first, so two payments recorded
 * at once can never add up to more than the order total; a payment is never deleted, only voided. The same
 * {@code clientReference} for the same order returns the payment already recorded.
 */
@Service
public class PaymentService {

    public record Recorded(PaymentView payment, boolean created) {
    }

    private static final String PREFIX = "PAY";

    private final PaymentRepository payments;
    private final SalesOrderRepository orders;
    private final DocumentNumbers numbers;
    private final AccessPolicy accessPolicy;

    public PaymentService(PaymentRepository payments, SalesOrderRepository orders, DocumentNumbers numbers,
                          AccessPolicy accessPolicy) {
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
        return new Recorded(toView(payments.saveAndFlush(payment)), true);
    }

    /** Voiding twice is harmless. A voided payment stays for history and counts for nothing. */
    @Transactional
    public PaymentView voidPayment(Long id) {
        CompanyContext ctx = CompanyContextHolder.require();
        Payment payment = payments.findForUpdate(id, ctx.companyId())
                .orElseThrow(() -> new NotFoundException("Payment", id));
        accessPolicy.requireBranchPermission(Permission.PAYMENT_MANAGE, payment.getBranchId());
        if (payment.getStatus() == PaymentStatus.RECEIVED) {
            payment.setStatus(PaymentStatus.VOIDED);
            payment.setVoidedAt(Instant.now());
            payments.saveAndFlush(payment);
        }
        return toView(payment);
    }

    static PaymentView toView(Payment p) {
        return new PaymentView(p.getId(), p.getReference(), p.getOrderId(), p.getBranchId(), p.getMethod(),
                p.getStatus(), p.getAmount(), p.getCurrency(), p.getNote(), p.getReceivedAt(), p.getVoidedAt(),
                p.getVersion());
    }
}
