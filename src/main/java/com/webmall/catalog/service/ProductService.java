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
        return products.findByCompanyIdOrderByNameAsc(ctx.companyId()).stream()
                .filter(p -> !p.isInternalService() && !"PROPERTY".equals(p.getProductType())).map(ProductService::toView).toList();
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
                select c.status as company_status, c.sells_online, p.status, p.online, coalesce(stock.price,p.sale_price) as sale_price,
                       stock.product_id, stock.available, stock.active_lots, stock.frozen_lots
                from product p join company c on c.id=p.company_id
                left join (
                """ + MarketplaceStock.BY_PRODUCT + " and l.company_id=:company and v.product_id=:id "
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
        db.sql("select id from company where id=? for update").param(ctx.companyId()).query(Long.class).single();
        if (db.sql("select count(*) from product_variant v join product p on p.id=v.product_id where p.company_id=? and lower(v.sku)=lower(?)")
                .params(ctx.companyId(),sku).query(Integer.class).single()>0) {
            throw new BusinessRuleException("SKU '" + sku + "' is already used");
        }
        Product product = new Product();
        product.setCompanyId(ctx.companyId());
        product.setSku(sku);
        apply(product, request);
        products.saveAndFlush(product);
        db.sql("insert into product_variant(id,product_id,combination,label,sku,barcode) values (?,?,'default','',?,?)")
                .params(product.getId(),product.getId(),sku,product.getBarcode()).update();
        return toView(product);
    }

    /** The SKU is fixed after creation (stock history refers to it); everything else is editable. */
    @Transactional
    public ProductView update(Long id, ProductRequest request) {
        CompanyContext ctx = accessPolicy.requirePermission(Permission.PRODUCT_MANAGE);
        Product product = load(ctx.companyId(), id);
        if (request.version() == null || !request.version().equals(product.getVersion())) {
            throw new BusinessRuleException("This product was changed by someone else. Reload and retry.");
        }
        if (request.unit()!=null && request.unit()!=product.getUnit() && db.sql(
                "select count(*) from reception_line l join product_variant v on l.variant_id=v.id where v.product_id=?")
                .param(id).query(Long.class).single()>0)
            throw new BusinessRuleException("The unit cannot change after stock has been received.");
        apply(product, request);
        products.saveAndFlush(product);
        db.sql("update product_variant set barcode=? where id=?").params(product.getBarcode(),id).update();
        return toView(product);
    }

    @Override
    @Transactional(readOnly = true)
    public Product require(Long companyId, Long productId) {
        var result = byIds(companyId,List.of(productId)).get(productId);
        if (result == null) throw new NotFoundException("Product",productId);
        return result;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, Product> byIds(Long companyId, Collection<Long> productIds) {
        if (productIds.isEmpty()) {
            return Map.of();
        }
        return operational(companyId,productIds).stream().collect(Collectors.toMap(Product::getId,Function.identity()));
    }

    @Transactional(readOnly=true)
    public List<ProductView> options() {
        var ctx = accessPolicy.requirePermission(Permission.PRODUCT_VIEW);
        return operational(ctx.companyId(),null).stream().filter(p -> !p.isInternalService()).map(ProductService::toView).toList();
    }

    @Override
    @Transactional
    public Map<Long, Product> receiving(Long companyId, Collection<Long> variantIds) {
        if (variantIds.isEmpty()) return Map.of();
        db.sql("""
            select p.id from product p where company_id=:company and p.id in
            (select product_id from product_variant where id in (:ids)) order by p.id for update
            """).param("company",companyId).param("ids",variantIds).query(Long.class).list();
        return byIds(companyId,variantIds);
    }

    // The existing inventory and order APIs use productId as the sellable item identifier.
    // Project a detached item so operational lookups never mutate the parent JPA entity.
    private List<Product> operational(Long company, Collection<Long> ids) {
        var q = db.sql("""
            select p.*, v.id as item_id,v.label,v.sku as item_sku,v.barcode as item_barcode,
                   v.active,coalesce(v.price,p.sale_price) as item_price
            from product p join product_variant v on v.product_id=p.id where p.company_id=:company
            """ + (ids==null ? " and (v.id<>p.id or not p.varied) order by p.name,v.id" : " and v.id in (:ids)"))
                .param("company",company);
        if(ids!=null) q.param("ids",ids);
        return q.query((rs,i) -> {
            Product item = new Product();
            item.setCompanyId(company);
            item.setInternalService(rs.getBoolean("internal_service"));
            item.setProductType(rs.getString("product_type"));
            item.setPricingModel(rs.getString("pricing_model"));
            item.setBookingRequired(rs.getBoolean("booking_required"));
            item.setParentId(rs.getLong("id"));
            item.setCatalogUpdatedAt(rs.getTimestamp("updated_at").toInstant());
            item.setId(rs.getLong("item_id"));
            item.setSku(rs.getString("item_sku"));
            item.setName(rs.getString("name")+(rs.getString("label").isEmpty() ? "" : " · "+rs.getString("label")));
            item.setBarcode(rs.getString("item_barcode"));
            item.setTracking(rs.getString("tracking"));
            item.setSalePrice(rs.getBigDecimal("item_price"));
            item.setUnit(UnitOfMeasure.valueOf(rs.getString("unit")));
            item.setOnline(rs.getBoolean("online"));
            item.setInStore(rs.getBoolean("in_store"));
            item.setCategoryId(rs.getObject("category_id",Long.class));
            item.setImageUrl(rs.getString("image_url"));
            item.setStatus(rs.getBoolean("active") ? RecordStatus.valueOf(rs.getString("status")) : RecordStatus.INACTIVE);
            return item;
        }).list();
    }

    @Override
    @Transactional
    public long directService(long company) {
        db.sql("select id from company where id=? for update").param(company).query(Long.class).single();
        var existing = db.sql("select id from product where company_id=? and internal_service")
                .param(company).query(Long.class).optional();
        if (existing.isPresent()) return existing.get();
        var service = new Product();
        service.setCompanyId(company);
        service.setName("Professional engagement");
        service.setSku("WM-" + java.util.UUID.randomUUID());
        service.setProductType("SERVICE");
        service.setPricingModel("QUOTE");
        service.setInStore(false);
        service.setInternalService(true);
        products.saveAndFlush(service);
        db.sql("insert into product_variant(id,product_id,combination,label,sku) values (?,?,'default','',?)")
                .params(service.getId(),service.getId(),service.getSku()).update();
        return service.getId();
    }

    private Product load(Long companyId, Long id) {
        return products.findByIdAndCompanyId(id, companyId)
                .filter(p -> !p.isInternalService() && !"PROPERTY".equals(p.getProductType()))
                .orElseThrow(() -> new NotFoundException("Product", id));
    }

    private void apply(Product product, ProductRequest request) {
        if (request.categoryId() != null && !categories.existsByIdAndCategoryType(request.categoryId(), "PRODUCT")) {
            throw new BusinessRuleException("Category " + request.categoryId() + " does not exist");
        }
        if (request.online() != null) product.setOnline(request.online());
        if (request.inStore() != null) product.setInStore(request.inStore());
        product.setImageUrl(blank(request.imageUrl()));
        product.setName(request.name().trim());
        product.setDescription(blank(request.description()));
        if (request.productType()!=null) {
            if (product.getId()!=null && !product.getProductType().equals(request.productType()))
                throw new BusinessRuleException("Product type cannot change after creation");
            product.setProductType(request.productType());
        }
        if (request.pricingModel()!=null) product.setPricingModel(request.pricingModel());
        if ("SERVICE".equals(product.getProductType())) {
            product.setDurationMinutes(request.durationMinutes());
            product.setServiceLocation(blank(request.serviceLocation()));
        }
        if (request.bookingRequired()!=null) product.setBookingRequired(request.bookingRequired());
        if (!"SERVICE".equals(product.getProductType()) && (product.isBookingRequired()
                || !java.util.Set.of("FIXED","UNIT").contains(product.getPricingModel())))
            throw new BusinessRuleException("Only services support scheduling and time or quote pricing");
        var features = db.sql("select code from company_feature where company_id=?").param(product.getCompanyId()).query(String.class).list();
        if (!features.contains("SERVICE".equals(product.getProductType()) ? "SERVICES" : "COMMERCE"))
            throw new BusinessRuleException("Product type is unavailable for this license");
        if (product.isBookingRequired() && !features.contains("SCHEDULING"))
            throw new BusinessRuleException("Scheduling license required");
        product.setBrand(blank(request.brand()));
        product.setBarcode(blank(request.barcode()));
        product.setCategoryId(request.categoryId());
        product.setUnit(request.unit() == null ? UnitOfMeasure.UNIT : request.unit());
        product.setSalePrice(request.salePrice() == null ? BigDecimal.ZERO : request.salePrice());
        product.setStatus(request.status() == null ? RecordStatus.ACTIVE : request.status());
    }

    static ProductView toView(Product p) {
        return new ProductView(p.getId(), p.getSku(), p.getName(), p.getDescription(), p.getBrand(), p.getBarcode(),
                p.getCategoryId(), p.getUnit(), p.getSalePrice(), p.isOnline(), p.isInStore(),
                p.getImageUrl(), p.getStatus(), p.getUpdatedAt(), p.getVersion(),p.getTracking(),p.isVaried(),p.getProductType(),p.getPricingModel(),p.isBookingRequired(),p.getDurationMinutes(),p.getServiceLocation());
    }

    private static String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
