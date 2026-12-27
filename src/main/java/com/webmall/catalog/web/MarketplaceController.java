package com.webmall.catalog.web;

import com.webmall.shared.exception.NotFoundException;
import com.webmall.catalog.repository.MarketplaceStock;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import com.webmall.catalog.service.ProductImages;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import static com.webmall.company.api.CompanyLookup.ONLINE_SELLER;
import static com.webmall.company.api.CompanyLookup.SELLER_KEY;

/** Only public projections leave this boundary. A product has one unit and one price across its lots. */
@RestController
@RequestMapping("/webmall/api/v1/marketplace")
public class MarketplaceController {
    private final JdbcClient db;

    private final ProductImages images;
    public MarketplaceController(JdbcClient db, ProductImages images) { this.db = db; this.images = images; }

    public record Listing(long id, String name, String imageUrl, String description, String unit,
                          BigDecimal price, String currency, String merchant, String slug, String category,
                          BigDecimal available) {
        Listing primary(String url) {
            return url == null ? this : new Listing(id,name,url,description,unit,price,currency,merchant,slug,category,available);
        }
    }
    public record Details(@JsonUnwrapped Listing listing, List<String> imageUrls) {}

    private List<Listing> withImages(List<Listing> rows) {
        var urls = images.primaryUrls(rows.stream().map(Listing::id).toList());
        return rows.stream().map(row -> row.primary(urls.get(row.id()))).toList();
    }
    public record Page(List<Listing> items, boolean more) {}
    public record Facet(String merchant, String slug, String category, String currency, String parentCategory, String city) {}

    private static final String CATALOG_FROM = """
            from product p
            join company c on c.id=p.company_id
            left join product_category k on k.id=p.category_id and k.status='ACTIVE'
            left join product_category parent on parent.id=k.parent_id and parent.status='ACTIVE'
            join (
            """ + MarketplaceStock.BY_PRODUCT + MarketplaceStock.GROUP + """
            ) stock on stock.product_id=p.id and stock.company_id=c.id
            """;
    private static final String ELIGIBLE = " where " + ONLINE_SELLER
            + " and p.status='ACTIVE' and p.online and p.sale_price>0 and stock.available>0 ";
    private static final String CATALOG = CATALOG_FROM + ELIGIBLE;
    private static final String PRODUCTS = """
            select p.id,p.name,p.image_url,p.description,p.unit,p.sale_price as price,c.currency,
                   c.display_name as merchant,k.name as category,stock.available,
            """ + SELLER_KEY + " as slug " + CATALOG;

    public record Seller(String slug, String merchant, String logoUrl, String tagline, String slogan, String description,
                         String website, String country, String cities, String businessCategory, String brandColor, String bannerKey) {}
    public record Directory(List<Seller> items, boolean more, long total, List<String> cities) {}

    private static final String RETAIL = "status='ACTIVE' and branch_type='RETAIL_STORE' and trim(city)<>''";
    private static final String SELLERS = "select " + SELLER_KEY + """
             as slug,c.display_name as merchant,c.country,c.business_category,
             case when c.storefront_published then c.brand_color end as brand_color,
             case when c.storefront_published then c.banner_key end as banner_key,
             case when c.storefront_published then c.logo_url end as logo_url,
             case when c.storefront_published then c.tagline end as tagline,
             case when c.storefront_published then c.slogan end as slogan,
             case when c.storefront_published then c.description end as description,
             case when c.storefront_published then c.website end as website,
             (select string_agg(distinct trim(city), ', ' order by trim(city)) from branch
              where company_id=c.id and
            """ + RETAIL + ") as cities from company c where " + ONLINE_SELLER;

