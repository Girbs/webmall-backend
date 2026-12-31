package com.webmall.realestate;

import com.webmall.company.api.CompanyLookup;
import com.webmall.shared.api.PageView;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.CompanyContext;
import com.webmall.shared.security.Permission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Merchant Portal API for the property portfolio. Every call is scoped to the caller's company and Real Estate license. */
@Validated
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/properties")
@Transactional
public class PropertyManagement {
    private final JdbcClient db;
    private final AccessPolicy access;
    private final PropertyStore store;
    private final CompanyLookup companies;

    PropertyManagement(JdbcClient db, AccessPolicy access, PropertyStore store, CompanyLookup companies) {
        this.db = db;
        this.access = access;
        this.store = store;
        this.companies = companies;
    }

    public record Row(long id, String reference, String title, BigDecimal price, String currency, String transactionType,
                      String category, String city, String listingStatus, String availability, String broker,
                      Instant updatedAt, long inquiries) {}
    public record Category(long id, String name, String group, List<String> required, List<String> hidden) {}
    public record Broker(long id, String name) {}
    public record Availability(@NotNull @Pattern(regexp = "AVAILABLE|RESERVED|SOLD|RENTED|UNAVAILABLE") String value) {}
    public record Summary(long published, long draft, long archived, long forSale, long forRent, long closed,
                          long newInquiries, long unanswered, long recommended) {}

    // The company-context interceptor grants PROPERTY_* only while the REALESTATE license is active.
    private CompanyContext manage() { return access.requirePermission(Permission.PROPERTY_MANAGE); }

    private CompanyContext view() { return access.requirePermission(Permission.PROPERTY_VIEW); }

    @GetMapping("/categories")
    @Transactional(readOnly = true)
    public List<Category> categories() {
        view();
        return db.sql("""
            select k.id,k.name,g.name as grp,g.slug from product_category k join product_category g on g.id=k.parent_id
            where k.category_type='PROPERTY' and k.status='ACTIVE' order by g.sort_order,k.sort_order,k.name
            """).query((rs, i) -> {
                var rule = PropertyRules.of(rs.getString("slug"));
                return new Category(rs.getLong("id"), rs.getString("name"), rs.getString("grp"), rule.required(), rule.hidden());
            }).list();
    }

    @GetMapping("/brokers")
    @Transactional(readOnly = true)
    public List<Broker> brokers() {
        var ctx = view();
        return db.sql("""
            select u.id,trim(concat(u.first_name,' ',coalesce(u.last_name,''))) from company_user m join app_user u on u.id=m.user_id
            where m.company_id=? and m.status='ACTIVE' order by u.first_name,u.id
            """).param(ctx.companyId()).query((rs, i) -> new Broker(rs.getLong(1), rs.getString(2))).list();
    }

    // ---- listing and detail ----

