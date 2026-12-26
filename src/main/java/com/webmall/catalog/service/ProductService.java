package com.webmall.catalog.service;

import com.webmall.catalog.api.CatalogDtos.ProductRequest;
import com.webmall.catalog.api.CatalogDtos.ProductView;
import com.webmall.catalog.domain.Product;
import com.webmall.catalog.domain.UnitOfMeasure;
import com.webmall.catalog.repository.ProductCategoryRepository;
import com.webmall.catalog.repository.ProductRepository;
import com.webmall.catalog.repository.MarketplaceStock;
import org.springframework.jdbc.core.simple.JdbcClient;
import java.util.ArrayList;
import com.webmall.shared.domain.RecordStatus;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.Permission;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The company's product catalog. A product belongs to the company and is shared by all its branches, so these
 * permissions are checked where the person holds them (not per branch). Stock per branch is never stored here.
 */
@Service
public class ProductService implements ProductLookup {

    private final ProductRepository products;
    private final ProductCategoryRepository categories;
    private final AccessPolicy accessPolicy;

    private final JdbcClient db;

    public ProductService(ProductRepository products, ProductCategoryRepository categories, AccessPolicy accessPolicy, JdbcClient db) {
        this.db = db;
        this.products = products;
        this.categories = categories;
        this.accessPolicy = accessPolicy;
    }

    @Transactional(readOnly = true)
    public List<ProductView> list() {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.PRODUCT_VIEW);
        return products.findByCompanyIdOrderByNameAsc(ctx.companyId()).stream().map(ProductService::toView).toList();
    }

    @Transactional(readOnly = true)
    public ProductView get(Long id) {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.PRODUCT_VIEW);
        return toView(load(ctx.companyId(), id));
    }

    @Transactional(readOnly = true)
    public List<String> listingBlockers(Long id) {
        var ctx = accessPolicy.requirePermission(Permission.PRODUCT_VIEW);
        String sql = """
                select c.status as company_status, c.sells_online, p.status, p.online, p.sale_price,
                       stock.product_id, stock.available, stock.active_lots, stock.frozen_lots
                from product p join company c on c.id=p.company_id
                left join (
                """ + MarketplaceStock.BY_PRODUCT + " and l.company_id=:company and l.product_id=:id "
                + MarketplaceStock.GROUP + """
                ) stock on stock.company_id=p.company_id and stock.product_id=p.id
                where p.company_id=:company and p.id=:id
                """;
        return db.sql(sql).param("company", ctx.companyId()).param("id", id).query((rs, row) -> {
            List<String> reasons = new ArrayList<>();
            if (!"ACTIVE".equals(rs.getString("company_status"))) reasons.add("Company is inactive");
            if (!rs.getBoolean("sells_online")) reasons.add("Enable Online store in the business profile");
            if (!"ACTIVE".equals(rs.getString("status"))) reasons.add("Activate the product");
            if (!rs.getBoolean("online")) reasons.add("Select Online under Sales Channels");
            BigDecimal price = rs.getBigDecimal("sale_price");
            if (price == null || price.signum() <= 0) reasons.add("Set a positive sale price");
            if (rs.getObject("product_id") == null) reasons.add("No posted reception for this product");
            else if (rs.getLong("active_lots") == 0) reasons.add("Posted stock is in inactive branches");
            else if (rs.getBigDecimal("available").signum() <= 0) {
                reasons.add(rs.getLong("frozen_lots") > 0
                        ? "An open stock count blocks the remaining stock"
                        : "All posted stock is reserved or depleted");
            }
            return reasons;
        }).optional().orElseThrow(() -> new NotFoundException("Product", id));
    }

    @Transactional
    public ProductView create(ProductRequest request) {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.PRODUCT_MANAGE);
        String sku = request.sku().trim().toUpperCase();
        if (products.existsByCompanyIdAndSkuIgnoreCase(ctx.companyId(), sku)) {
            throw new BusinessRuleException("SKU '" + sku + "' is already used");
        }
        Product product = new Product();
        product.setCompanyId(ctx.companyId());
        product.setSku(sku);
        apply(product, request);
        return toView(products.save(product));
    }

    /** The SKU is fixed after creation (stock history refers to it); everything else is editable. */
    @Transactional
    public ProductView update(Long id, ProductRequest request) {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.PRODUCT_MANAGE);
        Product product = load(ctx.companyId(), id);
        if (request.version() == null || !request.version().equals(product.getVersion())) {
            throw new BusinessRuleException("This product was changed by someone else. Reload and retry.");
        }
        apply(product, request);
        return toView(products.saveAndFlush(product));
    }

    @Override
    @Transactional(readOnly = true)
    public Product require(Long companyId, Long productId) {
        return load(companyId, productId);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Product> byIds(Long companyId, Collection<Long> productIds) {
        if (productIds.isEmpty()) {
            return Map.of();
        }
        return products.findByCompanyIdAndIdIn(companyId, productIds).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));
    }

    private Product load(Long companyId, Long id) {
        return products.findByIdAndCompanyId(id, companyId).orElseThrow(() -> new NotFoundException("Product", id));
    }

    private void apply(Product product, ProductRequest request) {
        if (request.categoryId() != null && !categories.existsById(request.categoryId())) {
            throw new BusinessRuleException("Category " + request.categoryId() + " does not exist");
        }
        if (request.online() != null) product.setOnline(request.online());
        if (request.inStore() != null) product.setInStore(request.inStore());
        product.setImageUrl(blank(request.imageUrl()));
        product.setName(request.name().trim());
        product.setDescription(blank(request.description()));
        product.setBarcode(blank(request.barcode()));
        product.setCategoryId(request.categoryId());
        product.setUnit(request.unit() == null ? UnitOfMeasure.UNIT : request.unit());
        product.setSalePrice(request.salePrice() == null ? BigDecimal.ZERO : request.salePrice());
        product.setStatus(request.status() == null ? RecordStatus.ACTIVE : request.status());
    }

    static ProductView toView(Product p) {
        return new ProductView(p.getId(), p.getSku(), p.getName(), p.getDescription(), p.getBarcode(),
                p.getCategoryId(), p.getUnit(), p.getSalePrice(), p.isOnline(), p.isInStore(),
                p.getImageUrl(), p.getStatus(), p.getUpdatedAt(), p.getVersion());
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
