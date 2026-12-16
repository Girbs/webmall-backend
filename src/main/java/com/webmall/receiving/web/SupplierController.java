package com.webmall.receiving.web;

import com.webmall.receiving.api.SupplierRequest;
import com.webmall.receiving.api.SupplierView;
import com.webmall.receiving.service.SupplierService;
import com.webmall.shared.api.PageView;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/webmall/api/v1/merchants/me/suppliers")
public class SupplierController {

    private final SupplierService suppliers;

    public SupplierController(SupplierService suppliers) {
        this.suppliers = suppliers;
    }

    @GetMapping
    public PageView<SupplierView> list(@RequestParam(required = false) String search,
                                       @RequestParam(defaultValue = "false") boolean activeOnly,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "20") int size) {
        return suppliers.list(search, activeOnly, page, size);
    }

    @GetMapping("/{id}")
    public SupplierView get(@PathVariable Long id) {
        return suppliers.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SupplierView create(@Valid @RequestBody SupplierRequest request) {
        return suppliers.create(request);
    }

    @PutMapping("/{id}")
    public SupplierView update(@PathVariable Long id, @Valid @RequestBody SupplierRequest request) {
        return suppliers.update(id, request);
    }
}