    @GetMapping
    @Transactional(readOnly = true)
    public PageView<Row> list(@RequestParam(defaultValue = "") @Size(max = 100) String q,
                              @RequestParam(defaultValue = "") @Pattern(regexp = "|DRAFT|PUBLISHED|ARCHIVED|SUSPENDED") String status,
                              @RequestParam(defaultValue = "") @Pattern(regexp = "|SALE|RENT|LEASE|SHORT_TERM|VACATION") String type,
                              @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
                              @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        var ctx = view();
        String from = """
            from product p join property_detail d on d.product_id=p.id and d.company_id=p.company_id
            join product_category k on k.id=p.category_id left join app_user b on b.id=d.broker_user_id
            where p.company_id=:company and (:status='' or d.listing_status=:status) and (:type='' or d.transaction_type=:type)
              and (:q='' or position(lower(:q) in lower(p.name))>0 or position(lower(:q) in lower(p.sku))>0
                   or position(lower(:q) in lower(d.city))>0)
            """;
        String currency = companies.getView(ctx.companyId()).currency();
        var rows = db.sql("""
            select p.id,p.sku,p.name,p.sale_price,d.transaction_type,k.name as category,d.city,d.listing_status,d.availability,
                   b.first_name,p.updated_at,
                   (select count(*) from property_inquiry i where i.product_id=p.id) as inquiries
            """ + from + " order by p.updated_at desc,p.id desc limit :limit offset :offset")
                .param("company", ctx.companyId()).param("status", status).param("type", type).param("q", q.trim())
                .param("limit", size).param("offset", page * size)
                .query((rs, i) -> new Row(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4), currency,
                        rs.getString(5), rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
                        rs.getTimestamp(11).toInstant(), rs.getLong(12))).list();
        long total = db.sql("select count(*) " + from).param("company", ctx.companyId()).param("status", status)
                .param("type", type).param("q", q.trim()).query(Long.class).single();
        return new PageView<>(rows, page, size, total, (int) ((total + size - 1) / size));
    }

    @GetMapping("/summary")
    @Transactional(readOnly = true)
    public Summary summary() {
        var ctx = view();
        return db.sql("""
            select
              coalesce(sum(case when d.listing_status='PUBLISHED' then 1 else 0 end),0),
              coalesce(sum(case when d.listing_status='DRAFT' then 1 else 0 end),0),
              coalesce(sum(case when d.listing_status='ARCHIVED' then 1 else 0 end),0),
              coalesce(sum(case when d.listing_status='PUBLISHED' and d.transaction_type='SALE' then 1 else 0 end),0),
              coalesce(sum(case when d.listing_status='PUBLISHED' and d.transaction_type<>'SALE' then 1 else 0 end),0),
              coalesce(sum(case when d.availability in ('SOLD','RENTED') then 1 else 0 end),0),
              (select count(*) from property_inquiry i where i.company_id=:company and i.status='NEW'),
              (select count(*) from property_inquiry i where i.company_id=:company and i.status in ('NEW','IN_PROGRESS')
                 and i.created_at < current_timestamp - interval '1' day),
              (select count(*) from property_recommendation r where r.company_id=:company
                 and r.created_at > current_timestamp - interval '30' day)
            from property_detail d where d.company_id=:company
            """).param("company", ctx.companyId()).query((rs, i) -> new Summary(rs.getLong(1), rs.getLong(2), rs.getLong(3),
                rs.getLong(4), rs.getLong(5), rs.getLong(6), rs.getLong(7), rs.getLong(8), rs.getLong(9))).single();
    }

    @GetMapping("/{id}")
    @Transactional(readOnly = true)
    public Map<String, Object> get(@PathVariable long id) {
        var ctx = view();
        var form = store.require(ctx.companyId(), id);
        var state = db.sql("select listing_status,availability from property_detail where product_id=?").param(id)
                .query((rs, i) -> new String[]{rs.getString(1), rs.getString(2)}).single();
        return Map.of("id", id, "form", form, "listingStatus", state[0], "availability", state[1],
                "currency", companies.getView(ctx.companyId()).currency());
    }

    @PostMapping
    public Map<String, Long> create(@Valid @RequestBody PropertyForm form) {
        var ctx = manage();
        form.check(PropertyRules.of(store.group(form.categoryId())));
        db.sql("select id from company where id=? for update").param(ctx.companyId()).query(Long.class).single();
        return Map.of("id", store.create(ctx.companyId(), ctx.userId(), ctx.email(), form));
    }

    @PutMapping("/{id}")
    public void update(@PathVariable long id, @Valid @RequestBody PropertyForm form) {
        var ctx = manage();
        lock(ctx, id);
        form.check(PropertyRules.of(store.group(form.categoryId())));
        store.update(ctx.companyId(), id, ctx.email(), form);
    }

    // ---- lifecycle ----

    /** Locks the listing row and returns its state, so two brokers cannot move the same property at once. */
    private String lock(CompanyContext ctx, long id) {
        return db.sql("select listing_status from property_detail where product_id=? and company_id=? for update")
                .params(id, ctx.companyId()).query(String.class).optional()
                .orElseThrow(() -> new NotFoundException("Property", id));
    }

    private String unsuspended(CompanyContext ctx, long id) {
        String state = lock(ctx, id);
        if ("SUSPENDED".equals(state)) throw new BusinessRuleException("Webmall suspended this listing. Contact support.");
        return state;
    }

    private void setStatus(long id, String status) {
        db.sql("update property_detail set listing_status=? where product_id=?").params(status, id).update();
    }

    @PostMapping("/{id}/publish")
    public void publish(@PathVariable long id) {
        var ctx = manage();
        unsuspended(ctx, id);
        var form = store.require(ctx.companyId(), id);
        PropertyRules.requireComplete(PropertyRules.of(store.group(form.categoryId())), form.specifications());
        if (form.price().signum() <= 0) throw new BusinessRuleException("Set an asking price before publishing");
        if (!"ACTIVE".equals(db.sql("select status from company where id=?").param(ctx.companyId()).query(String.class).single()))
            throw new BusinessRuleException("Company is inactive");
        db.sql("update property_detail set listing_status='PUBLISHED',published_at=coalesce(published_at,current_timestamp) where product_id=?")
                .param(id).update();
    }

    @PostMapping("/{id}/unpublish")
    public void unpublish(@PathVariable long id) {
        unsuspended(manage(), id);
        setStatus(id, "DRAFT");
    }

    @PostMapping("/{id}/archive")
    public void archive(@PathVariable long id) {
        unsuspended(manage(), id);
        setStatus(id, "ARCHIVED");
    }

    @PutMapping("/{id}/availability")
    public void availability(@PathVariable long id, @Valid @RequestBody Availability change) {
        lock(manage(), id);
        db.sql("update property_detail set availability=? where product_id=?").params(change.value(), id).update();
    }

    @PostMapping("/{id}/duplicate")
    public Map<String, Long> duplicate(@PathVariable long id) {
        var ctx = manage();
        lock(ctx, id);
        var s = store.require(ctx.companyId(), id);
        String base = s.reference().length() > 50 ? s.reference().substring(0, 50) : s.reference();
        String reference;
        int copy = 1;
        do {
            reference = base + "-C" + copy++;
        } while (db.sql("select count(*) from product where company_id=? and lower(sku)=lower(?)")
                .params(ctx.companyId(), reference).query(Integer.class).single() > 0);
        var duplicate = new PropertyForm(reference, s.title(), s.description(), s.categoryId(), s.transactionType(),
                s.rentPeriod(), s.price(), s.negotiable(), s.brokerId(), s.country(), s.region(), s.city(), s.neighborhood(),
                s.addressLine(), s.postalCode(), s.showAddress(), s.latitude(), s.longitude(), s.bedrooms(), s.bathrooms(),
                s.livingArea(), s.landArea(), s.areaUnit(), s.floors(), s.parking(), s.yearBuilt(), s.furnished(),
                s.conditionState(), s.availableFrom(), s.annualTax(), s.monthlyFees(), s.videoUrl(), s.tourUrl(), s.amenities(), null);
        return Map.of("id", store.create(ctx.companyId(), ctx.userId(), ctx.email(), duplicate));
    }
}
