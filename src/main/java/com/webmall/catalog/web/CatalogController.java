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
import com.webmall.catalog.service.ProductImages;
import com.webmall.catalog.service.VariantCatalog;
import java.util.UUID;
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

    private final ProductImages images;

    @GetMapping("/products/{id}/images")
    public List<ProductImages.Photo> images(@PathVariable long id) {
        return images.list(id);
    }

    @PostMapping("/products/{id}/images/authorize")
    public ProductImages.Grant authorize(@PathVariable long id, @RequestBody ProductImages.Request request) {
        return images.authorize(id,request);
    }

    @PostMapping(value="/products/{id}/images/{grant}", consumes={"image/jpeg","image/png","image/webp"})
    public List<ProductImages.Photo> upload(@PathVariable long id, @PathVariable UUID grant,
            jakarta.servlet.http.HttpServletRequest request) throws java.io.IOException {
        return images.upload(id,grant,request.getContentType(),request.getInputStream());
    }

    @PutMapping("/products/{id}/images")
    public List<ProductImages.Photo> order(@PathVariable long id, @RequestBody List<String> ids) {
        return images.update(id,ids,null);
    }

    @DeleteMapping("/products/{id}/images/{imageId}")
    public List<ProductImages.Photo> remove(@PathVariable long id, @PathVariable UUID imageId) {
        return images.update(id,null,imageId.toString());
    }

    private final VariantCatalog variants;

    @GetMapping("/product-options")
    public List<ProductView> options() { return products.options(); }

    @GetMapping("/product-attributes")
    public List<VariantCatalog.Value> dictionary() { return variants.dictionary(); }

    @GetMapping("/products/{id}/configurations")
    public VariantCatalog.Setup configurations(@PathVariable long id) { return variants.get(id); }

    @PutMapping("/products/{id}/configurations")
    public VariantCatalog.Setup save(@PathVariable long id,@RequestBody VariantCatalog.Setup setup) {
        return variants.save(id,setup);
    }

    @PutMapping("/products/{id}/images/{imageId}/scope")
    public List<ProductImages.Photo> scope(@PathVariable long id,@PathVariable UUID imageId,
                                          @RequestBody ProductImages.Scope scope) {
        return images.scope(id,imageId,scope);
    }

    public CatalogController(VariantCatalog variants, ProductImages images, ProductService products, SupplierService suppliers, ProductCategoryService categories) {
        this.variants = variants;
        this.images = images;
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
