package com.webmall.catalog.web;

import com.webmall.shared.exception.NotFoundException;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

import static com.webmall.company.api.CompanyLookup.ONLINE_SELLER;
import static com.webmall.company.api.CompanyLookup.SELLER_KEY;

/** Only public projections leave this boundary. A product has one unit and one price across its lots. */
@RestController
@RequestMapping("/webmall/api/v1/marketplace")
public class MarketplaceController {
    private final JdbcClient db;

    public MarketplaceController(JdbcClient db) { this.db = db; }

    public record Listing(long id, String name, String imageUrl, String description, String unit,
                          BigDecimal price, String currency, String merchant, String slug, String category,
                          BigDecimal available) {}
    public record Page(List<Listing> items, boolean more) {}
    public record Facet(String merchant, String slug, String category, String currency, String parentCategory, String city) {}

    private static final String CATALOG_FROM = """
            from product p
            join company c on c.id=p.company_id
            left join product_category k on k.id=p.category_id and k.status='ACTIVE'
            left join product_category parent on parent.id=k.parent_id and parent.status='ACTIVE'
            join (
                select l.product_id, l.company_id, sum(l.quantity_received-coalesce(m.spent,0)) as available
                from reception_line l
                join reception r on r.id=l.reception_id and r.company_id=l.company_id and r.branch_id=l.branch_id
                join branch b on b.id=l.branch_id and b.company_id=l.company_id
                left join (select company_id,stock_id,sum(quantity) spent from lot_outflow
                           group by company_id,stock_id) m on m.stock_id=l.id and m.company_id=l.company_id
                where r.status='POSTED' and b.status='ACTIVE'
                and not exists (select 1 from stock_count sc where sc.company_id=l.company_id
                                and sc.branch_id=b.id and sc.status='OPEN')
                group by l.product_id,l.company_id
            ) stock on stock.product_id=p.id and stock.company_id=c.id
            """;
    private static final String ELIGIBLE = " where " + ONLINE_SELLER
            + " and p.status='ACTIVE' and p.online and p.sale_price>0 and stock.available>0 ";
    private static final String CATALOG = CATALOG_FROM + ELIGIBLE;
    private static final String PRODUCTS = """
            select p.id,p.name,p.image_url,p.description,p.unit,p.sale_price as price,c.currency,
                   c.display_name as merchant,k.name as category,stock.available,
            """ + SELLER_KEY + " as slug " + CATALOG;

    public record Seller(String slug, String merchant, String logoUrl, String tagline, String description,
                         String website, String country, String cities) {}
    public record Directory(List<Seller> items, boolean more) {}

    private static final String RETAIL = "status='ACTIVE' and branch_type='RETAIL_STORE' and trim(city)<>''";
    private static final String SELLERS = "select " + SELLER_KEY + """
             as slug,c.display_name as merchant,c.country,
             case when c.storefront_published then c.logo_url end as logo_url,
             case when c.storefront_published then c.tagline end as tagline,
             case when c.storefront_published then c.description end as description,
             case when c.storefront_published then c.website end as website,
             (select string_agg(distinct trim(city), ', ' order by trim(city)) from branch
              where company_id=c.id and
            """ + RETAIL + ") as cities from company c where " + ONLINE_SELLER;

    @GetMapping("/sellers")
    public Directory sellers(@RequestParam(defaultValue="") @Size(max=120) String q,
                             @RequestParam(defaultValue="") @Size(max=120) String city,
                             @RequestParam(defaultValue="0") @Min(0) @Max(100000) int page,
                             @RequestParam(defaultValue="24") @Min(1) @Max(60) int size) {
        String sql = SELLERS + " and position(lower(:q) in lower(c.display_name)) > 0"
                + " and (:city='' or exists (select 1 from branch where company_id=c.id and "
                + RETAIL + " and trim(city)=:city)) order by c.display_name,c.id limit :limit offset :offset";
        var rows = db.sql(sql).param("q",q.trim()).param("city",city).param("limit",size+1)
                .param("offset",page*size).query(Seller.class).list();
        return new Directory(rows.subList(0, Math.min(size,rows.size())), rows.size()>size);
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
        return db.sql(PRODUCTS + " and p.id in (:ids)").param("ids", ids).query(Listing.class).list();
    }

    @GetMapping("/products/{id}")
    public Listing product(@PathVariable long id) {
        return db.sql(PRODUCTS + " and p.id=?").param(id).query(Listing.class).optional()
                .orElseThrow(() -> new NotFoundException("Product", id));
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
        String order = switch (sort) {
            case "low" -> "c.currency,p.sale_price,";
            case "high" -> "c.currency,p.sale_price desc,";
            case "name" -> "p.name,";
            default -> "";
        };
        String sql = PRODUCTS + """
                 and (:q='' or lower(p.name) like lower(:term) escape '!' or lower(c.display_name) like lower(:term) escape '!')
                 and (:category='' or k.name=:category or parent.name=:category)
                 and (:currency='' or c.currency=:currency)
                """ + (merchant.isBlank() ? "" : " and " + SELLER_KEY + "=:merchant")
                + (min == null ? "" : " and p.sale_price>=:min")
                + (max == null ? "" : " and p.sale_price<=:max")
                + " order by " + order + "p.id desc limit :limit offset :offset";
        var query = db.sql(sql).param("q", q).param("term", "%" + q.trim().replace("!", "!!")
                        .replace("%", "!%").replace("_", "!_") + "%")
                .param("category", category).param("currency", currency)
                .param("limit", size+1).param("offset", page*size);
        if (!merchant.isBlank()) query.param("merchant", merchant);
        if (min != null) query.param("min", min);
        if (max != null) query.param("max", max);
        var rows = query.query(Listing.class).list();
        return new Page(rows.subList(0, Math.min(size, rows.size())), rows.size()>size);
    }
}
