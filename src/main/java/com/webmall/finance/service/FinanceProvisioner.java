package com.webmall.finance.service;

import com.webmall.merchant.api.MerchantRegisteredEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Gives every new merchant its chart of accounts and expense categories. Runs synchronously inside the registration
 * transaction (plain @EventListener), so a merchant never exists without books. Merchants that existed before the
 * finance module get the same set on first use (see {@link ChartService#ensureChart}).
 */
@Component
public class FinanceProvisioner {

    private final ExpenseCategoryService categories;

    public FinanceProvisioner(ExpenseCategoryService categories) {
        this.categories = categories;
    }

    @EventListener
    @Order(10)
    public void onMerchantRegistered(MerchantRegisteredEvent event) {
        categories.ensureDefaults(event.merchantId());
    }
}
