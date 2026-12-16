package com.webmall.catalog.service;

import com.webmall.catalog.api.CatalogLookup;
import com.webmall.catalog.api.VariantPricing;
import com.webmall.catalog.api.VariantRef;
import com.webmall.catalog.domain.Category;
import com.webmall.catalog.domain.ProductStatus;
import com.webmall.catalog.domain.Variant;
import com.webmall.catalog.repository.CategoryRepository;
import com.webmall.catalog.repository.VariantRepository;
import com.webmall.shared.api.PageView;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/** {@link CatalogLookup} implementation: always filters by merchant, so other modules cannot cross tenants. */
@Service
@Transactional(readOnly = true)
public class CatalogLookupService implements CatalogLookup {

    private final VariantRepository variants;
    private final CategoryRepository categories;

    public CatalogLookupService(VariantRepository variants, CategoryRepository categories) {
        this.variants = variants;
        this.categories = categories;
    }

    @Override
    public Optional<VariantRef> findVariant(Long merchantId, Long variantId) {
        return variants.findByIdAndMerchantId(variantId, merchantId).map(v -> toRef(v, tree()));
    }

    @Override
    public List<VariantRef> findVariants(Long merchantId, Collection<Long> variantIds) {
        if (variantIds.isEmpty()) {
            return List.of();
        }
        CategoryTree tree = tree();
        return variants.findByMerchantIdAndIdIn(merchantId, variantIds).stream().map(v -> toRef(v, tree)).toList();
    }

    @Override
    public List<Long> findVariantIds(Long merchantId, String text, Long categoryId, Long productId) {
        String pattern = "%" + (text == null ? "" : text.trim().toLowerCase(Locale.ROOT)) + "%";
        return variants.findIds(merchantId, categoryId, productId, pattern);
    }

    @Override
    public List<VariantPricing> findPricing(Long merchantId, Collection<Long> variantIds) {
        if (variantIds.isEmpty()) {
            return List.of();
        }
        return variants.findByMerchantIdAndIdIn(merchantId, variantIds).stream()
                .map(v -> new VariantPricing(v.getId(), v.getPrice(), v.getCostPrice())).toList();
    }

    @Override
    public PageView<VariantRef> searchVariants(Long merchantId, String text, int page, int size) {
        String pattern = "%" + (text == null ? "" : text.trim().toLowerCase(Locale.ROOT)) + "%";
        int safeSize = Math.min(Math.max(size, 1), 100);
        int safePage = Math.max(page, 0);
        CategoryTree tree = tree();
        List<VariantRef> rows = variants.search(merchantId, pattern, PageRequest.of(safePage, safeSize)).stream()
                .map(v -> toRef(v, tree)).toList();
        long total = variants.countSearch(merchantId, pattern);
        return new PageView<>(rows, safePage, safeSize, total, (int) Math.ceil(total / (double) safeSize));
    }

    /** The category tree is small global reference data, so reading it whole per call is cheap. */
    private CategoryTree tree() {
        return new CategoryTree(categories.findAllByOrderByParentIdAscSortOrderAscNameAsc());
    }

    private static VariantRef toRef(Variant v, CategoryTree tree) {
        String label = Stream.of(v.getOption1Value(), v.getOption2Value(), v.getOption3Value())
                .filter(s -> s != null && !s.isBlank()).reduce((a, b) -> a + " / " + b).orElse("");
        Long categoryId = v.getProduct().getCategoryId();
        Category own = tree.find(categoryId).orElse(null);
        Category top = tree.root(categoryId).orElse(own);
        String category = top == null ? null : top.getName();
        String sub = own == null || top == null || own.getId().equals(top.getId()) ? null : own.getName();
        return new VariantRef(v.getId(), v.getProduct().getId(), v.getProduct().getName(), v.getSku(), label,
                v.isActive(), v.getProduct().getStatus() == ProductStatus.ARCHIVED, categoryId, category, sub,
                v.getProduct().getUnitOfMeasure().name());
    }
}
