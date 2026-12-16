package com.webmall.finance.web;

import com.webmall.finance.api.AccountRequest;
import com.webmall.finance.api.AccountView;
import com.webmall.finance.api.CategoryRequest;
import com.webmall.finance.api.CategoryView;
import com.webmall.finance.service.ExpenseCategoryService;
import com.webmall.finance.service.FinancialAccountService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** The merchant's money accounts and expense categories. The merchant comes from the security context. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/finance")
public class FinanceAccountController {

    private final FinancialAccountService accounts;
    private final ExpenseCategoryService categories;

    public FinanceAccountController(FinancialAccountService accounts, ExpenseCategoryService categories) {
        this.accounts = accounts;
        this.categories = categories;
    }

    @GetMapping("/accounts")
    public List<AccountView> accounts(@RequestParam(defaultValue = "false") boolean activeOnly) {
        return accounts.list(activeOnly);
    }

    @GetMapping("/accounts/{id}")
    public AccountView account(@PathVariable Long id) {
        return accounts.get(id);
    }

    @PostMapping("/accounts")
    @ResponseStatus(HttpStatus.CREATED)
    public AccountView createAccount(@Valid @RequestBody AccountRequest request) {
        return accounts.create(request);
    }

    @PutMapping("/accounts/{id}")
    public AccountView updateAccount(@PathVariable Long id, @Valid @RequestBody AccountRequest request) {
        return accounts.update(id, request);
    }

    @GetMapping("/expense-categories")
    public List<CategoryView> categories(@RequestParam(defaultValue = "false") boolean activeOnly) {
        return categories.list(activeOnly);
    }

    @PostMapping("/expense-categories")
    @ResponseStatus(HttpStatus.CREATED)
    public CategoryView createCategory(@Valid @RequestBody CategoryRequest request) {
        return categories.create(request);
    }

    @PutMapping("/expense-categories/{id}")
    public CategoryView updateCategory(@PathVariable Long id, @Valid @RequestBody CategoryRequest request) {
        return categories.update(id, request);
    }
}