    @GetMapping("/sellers")
    public Directory sellers(@RequestParam(defaultValue="") @Size(max=120) String q,
                             @RequestParam(defaultValue="") @Size(max=120) String city,
                             @RequestParam(defaultValue="") @Size(max=30) String category,
                             @RequestParam(defaultValue="0") @Min(0) @Max(100000) int page,
                             @RequestParam(defaultValue="24") @Min(1) @Max(60) int size) {
        String filters = """
                 and (:q='' or position(lower(:q) in lower(c.display_name)) > 0
                   or position(lower(:q) in lower(c.business_category)) > 0
                   or (c.storefront_published and (
                       position(lower(:q) in lower(c.storefront_slug)) > 0
                       or position(lower(:q) in lower(c.tagline)) > 0
                       or position(lower(:q) in lower(c.slogan)) > 0
                       or position(lower(:q) in lower(c.description)) > 0))
                   or exists (select 1 from branch where company_id=c.id and
                """ + RETAIL + " and position(lower(:q) in lower(city)) > 0))"
                + " and (:category='' or c.business_category=:category)"
                + " and (:city='' or exists (select 1 from branch where company_id=c.id and "
                + RETAIL + " and trim(city)=:city))";
        var params = java.util.Map.of("q", q.trim(), "city", city, "category", category);
        var rows = db.sql(SELLERS + filters + " order by case when lower(c.display_name)=lower(:q) then 0 when position(lower(:q) in lower(c.display_name)) > 0 then 1 else 2 end,c.display_name,c.id limit :limit offset :offset")
                .params(params).param("limit",size).param("offset",page*size).query(Seller.class).list();
        long total = db.sql("select count(*) from company c where " + ONLINE_SELLER + filters)
                .params(params).query(Long.class).single();
        var cities = db.sql("select distinct trim(city) from branch where " + RETAIL
                + " and company_id in (select c.id from company c where " + ONLINE_SELLER + ") order by 1")
                .query(String.class).list();
        return new Directory(rows, (long)(page+1)*size < total, total, cities);
    }

    @GetMapping(value="/sellers/{slug}/banner/{key}", produces="image/jpeg")
    public org.springframework.http.ResponseEntity<byte[]> banner(@PathVariable @Size(max=80) String slug,
                                                                 @PathVariable @Size(max=36) String key) {
        byte[] photo = db.sql("select b.photo from company_banner b join company c on b.company_id=c.id where "
                + ONLINE_SELLER + " and c.storefront_published and c.banner_key=:key and " + SELLER_KEY + "=:slug")
                .param("key",key).param("slug",slug).query((rs,i) -> rs.getBytes(1)).optional()
                .orElseThrow(() -> new NotFoundException("Banner", slug));
        return org.springframework.http.ResponseEntity.ok().header("Cache-Control","no-cache")
                .header("X-Content-Type-Options","nosniff").body(photo);
    }

    @GetMapping("/sellers/{slug}")
    public Seller seller(@PathVariable @Size(max=80) String slug) {
        return db.sql(SELLERS + " and " + SELLER_KEY + "=:slug").param("slug",slug)
                .query(Seller.class).optional().orElseThrow(() -> new NotFoundException("Seller",slug));
    }

    @org.springframework.beans.factory.annotation.Value("${WEBMALL_MARKETPLACE_ORIGIN:}")
    private String origin;

    @GetMapping(value="/sitemap.xml", produces="application/xml")
    public String sitemap() {
        String site = origin.trim().replaceFirst("/$", "");
        if (!site.matches("https://[a-zA-Z0-9.-]+") || site.endsWith(".railway.internal"))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
        StringBuilder xml = new StringBuilder("<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\">");
        for (String path : List.of("/", "/shop", "/businesses", "/about", "/help"))
            xml.append("<url><loc>").append(site).append(path).append("</loc></url>");
        db.sql("select p.id,p.name " + CATALOG + " order by p.id limit 49995").query((rs, n) -> {
            String slug = rs.getString("name").toLowerCase(java.util.Locale.ROOT)
                    .replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
            return "/product/" + rs.getLong("id") + "/" + (slug.isEmpty() ? "item" : slug);
        }).list().forEach(path -> xml.append("<url><loc>").append(site).append(path).append("</loc></url>"));
        return xml.append("</urlset>").toString();
    }

