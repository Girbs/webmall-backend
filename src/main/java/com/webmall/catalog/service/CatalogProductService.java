package com.webmall.catalog.service;

import com.webmall.shared.api.PageView;
import com.webmall.catalog.api.ProductRequest;
import com.webmall.catalog.api.ProductSummary;
import com.webmall.catalog.api.ProductView;
import com.webmall.catalog.api.VariantRequest;
import com.webmall.catalog.domain.Category;
import com.webmall.catalog.domain.CatalogProduct;
import com.webmall.catalog.domain.ProductStatus;
import com.webmall.catalog.domain.Variant;
import com.webmall.catalog.repository.CategoryRepository;
import com.webmall.catalog.repository.CatalogProductRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Products of the signed-in merchant. A product and its variants are validated and saved as one unit. */
@Service
public class CatalogProductService {

    private final CatalogProductRepository products;
    private final CategoryRepository categories;
    private final ProductRules rules;
    private final AccessPolicy accessPolicy;

    public CatalogProductService(CatalogProductRepository products, CategoryRepository categories, ProductRules rules,
                          AccessPolicy accessPolicy) {
        this.products = products;
        this.categories = categories;
        this.rules = rules;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public PageView<ProductSummary> list(String search, ProductStatus status, Long categoryId, int page, int size) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.CATALOG_VIEW);
        String text = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100),
                Sort.by(Sort.Direction.DESC, "updatedAt").and(Sort.by("id")));
        Page<CatalogProduct> found = products.search(ctx.merchantId(), status, categoryId, "%" + text + "%", pageable);
        CategoryTree tree = tree();
        List<ProductSummary> rows = found.getContent().stream()
                .map(p -> ProductMapper.toSummary(p, tree.path(p.getCategoryId()))).toList();
        return new PageView<>(rows, found.getNumber(), found.getSize(), found.getTotalElements(),
                found.getTotalPages());
    }

    @Transactional(readOnly = true)
    public ProductView get(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.CATALOG_VIEW);
        return view(load(ctx.merchantId(), id), ctx);
    }

    @Transactional
    public ProductView create(ProductRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.CATALOG_MANAGE);
        CatalogProduct product = new CatalogProduct();
        product.setMerchantId(ctx.merchantId());
        apply(ctx, product, request);
        return view(products.saveAndFlush(product), ctx);
    }

    @Transactional
    public ProductView update(Long id, ProductRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.CATALOG_MANAGE);
        CatalogProduct product = load(ctx.merchantId(), id);
        if (request.version() == null || !request.version().equals(product.getVersion())) {
            throw new BusinessRuleException("This product was changed by someone else. Reload and retry.");
        }
        apply(ctx, product, request);
        return view(products.saveAndFlush(product), ctx);
    }

    /** Archive keeps the product for history; restoring brings it back as a draft to be reviewed and re-activated. */
    @Transactional
    public ProductView setArchived(Long id, boolean archived) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.CATALOG_MANAGE);
        CatalogProduct product = load(ctx.merchantId(), id);
        product.setStatus(archived ? ProductStatus.ARCHIVED : ProductStatus.DRAFT);
        product.touch();
        return view(products.saveAndFlush(product), ctx);
    }

    /** Only drafts can be deleted: an active or archived product may already be referenced by orders and stock. */
    @Transactional
    public void delete(Long id) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.CATALOG_MANAGE);
        CatalogProduct product = load(ctx.merchantId(), id);
        if (product.getStatus() != ProductStatus.DRAFT) {
            throw new BusinessRuleException("Only draft products can be deleted. Archive this product instead.");
        }
        products.delete(product);
    }

    // ---- shared with ProductImageService ----

    CatalogProduct load(Long merchantId, Long id) {
        return products.findByIdAndMerchantId(id, merchantId).orElseThrow(() -> new NotFoundException("Product", id));
    }

    ProductView view(CatalogProduct product, MerchantContext ctx) {
        return ProductMapper.toView(product, tree().path(product.getCategoryId()),
                ctx.can(Permission.CATALOG_MANAGE));
    }

    CatalogProduct save(CatalogProduct product) {
        product.touch();
        return products.saveAndFlush(product);
    }

    // ---- internals ----

    private CategoryTree tree() {
        return new CategoryTree(categories.findAllByOrderByParentIdAscSortOrderAscNameAsc());
    }

    private void apply(MerchantContext ctx, CatalogProduct product, ProductRequest request) {
        boolean isNew = product.getId() == null;
        List<String> options = rules.optionNames(request);
        checkCategory(product.getCategoryId(), request.categoryId());
        rules.validateVariants(options, request.variants());
        rules.checkSkusAvailable(ctx.merchantId(), product.getId(), request.variants());
        ProductStatus status = resolveStatus(product, isNew, request);

        product.setName(request.name().trim());
        product.setDescription(ProductRules.blank(request.description()));
        product.setBrand(ProductRules.blank(request.brand()));
        product.setCategoryId(request.categoryId());
        if (request.unitOfMeasure() != null) {
            product.setUnitOfMeasure(request.unitOfMeasure());
        }
        product.setStatus(status);
        product.setOption1Name(options.size() > 0 ? options.get(0) : null);
        product.setOption2Name(options.size() > 1 ? options.get(1) : null);
        product.setOption3Name(options.size() > 2 ? options.get(2) : null);
        product.touch();
        syncVariants(product, request.variants());
    }

    /** A new or changed category must be an active leaf of the global tree. An unchanged one is left alone. */
    private void checkCategory(Long currentId, Long requestedId) {
        if (requestedId.equals(currentId)) {
            return;
        }
        CategoryTree tree = tree();
        Category category = tree.find(requestedId).orElseThrow(() -> new NotFoundException("Category", requestedId));
        if (!category.isActive()) {
            throw new BusinessRuleException("The category '" + category.getName() + "' is not available");
        }
        if (!tree.isLeaf(requestedId)) {
            throw new BusinessRuleException("Choose the most specific category: '" + tree.path(requestedId)
                    + "' has sub-categories");
        }
    }

    private ProductStatus resolveStatus(CatalogProduct product, boolean isNew, ProductRequest request) {
        ProductStatus current = isNew ? ProductStatus.DRAFT : product.getStatus();
        ProductStatus target = request.status() == null ? current : request.status();
        if (target == ProductStatus.ARCHIVED && current != ProductStatus.ARCHIVED) {
            throw new BusinessRuleException("Use the archive action to archive a product");
        }
        if (target == ProductStatus.ACTIVE
                && request.variants().stream().noneMatch(v -> v.active() == null || v.active())) {
            throw new BusinessRuleException("A product needs at least one active variant to be activated");
        }
        return target;
    }

    /** Updates the variants listed with an id, creates the ones without, and removes the ones left out. */
    private void syncVariants(CatalogProduct product, List<VariantRequest> requested) {
        Map<Long, Variant> existing = product.getVariants().stream()
                .collect(Collectors.toMap(Variant::getId, Function.identity()));
        Set<Long> kept = requested.stream().map(VariantRequest::id).filter(Objects::nonNull)
                .collect(Collectors.toSet());
        for (Long id : kept) {
            if (!existing.containsKey(id)) {
                throw new NotFoundException("Variant", id);
            }
        }
        List<Variant> removed = existing.values().stream().filter(v -> !kept.contains(v.getId())).toList();
        if (!removed.isEmpty()) {
            Set<Long> removedIds = removed.stream().map(Variant::getId).collect(Collectors.toSet());
            product.getImages().stream().filter(i -> removedIds.contains(i.getVariantId()))
                    .forEach(i -> i.setVariantId(null));
            product.getVariants().removeAll(removed);
            products.flush(); // delete first, so a SKU freed by this save can be reused by a new variant
        }
        int position = 0;
        for (VariantRequest r : requested) {
            Variant variant = r.id() == null ? null : existing.get(r.id());
            if (variant == null) {
                variant = new Variant();
                variant.setMerchantId(product.getMerchantId());
                variant.setProduct(product);
                product.getVariants().add(variant);
            }
            ProductMapper.apply(variant, r, position++);
        }
    }
}
