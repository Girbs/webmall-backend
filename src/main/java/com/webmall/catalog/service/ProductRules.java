package com.webmall.catalog.service;

import com.webmall.catalog.api.ProductRequest;
import com.webmall.catalog.api.VariantRequest;
import com.webmall.catalog.domain.Variant;
import com.webmall.catalog.repository.VariantRepository;
import com.webmall.shared.exception.BusinessRuleException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/** Business rules for product options, variants, SKUs and prices, kept apart from the CRUD orchestration. */
@Component
class ProductRules {

    static final int MAX_IMAGES = 10;

    private final VariantRepository variants;

    ProductRules(VariantRepository variants) {
        this.variants = variants;
    }

    /** Trims the option names. They are filled in order (no option 2 without option 1) and must be different. */
    List<String> optionNames(ProductRequest request) {
        List<String> names = new ArrayList<>();
        boolean gap = false;
        for (String raw : new String[]{request.option1Name(), request.option2Name(), request.option3Name()}) {
            String name = blank(raw);
            if (name == null) {
                gap = true;
                continue;
            }
            if (gap) {
                throw new BusinessRuleException("Fill the product options in order: option 2 needs option 1, "
                        + "and option 3 needs option 2");
            }
            if (names.stream().anyMatch(existing -> existing.equalsIgnoreCase(name))) {
                throw new BusinessRuleException("Option names must be different from each other");
            }
            names.add(name);
        }
        return names;
    }

    /** Checks the variants against the product's options, inside the request only (no database access). */
    void validateVariants(List<String> optionNames, List<VariantRequest> requested) {
        int optionCount = optionNames.size();
        if (optionCount == 0 && requested.size() != 1) {
            throw new BusinessRuleException("A product without options has exactly one variant. "
                    + "Add an option such as Size or Color to sell several variants");
        }
        Set<String> skus = new HashSet<>();
        Set<String> combinations = new HashSet<>();
        Set<Long> ids = new HashSet<>();
        for (VariantRequest v : requested) {
            String sku = sku(v);
            if (!skus.add(sku)) {
                throw new BusinessRuleException("SKU " + sku + " is used by two variants of this product");
            }
            if (v.id() != null && !ids.add(v.id())) {
                throw new BusinessRuleException("The same variant was sent twice");
            }
            String[] values = values(v);
            List<String> combination = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                if (i < optionCount && values[i] == null) {
                    throw new BusinessRuleException("Variant " + sku + " needs a value for " + optionNames.get(i));
                }
                if (i >= optionCount && values[i] != null) {
                    throw new BusinessRuleException("Variant " + sku + " has a value for an option the product "
                            + "does not define");
                }
                if (values[i] != null) {
                    combination.add(values[i]);
                }
            }
            if (optionCount > 0 && !combinations.add(String.join("\u0001", combination).toLowerCase(Locale.ROOT))) {
                throw new BusinessRuleException("Two variants have the same options: "
                        + String.join(" / ", combination));
            }
            if (v.compareAtPrice() != null && v.compareAtPrice().compareTo(v.price()) < 0) {
                throw new BusinessRuleException("Variant " + sku + ": the compare-at price cannot be lower than the price");
            }
        }
    }

    /** A SKU is unique inside one merchant. A SKU already used by another product of the merchant is rejected. */
    void checkSkusAvailable(Long merchantId, Long productId, List<VariantRequest> requested) {
        for (VariantRequest v : requested) {
            String sku = sku(v);
            Optional<Variant> existing = variants.findByMerchantIdAndSkuIgnoreCase(merchantId, sku);
            if (existing.isPresent() && !existing.get().getProduct().getId().equals(productId)) {
                throw new BusinessRuleException("SKU " + sku + " is already used by another product");
            }
        }
    }

    static String sku(VariantRequest v) {
        return v.sku().trim().toUpperCase(Locale.ROOT);
    }

    static String[] values(VariantRequest v) {
        return new String[]{blank(v.option1Value()), blank(v.option2Value()), blank(v.option3Value())};
    }

    static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
