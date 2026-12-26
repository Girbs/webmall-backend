package com.webmall.catalog.web;

import com.webmall.catalog.api.CatalogDtos.CategoryView;
import com.webmall.catalog.api.CatalogDtos.ProductRequest;
import com.webmall.catalog.api.CatalogDtos.ProductView;
import com.webmall.catalog.api.CatalogDtos.SupplierRequest;
import com.webmall.catalog.api.CatalogDtos.SupplierView;
import com.webmall.catalog.service.ProductCategoryService;
import com.webmall.catalog.service.ProductService;
import com.webmall.catalog.service.SupplierService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Products, suppliers and the global category tree for the authenticated company. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me")
public class CatalogController {

    private final ProductService products;
    private final SupplierService suppliers;
    private final ProductCategoryService categories;

    public CatalogController(ProductService products, SupplierService suppliers, ProductCategoryService categories) {
        this.products = products;
        this.suppliers = suppliers;
        this.categories = categories;
    }

    @GetMapping("/product-categories")
    public List<CategoryView> categories() {
        return categories.list();
    }

    @GetMapping("/products")
    public List<ProductView> products() {
        return products.list();
    }

    @GetMapping("/products/{id}")
    public ProductView product(@PathVariable Long id) {
        return products.get(id);
    }

    @GetMapping("/products/{id}/listing-blockers")
    public List<String> listingBlockers(@PathVariable Long id) {
        return products.listingBlockers(id);
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    public ProductView createProduct(@Valid @RequestBody ProductRequest request) {
        return products.create(request);
    }

    @PutMapping("/products/{id}")
    public ProductView updateProduct(@PathVariable Long id, @Valid @RequestBody ProductRequest request) {
        return products.update(id, request);
    }

    @GetMapping("/suppliers")
    public List<SupplierView> suppliers() {
        return suppliers.list();
    }

    @PostMapping("/suppliers")
    @ResponseStatus(HttpStatus.CREATED)
    public SupplierView createSupplier(@Valid @RequestBody SupplierRequest request) {
        return suppliers.create(request);
    }

    @PutMapping("/suppliers/{id}")
    public SupplierView updateSupplier(@PathVariable Long id, @Valid @RequestBody SupplierRequest request) {
        return suppliers.update(id, request);
    }
}