    @GetMapping("/filters")
    public List<Facet> filters() {
        return db.sql("select distinct c.display_name as merchant," + SELLER_KEY
                + " as slug,k.name as category,c.currency,parent.name as parent_category,store.city "
                + CATALOG_FROM + """
                    left join (select distinct company_id, trim(city) as city from branch
                               where status='ACTIVE' and branch_type='RETAIL_STORE' and trim(city)<>'') store
                    on store.company_id=c.id
                    """ + ELIGIBLE + " order by merchant,category").query(Facet.class).list();
    }

    @GetMapping("/items")
    public List<Listing> items(@RequestParam @Size(min=1,max=100) List<Long> ids) {
        return withImages(db.sql(PRODUCTS + " and p.id in (:ids)").param("ids", ids).query(Listing.class).list());
    }

    @GetMapping("/products/{id}")
    public Details product(@PathVariable long id) {
        var item = db.sql(PRODUCTS + " and p.id=?").param(id).query(Listing.class).optional()
                .orElseThrow(() -> new NotFoundException("Product", id));
        var urls = images.gallery(id).stream().map(ProductImages.Photo::url).toList();
        return new Details(urls.isEmpty() ? item : item.primary(urls.get(0)), urls);
    }

    @GetMapping("/products")
    public Page products(@RequestParam(defaultValue="") @Size(max=120) String q,
                         @RequestParam(defaultValue="") @Size(max=200) String category,
                         @RequestParam(defaultValue="") @Size(max=80) String merchant,
                         @RequestParam(defaultValue="") @Size(max=3) String currency,
                         @RequestParam(required=false) @PositiveOrZero BigDecimal min,
                         @RequestParam(required=false) @PositiveOrZero BigDecimal max,
                         @RequestParam(defaultValue="new") String sort,
                         @RequestParam(defaultValue="0") @Min(0) @Max(100000) int page,
                         @RequestParam(defaultValue="24") @Min(1) @Max(60) int size) {
        String search = q.trim();
        String order = switch (sort) {
            case "relevance" -> """
                    case when lower(p.name)=lower(:q) then 0
                         when lower(p.name) like lower(:prefix) escape '!' then 1
                         when lower(p.name) like lower(:term) escape '!' then 2
                         when lower(c.display_name)=lower(:q) then 3 else 4 end,
                    """;
            case "low" -> "c.currency,p.sale_price,";
            case "high" -> "c.currency,p.sale_price desc,";
            case "name" -> "p.name,";
            default -> "";
        };
        String sql = PRODUCTS + """
                 and (:q='' or lower(p.name) like lower(:term) escape '!' or lower(c.display_name) like lower(:term) escape '!'
                      or lower(k.name) like lower(:term) escape '!' or lower(parent.name) like lower(:term) escape '!'
                      or lower(p.description) like lower(:term) escape '!')
                 and (:category='' or k.name=:category or parent.name=:category)
                 and (:currency='' or c.currency=:currency)
                """ + (merchant.isBlank() ? "" : " and " + SELLER_KEY + "=:merchant")
                + (min == null ? "" : " and p.sale_price>=:min")
                + (max == null ? "" : " and p.sale_price<=:max")
                + " order by " + order + "p.id desc limit :limit offset :offset";
        String prefix = search.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        var query = db.sql(sql).param("q", search).param("term", "%" + prefix)
                .param("category", category).param("currency", currency)
                .param("limit", size+1).param("offset", page*size);
        if ("relevance".equals(sort)) query.param("prefix", prefix);
        if (!merchant.isBlank()) query.param("merchant", merchant);
        if (min != null) query.param("min", min);
        if (max != null) query.param("max", max);
        var rows = query.query(Listing.class).list();
        return new Page(withImages(rows.subList(0, Math.min(size, rows.size()))), rows.size()>size);
    }
}
