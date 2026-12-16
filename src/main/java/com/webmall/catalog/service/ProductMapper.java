package com.webmall.catalog.service;

import com.webmall.catalog.api.ImageView;
import com.webmall.catalog.api.ProductSummary;
import com.webmall.catalog.api.ProductView;
import com.webmall.catalog.api.VariantRequest;
import com.webmall.catalog.api.VariantView;
import com.webmall.catalog.domain.CatalogProduct;
import com.webmall.catalog.domain.ProductImage;
import com.webmall.catalog.domain.Variant;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

final class ProductMapper {

    private ProductMapper() {
    }

    /** {@code showCost} is false for callers who may not manage the catalog: the cost price is never sent to them. */
    /** Lists a product's variants and images in display order, whatever the in-memory collection order is. */
    static ProductView toView(CatalogProduct p, String categoryPath, boolean showCost) {
        List<VariantView> variants = p.getVariants().stream()
                .sorted(Comparator.comparingInt(Variant::getPosition))
                .map(v -> toView(v, showCost)).toList();
        List<ImageView> images = p.getImages().stream()
                .sorted(Comparator.comparingInt(ProductImage::getPosition))
                .map(ProductMapper::toView).toList();
        return new ProductView(p.getId(), p.getCategoryId(), categoryPath, p.getName(), p.getDescription(),
                p.getBrand(), p.getUnitOfMeasure(), p.getStatus(), p.getOption1Name(), p.getOption2Name(),
                p.getOption3Name(), variants, images, p.getCreatedAt(), p.getUpdatedAt(), p.getVersion());
    }

    static ProductSummary toSummary(CatalogProduct p, String categoryPath) {
        BigDecimal min = p.getVariants().stream().map(Variant::getPrice).min(Comparator.naturalOrder()).orElse(null);
        BigDecimal max = p.getVariants().stream().map(Variant::getPrice).max(Comparator.naturalOrder()).orElse(null);
        String image = p.getImages().isEmpty() ? null : p.getImages().get(0).getUrl();
        return new ProductSummary(p.getId(), p.getName(), p.getBrand(), p.getCategoryId(), categoryPath,
                p.getStatus(), p.getVariants().size(), min, max, image, p.getUpdatedAt());
    }

    static VariantView toView(Variant v, boolean showCost) {
        return new VariantView(v.getId(), v.getSku(), v.getOption1Value(), v.getOption2Value(), v.getOption3Value(),
                v.getPrice(), v.getCompareAtPrice(), showCost ? v.getCostPrice() : null, v.getBarcode(),
                v.isActive(), v.getPosition());
    }

    static ImageView toView(ProductImage i) {
        return new ImageView(i.getId(), i.getVariantId(), i.getUrl(), i.getAltText(), i.getPosition());
    }

    /** Copies the editable variant fields. The SKU is stored upper-case; option values are trimmed. */
    static void apply(Variant v, VariantRequest r, int position) {
        String[] values = ProductRules.values(r);
        v.setSku(ProductRules.sku(r));
        v.setOption1Value(values[0]);
        v.setOption2Value(values[1]);
        v.setOption3Value(values[2]);
        v.setPrice(r.price());
        v.setCompareAtPrice(r.compareAtPrice());
        v.setCostPrice(r.costPrice());
        v.setBarcode(ProductRules.blank(r.barcode()));
        v.setActive(r.active() == null || r.active());
        v.setPosition(position);
    }
}
