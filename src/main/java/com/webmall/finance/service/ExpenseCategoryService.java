package com.webmall.finance.service;

import com.webmall.finance.api.CategoryRequest;
import com.webmall.finance.api.CategoryView;
import com.webmall.finance.domain.AccountClass;
import com.webmall.finance.domain.ExpenseCategory;
import com.webmall.finance.domain.LedgerAccount;
import com.webmall.finance.domain.SystemAccounts;
import com.webmall.finance.repository.ExpenseCategoryRepository;
import com.webmall.finance.repository.LedgerAccountRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Operating-cost categories. Each category is booked to its own expense account, so the profit and loss statement
 * has one line per category. The three fee categories reuse the system fee accounts instead of getting new ones.
 */
@Service
public class ExpenseCategoryService {

    private static final Map<String, String> FEE_CATEGORIES = new LinkedHashMap<>();

    static {
        FEE_CATEGORIES.put("Marketplace Fees", SystemAccounts.MARKETPLACE_FEES);
        FEE_CATEGORIES.put("Payment Processing Fees", SystemAccounts.PROCESSING_FEES);
        FEE_CATEGORIES.put("Bank & Processing Fees", SystemAccounts.BANK_FEES);
    }

    private final ExpenseCategoryRepository categories;
    private final LedgerAccountRepository accounts;
    private final ChartService chart;
    private final AccessPolicy accessPolicy;

    public ExpenseCategoryService(ExpenseCategoryRepository categories, LedgerAccountRepository accounts,
                                  ChartService chart, AccessPolicy accessPolicy) {
        this.categories = categories;
        this.accounts = accounts;
        this.chart = chart;
        this.accessPolicy = accessPolicy;
    }

    /** Creates the default categories (and the chart they need) once. Safe to call any number of times. */
    @Transactional
    public void ensureDefaults(Long merchantId) {
        chart.ensureChart(merchantId);
        if (categories.existsByMerchantId(merchantId)) {
            return;
        }
        for (String name : SystemAccounts.expenseCategories()) {
            LedgerAccount account = chart.create(merchantId, AccountClass.EXPENSE, name, null, 6000, 6499);
            categories.save(new ExpenseCategory(merchantId, name, account.getId()));
        }
        FEE_CATEGORIES.forEach((name, key) ->
                categories.save(new ExpenseCategory(merchantId, name, chart.idOf(merchantId, key))));
        categories.flush();
    }

    @Transactional
    public List<CategoryView> list(boolean activeOnly) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.FINANCE_VIEW);
        ensureDefaults(ctx.merchantId());
        Map<Long, String> codes = accounts.findByMerchantIdOrderByCodeAsc(ctx.merchantId()).stream()
                .collect(Collectors.toMap(LedgerAccount::getId, LedgerAccount::getCode, (a, b) -> a));
        return categories.findByMerchantIdOrderByNameAsc(ctx.merchantId()).stream()
                .filter(c -> !activeOnly || c.isActive())
                .map(c -> new CategoryView(c.getId(), c.getName(), codes.get(c.getLedgerAccountId()), c.isActive()))
                .toList();
    }

    @Transactional
    public CategoryView create(CategoryRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.FINANCE_MANAGE);
        ensureDefaults(ctx.merchantId());
        String name = request.name().trim();
        if (categories.existsByMerchantIdAndNameIgnoreCase(ctx.merchantId(), name)) {
            throw new BusinessRuleException("An expense category named '" + name + "' already exists");
        }
        LedgerAccount account = chart.create(ctx.merchantId(), AccountClass.EXPENSE, name, null, 6000, 6499);
        ExpenseCategory saved = categories.saveAndFlush(new ExpenseCategory(ctx.merchantId(), name, account.getId()));
        return new CategoryView(saved.getId(), saved.getName(), account.getCode(), saved.isActive());
    }

    @Transactional
    public CategoryView update(Long id, CategoryRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.FINANCE_MANAGE);
        ExpenseCategory category = load(ctx.merchantId(), id);
        String name = request.name().trim();
        if (!name.equalsIgnoreCase(category.getName())
                && categories.existsByMerchantIdAndNameIgnoreCase(ctx.merchantId(), name)) {
            throw new BusinessRuleException("An expense category named '" + name + "' already exists");
        }
        category.setName(name);
        if (request.active() != null) {
            category.setActive(request.active());
        }
        ExpenseCategory saved = categories.saveAndFlush(category);
        String code = accounts.findByIdAndMerchantId(saved.getLedgerAccountId(), ctx.merchantId())
                .map(LedgerAccount::getCode).orElse(null);
        return new CategoryView(saved.getId(), saved.getName(), code, saved.isActive());
    }

    /** Used by the expense service; also proves the category belongs to the merchant and is in use. */
    @Transactional(readOnly = true)
    public ExpenseCategory require(Long merchantId, Long id) {
        ExpenseCategory category = load(merchantId, id);
        if (!category.isActive()) {
            throw new BusinessRuleException("The expense category '" + category.getName() + "' is not active");
        }
        return category;
    }

    @Transactional(readOnly = true)
    public Map<Long, String> names(Long merchantId) {
        return categories.findByMerchantIdOrderByNameAsc(merchantId).stream()
                .collect(Collectors.toMap(ExpenseCategory::getId, ExpenseCategory::getName, (a, b) -> a));
    }

    private ExpenseCategory load(Long merchantId, Long id) {
        return categories.findByIdAndMerchantId(id, merchantId)
                .orElseThrow(() -> new NotFoundException("Expense category", id));
    }
}
