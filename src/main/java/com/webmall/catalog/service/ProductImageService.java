package com.webmall.catalog.service;

import com.webmall.catalog.api.ImageOrderRequest;
import com.webmall.catalog.api.ImageRequest;
import com.webmall.catalog.api.ProductView;
import com.webmall.catalog.domain.CatalogProduct;
import com.webmall.catalog.domain.ProductImage;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.MerchantContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Images of a product. They are registered by https URL; uploading files needs storage and comes later. */
@Service
public class ProductImageService {

    private final CatalogProductService productService;
    private final AccessPolicy accessPolicy;

    public ProductImageService(CatalogProductService productService, AccessPolicy accessPolicy) {
        this.productService = productService;
        this.accessPolicy = accessPolicy;
    }

    @Transactional
    public ProductView add(Long productId, ImageRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.CATALOG_MANAGE);
        CatalogProduct product = productService.load(ctx.merchantId(), productId);
        if (product.getImages().size() >= ProductRules.MAX_IMAGES) {
            throw new BusinessRuleException("A product can have at most " + ProductRules.MAX_IMAGES + " images");
        }
        String url = checkUrl(request.url());
        if (product.getImages().stream().anyMatch(i -> i.getUrl().equalsIgnoreCase(url))) {
            throw new BusinessRuleException("This image is already on the product");
        }
        ProductImage image = new ProductImage();
        image.setMerchantId(ctx.merchantId());
        image.setProduct(product);
        image.setVariantId(checkVariant(product, request.variantId()));
        image.setUrl(url);
        image.setAltText(ProductRules.blank(request.altText()));
        image.setPosition(product.getImages().size());
        product.getImages().add(image);
        return productService.view(productService.save(product), ctx);
    }

    @Transactional
    public ProductView update(Long productId, Long imageId, ImageRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.CATALOG_MANAGE);
        CatalogProduct product = productService.load(ctx.merchantId(), productId);
        ProductImage image = find(product, imageId);
        String url = checkUrl(request.url());
        if (product.getImages().stream().anyMatch(i -> !i.getId().equals(imageId) && i.getUrl().equalsIgnoreCase(url))) {
            throw new BusinessRuleException("This image is already on the product");
        }
        image.setUrl(url);
        image.setAltText(ProductRules.blank(request.altText()));
        image.setVariantId(checkVariant(product, request.variantId()));
        return productService.view(productService.save(product), ctx);
    }

    @Transactional
    public ProductView remove(Long productId, Long imageId) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.CATALOG_MANAGE);
        CatalogProduct product = productService.load(ctx.merchantId(), productId);
        product.getImages().remove(find(product, imageId));
        renumber(product.getImages());
        return productService.view(productService.save(product), ctx);
    }

    /** The request must list every image of the product exactly once. */
    @Transactional
    public ProductView reorder(Long productId, ImageOrderRequest request) {
        MerchantContext ctx = accessPolicy.requirePermission(Permission.CATALOG_MANAGE);
        CatalogProduct product = productService.load(ctx.merchantId(), productId);
        Map<Long, ProductImage> byId = product.getImages().stream()
                .collect(Collectors.toMap(ProductImage::getId, Function.identity()));
        Set<Long> unique = new HashSet<>(request.imageIds());
        if (unique.size() != request.imageIds().size() || !unique.equals(byId.keySet())) {
            throw new BusinessRuleException("List every image of the product exactly once to reorder them");
        }
        int position = 0;
        for (Long id : request.imageIds()) {
            byId.get(id).setPosition(position++);
        }
        return productService.view(productService.save(product), ctx);
    }

    private static ProductImage find(CatalogProduct product, Long imageId) {
        return product.getImages().stream().filter(i -> i.getId().equals(imageId)).findFirst()
                .orElseThrow(() -> new NotFoundException("Image", imageId));
    }

    private static Long checkVariant(CatalogProduct product, Long variantId) {
        if (variantId != null && product.getVariants().stream().noneMatch(v -> v.getId().equals(variantId))) {
            throw new BusinessRuleException("The variant does not belong to this product");
        }
        return variantId;
    }

    /** Closes the gap left by a removed image, keeping the display order. */
    private static void renumber(List<ProductImage> images) {
        List<ProductImage> ordered = images.stream().sorted(Comparator.comparingInt(ProductImage::getPosition)).toList();
        int position = 0;
        for (ProductImage image : ordered) {
            image.setPosition(position++);
        }
    }

    /** https only: images are shown to shoppers, and plain http or other schemes would be mixed or unsafe content. */
    private static String checkUrl(String raw) {
        String url = raw.trim();
        try {
            URI uri = new URI(url);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getHost().isBlank()) {
                throw new BusinessRuleException("The image address must be a complete https:// link");
            }
        } catch (URISyntaxException e) {
            throw new BusinessRuleException("The image address is not a valid link");
        }
        return url;
    }
}
