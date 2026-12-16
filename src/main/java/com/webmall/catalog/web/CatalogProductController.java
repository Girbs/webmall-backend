package com.webmall.catalog.web;

import com.webmall.catalog.api.ImageOrderRequest;
import com.webmall.catalog.api.ImageRequest;
import com.webmall.shared.api.PageView;
import com.webmall.catalog.api.ProductRequest;
import com.webmall.catalog.api.ProductStatusRequest;
import com.webmall.catalog.api.ProductSummary;
import com.webmall.catalog.api.ProductView;
import com.webmall.catalog.domain.ProductStatus;
import com.webmall.catalog.service.ProductImageService;
import com.webmall.catalog.service.CatalogProductService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/** Products of the authenticated merchant. The merchant comes from the security context, not the URL. */
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/catalog/products")
public class CatalogProductController {

    private final CatalogProductService products;
    private final ProductImageService images;

    public CatalogProductController(CatalogProductService products, ProductImageService images) {
        this.products = products;
        this.images = images;
    }

    @GetMapping
    public PageView<ProductSummary> list(@RequestParam(required = false) String search,
                                         @RequestParam(required = false) ProductStatus status,
                                         @RequestParam(required = false) Long categoryId,
                                         @RequestParam(defaultValue = "0") int page,
                                         @RequestParam(defaultValue = "20") int size) {
        return products.list(search, status, categoryId, page, size);
    }

    @GetMapping("/{id}")
    public ProductView get(@PathVariable Long id) {
        return products.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductView create(@Valid @RequestBody ProductRequest request) {
        return products.create(request);
    }

    @PutMapping("/{id}")
    public ProductView update(@PathVariable Long id, @Valid @RequestBody ProductRequest request) {
        return products.update(id, request);
    }

    @PatchMapping("/{id}/archive")
    public ProductView archive(@PathVariable Long id, @Valid @RequestBody ProductStatusRequest request) {
        return products.setArchived(id, request.archived());
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        products.delete(id);
    }

    @PostMapping("/{id}/images")
    @ResponseStatus(HttpStatus.CREATED)
    public ProductView addImage(@PathVariable Long id, @Valid @RequestBody ImageRequest request) {
        return images.add(id, request);
    }

    @PutMapping("/{id}/images/{imageId}")
    public ProductView updateImage(@PathVariable Long id, @PathVariable Long imageId,
                                   @Valid @RequestBody ImageRequest request) {
        return images.update(id, imageId, request);
    }

    @DeleteMapping("/{id}/images/{imageId}")
    public ProductView removeImage(@PathVariable Long id, @PathVariable Long imageId) {
        return images.remove(id, imageId);
    }

    @PutMapping("/{id}/images/order")
    public ProductView reorderImages(@PathVariable Long id, @Valid @RequestBody ImageOrderRequest request) {
        return images.reorder(id, request);
    }
}
