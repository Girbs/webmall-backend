package com.webmall.catalog.web;

import com.webmall.shared.exception.NotFoundException;
import com.webmall.catalog.repository.MarketplaceStock;
import com.webmall.rewards.RewardService;
import com.webmall.rewards.RewardService.Offer;
import jakarta.validation.constraints.*;
import com.webmall.shared.media.MediaStorage;
import com.webmall.company.service.StorefrontBanner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.*;
import com.webmall.catalog.service.VariantCatalog;
import com.webmall.catalog.service.VariantCatalog.Spec;
import com.webmall.catalog.service.ProductImages;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import static com.webmall.company.api.CompanyLookup.*;


/** Only public projections leave this boundary. A product has one unit and one price across its lots. */
@RestController
@RequestMapping("/webmall/api/v1/marketplace")
public class MarketplaceController {
    private final JdbcClient db;

    private final ProductImages images;
    private final VariantCatalog variants;
    private final MediaStorage storage;
    private final RewardService rewards;
    public MarketplaceController(RewardService rewards,MediaStorage storage, JdbcClient db, ProductImages images, VariantCatalog variants) { this.rewards=rewards; this.storage = storage; this.variants=variants; this.db = db; this.images = images; }

    public record Listing(long id, String name, String imageUrl, String description, String brand, String unit,
                          BigDecimal price, String currency, String merchant, String slug, String category,
                          BigDecimal available, boolean varied, long parentId) {
        Listing primary(String url) {
            return url == null ? this : new Listing(id,name,url,description,brand,unit,price,currency,merchant,slug,category,available,varied,parentId);
        }
    }
    public record Priced(@JsonUnwrapped Listing listing, Offer offer) {}
    public record Configuration(long id,Map<String,String> attributes,BigDecimal price,BigDecimal available,
                                List<String> imageUrls,List<Spec> specs,Offer offer) {}
    public record Details(@JsonUnwrapped Listing listing,Offer offer,List<String> imageUrls,List<Configuration> variants,List<Spec> specs) {}
    private record Position(long id,BigDecimal price,BigDecimal available) {}

    private List<Listing> withImages(List<Listing> rows) {
        var urls = images.primaryUrls(rows.stream().map(Listing::id).toList());
        return rows.stream().map(row -> row.primary(urls.get(row.id()))).toList();
    }
    private List<Priced> priced(List<Listing> rows) {
        var offers=rewards.offers(rows.stream().map(Listing::parentId).distinct().toList());
        return rows.stream().map(row->new Priced(row,offers.get(row.id()))).toList();
    }
    public record Page(List<Priced> items, boolean more) {}
    public record Facet(String merchant, String slug, String category, String currency, String parentCategory, String city, String country, String brand,
                        BigDecimal minPrice, BigDecimal maxPrice) {}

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
            + " and p.status='ACTIVE' and p.online and stock.price>0 and stock.available>0 ";
    private static final String CATALOG = CATALOG_FROM + ELIGIBLE;
    private static final String PRODUCTS = """
            select p.id,p.id as parent_id,p.varied,p.name,p.image_url,p.description,p.brand,p.unit,stock.price as price,c.currency,
                   c.display_name as merchant,k.name as category,stock.available,
            """ + SELLER_KEY + " as slug " + CATALOG;

    public record Seller(String slug, String merchant, String logoUrl, String tagline, String slogan, String description,
                         String website, String country, String cities, String businessCategory, String brandColor, String bannerKey, boolean shopping, String publicEmail, String publicPhone, String whatsapp, String portfolioUrl, boolean serviceRequests, boolean scheduling, boolean verified, boolean properties) {}
    public record Hours(String city,int day,boolean closed,java.time.LocalTime opens,java.time.LocalTime closes) {}
    @GetMapping("/sellers/{slug}/hours")
    public List<Hours> hours(@PathVariable String slug) {
        return db.sql("""
            select b.city,h.day_of_week,h.closed,h.opens_at,h.closes_at
            from branch_operating_hours h join branch b on b.id=h.branch_id join company c on b.company_id=c.id
            where b.branch_type='RETAIL_STORE' and b.status='ACTIVE' and c.storefront_published and c.storefront_slug=?
            and """+" "+DIRECTORY+" order by b.id,h.day_of_week").param(slug)
            .query((r,i)->new Hours(r.getString(1),r.getInt(2),r.getBoolean(3),
                r.getObject(4,java.time.LocalTime.class),r.getObject(5,java.time.LocalTime.class))).list();
    }

    public record Offering(long id,String slug,String merchant,String name,String description,String imageUrl,
                           String pricingModel,BigDecimal price,String currency,boolean bookingRequired,Integer durationMinutes,String serviceLocation,boolean directSale,Offer offer) {}

    @GetMapping("/services")
    public List<Offering> services(@RequestParam(defaultValue="") String slug) {
        var rows=db.sql("""
            select p.id,c.storefront_slug,c.display_name,p.name,p.description,p.image_url,p.pricing_model,
                   p.sale_price,c.currency,p.booking_required,p.duration_minutes,p.service_location,
                   (not p.varied and not p.booking_required and p.pricing_model='FIXED' and p.sale_price>0
                    and exists(select 1 from product_variant v where v.product_id=p.id and v.id=p.id and v.active))
            from product p join company c on c.id=p.company_id
            where p.product_type='SERVICE' and not p.internal_service and p.online and p.status='ACTIVE'
              and c.storefront_published and c.offers_services and (?='' or c.storefront_slug=?)
              and exists(select 1 from company_feature f where f.company_id=c.id and f.code='SERVICES')
              and exists(select 1 from branch b where b.company_id=c.id and b.status='ACTIVE')
              and (not p.booking_required or exists(select 1 from company_feature f where f.company_id=c.id and f.code='SCHEDULING'))
              and """ + " " + DIRECTORY + " order by p.id desc limit 200").params(slug,slug)
            .query((r,i)->new Offering(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5),
                r.getString(6),r.getString(7),r.getBigDecimal(8),r.getString(9),r.getBoolean(10),r.getObject(11,Integer.class),r.getString(12),r.getBoolean(13),null)).list();
        var covers=images.primaryUrls(rows.stream().map(Offering::id).toList());
        // Only fixed-price direct purchases are discounted at order time, so only they may show a promotion.
        var direct=rows.stream().filter(o->o.directSale() && o.price()!=null).toList();
        Map<Long,Offer> offers=Map.of();
        if(!direct.isEmpty()) {
            record Owner(long id,long companyId) {}
            var owners=new HashMap<Long,Long>();
            db.sql("select id,company_id from product where id in (:ids)").param("ids",direct.stream().map(Offering::id).toList())
                .query(Owner.class).list().forEach(o->owners.put(o.id(),o.companyId()));
            offers=rewards.offers("SERVICE",direct.stream().filter(o->owners.containsKey(o.id()))
                .map(o->new RewardService.Listed(o.id(),owners.get(o.id()),o.currency(),o.price(),o.id(),null)).toList());
        }
        final var live=offers;
        return rows.stream().map(o -> new Offering(o.id(),o.slug(),o.merchant(),o.name(),o.description(),
            covers.getOrDefault(o.id(),o.imageUrl()),o.pricingModel(),o.price(),o.currency(),o.bookingRequired(),o.durationMinutes(),o.serviceLocation(),o.directSale(),
            o.directSale() ? live.get(o.id()) : null)).toList();
    }

    public record Directory(List<Seller> items, boolean more, long total, List<String> cities) {}

    private static final String RETAIL = "status='ACTIVE' and branch_type='RETAIL_STORE' and trim(city)<>''";
    private static final String SELLERS = "select " + SELLER_KEY + " " + """
             as slug,c.display_name as merchant,c.country,c.business_category,
             case when c.storefront_published then c.public_email end as public_email,
             case when c.storefront_published then c.public_phone end as public_phone,
             case when c.storefront_published then c.whatsapp end as whatsapp,
             case when c.storefront_published then c.portfolio_url end as portfolio_url,
             (c.sells_online and exists(select 1 from company_feature cf where cf.company_id=c.id and cf.code='COMMERCE')) as shopping,
             (""" + REQUESTS + """

                and exists(select 1 from branch b where b.company_id=c.id and b.status='ACTIVE')) as service_requests,
             (exists(select 1 from company_feature cf where cf.company_id=c.id and cf.code='SCHEDULING')
              and exists(select 1 from resource r where r.company_id=c.id and r.active)) as scheduling,c.verified,
             """ + "(" + com.webmall.realestate.PropertyMarketplace.OFFERED + ") as properties," + """
             case when c.storefront_published then c.brand_color end as brand_color,
             case when c.storefront_published then c.banner_key end as banner_key,
             case when c.storefront_published then case when c.logo_key is not null then c.logo_key
                  when c.logo_url like 'https://%' then c.logo_url end end as logo_url,
             case when c.storefront_published then c.tagline end as tagline,
             case when c.storefront_published then c.slogan end as slogan,
             case when c.storefront_published then c.description end as description,
             case when c.storefront_published then c.website end as website,
             (select string_agg(distinct trim(city), ', ' order by trim(city)) from branch
              where company_id=c.id and
            """ + RETAIL + ") as cities from company c where " + DIRECTORY;

    @GetMapping("/sellers")
    public Directory sellers(@RequestParam(defaultValue="") @Pattern(regexp="|SERVICES|ENTERTAINMENT") String area,
                             @RequestParam(defaultValue="") @Size(max=120) String q,
                             @RequestParam(defaultValue="relevance") @Pattern(regexp="relevance|az|za") String sort,
                             @RequestParam(defaultValue="") @Size(max=120) String city,
                             @RequestParam(defaultValue="") @Size(max=30) String category,
                             @RequestParam(defaultValue="0") @Min(0) @Max(100000) int page,
                             @RequestParam(defaultValue="24") @Min(1) @Max(60) int size) {
        String filters = """
                 and (:q='' or position(lower(:q) in lower(c.display_name)) > 0
                   or position(lower(:q) in lower(c.business_category)) > 0
                   or position(lower(:q) in lower(c.storefront_slug)) > 0
                   or (c.storefront_published and (
                       position(lower(:q) in lower(c.tagline)) > 0
                       or position(lower(:q) in lower(c.slogan)) > 0
                       or position(lower(:q) in lower(c.description)) > 0))
                   or exists (select 1 from branch where company_id=c.id and
                """ + RETAIL + " and position(lower(:q) in lower(city)) > 0))"
                + " and (:category='' or c.business_category=:category or exists (select 1 from company_category cc join product_category bc on bc.id=cc.category_id where cc.company_id=c.id and upper(bc.name)=:category and bc.status='ACTIVE'))"
                + " and (:city='' or exists (select 1 from branch where company_id=c.id and "
                + RETAIL + " and trim(city)=:city))";
        if (!area.isEmpty()) {
            filters += " and c.storefront_published and exists(select 1 from company_feature cf where cf.company_id=c.id and cf.code='SERVICES')";
            filters += "SERVICES".equals(area) ? " and c.offers_services" : """
                    and exists(select 1 from company_category cc join product_category k on k.id=cc.category_id
                    where cc.company_id=c.id and k.status='ACTIVE' and k.slug in ('business-entertainment','business-music'))
                    """;
        }
        var params = java.util.Map.of("q", q.trim(), "city", city, "category", category);
        String ordering = switch (sort) {
            case "az" -> "lower(c.display_name), c.id";
            case "za" -> "lower(c.display_name) desc, c.id";
            default -> "case when lower(c.display_name)=lower(:q) then 0 when position(lower(:q) in lower(c.display_name)) > 0 then 1 else 2 end,c.display_name,c.id";
        };
        var rows = db.sql(SELLERS + filters + " order by " + ordering + " limit :limit offset :offset")
                .params(params).param("limit",size).param("offset",page*size).query(Seller.class).list().stream().map(this::branding).toList();
        long total = db.sql("select count(*) from company c where " + DIRECTORY + filters)
                .params(params).query(Long.class).single();
        var cities = db.sql("select distinct trim(city) from branch where " + RETAIL
                + " and company_id in (select c.id from company c where " + DIRECTORY + ") order by 1")
                .query(String.class).list();
        return new Directory(rows, (long)(page+1)*size < total, total, cities);
    }

    private Seller branding(Seller s) {
        String logo = s.logoUrl();
        if (logo != null && logo.startsWith("merchants/")) logo = storage.url(logo);
        return new Seller(s.slug(), s.merchant(), logo, s.tagline(), s.slogan(), s.description(), s.website(),
                s.country(), s.cities(), s.businessCategory(), s.brandColor(), StorefrontBanner.identifier(s.bannerKey()),
                s.shopping(), s.publicEmail(), s.publicPhone(), s.whatsapp(), s.portfolioUrl(),s.serviceRequests(),s.scheduling(),s.verified(),s.properties());
    }

    @GetMapping("/sellers/{slug}/banner/{key}")
    public org.springframework.http.ResponseEntity<Void> banner(@PathVariable @Size(max=80) String slug,
                                                               @PathVariable @Size(max=36) String key) {
        String path = db.sql("select c.banner_key from company c where " + DIRECTORY
                + " and c.storefront_published and c.banner_key is not null and " + SELLER_KEY + "=:slug")
                .param("slug",slug).query(String.class).optional()
                .filter(value -> key.equals(StorefrontBanner.identifier(value)))
                .orElseThrow(() -> new NotFoundException("Banner", slug));
        return org.springframework.http.ResponseEntity.status(302).header("Cache-Control","private, no-store")
                .location(java.net.URI.create(storage.url(path))).build();
    }

    @GetMapping("/sellers/{slug}")
    public Seller seller(@PathVariable @Size(max=80) String slug) {
        return db.sql(SELLERS + " and " + SELLER_KEY + "=:slug").param("slug",slug)
                .query(Seller.class).optional().map(this::branding).orElseThrow(() -> new NotFoundException("Seller",slug));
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
        return db.sql("""
                select merchant,slug,category,currency,parent_category,city,country,brand,
                       min(price) as min_price,max(price) as max_price
                from (select c.display_name as merchant,
                """ + SELLER_KEY
                + " as slug,k.name as category,c.currency,parent.name as parent_category,store.city,c.country,p.brand,stock.price "
                + CATALOG_FROM + """
                    left join (select distinct company_id, trim(city) as city from branch
                               where status='ACTIVE' and branch_type='RETAIL_STORE' and trim(city)<>'') store
                    on store.company_id=c.id
                    """ + ELIGIBLE + """
                ) listings group by merchant,slug,category,currency,parent_category,city,country,brand
                order by merchant,category
                """).query(Facet.class).list();
    }

    @GetMapping("/items")
    public List<Priced> items(@RequestParam @Size(min=1,max=100) List<Long> ids) {
        var rows = new ArrayList<>(withImages(db.sql(PRODUCTS + " and p.id in (:ids)").param("ids", ids).query(Listing.class).list()));
        if (ids.stream().anyMatch(id -> id>=1000000000000L)) {
            String sql = """
                select opt.id,p.id as parent_id,false as varied,concat(p.name,' · ',opt.label) as name,
                       p.image_url,p.description,p.brand,p.unit,stock.price,c.currency,c.display_name as merchant,
                       k.name as category,stock.available,
                """ + SELLER_KEY + """
                 as slug from product p join company c on c.id=p.company_id
                 join product_variant opt on opt.product_id=p.id
                 left join product_category k on k.id=p.category_id and k.status='ACTIVE'
                 join (
                """ + MarketplaceStock.BY_VARIANT + " and v.id in (:ids) " + MarketplaceStock.VARIANT_GROUP
                    + ") stock on stock.variant_id=opt.id and stock.company_id=c.id " + ELIGIBLE + " and opt.id<>p.id";
            var options=db.sql(sql).param("ids",ids).query(Listing.class).list();
            var covers=images.variantCovers(options.stream().map(Listing::id).toList());
            options.forEach(item -> rows.add(item.primary(covers.get(item.id()))));
        }
        return priced(rows);
    }

    @GetMapping("/products/{id}")
    public Details product(@PathVariable long id) {
        var item = db.sql(PRODUCTS + " and p.id=?").param(id).query(Listing.class).optional()
                .orElseThrow(() -> new NotFoundException("Product", id));
        var offers=rewards.offers(List.of(id));
        var gallery = images.gallery(id);
        var urls = gallery.stream().filter(photo -> photo.variantId()==null && photo.valueId()==null)
                .map(ProductImages.Photo::url).toList();
        var specs=variants.specifications(id);
        List<Configuration> choices = new ArrayList<>();
        if (item.varied()) {
            var attrs=variants.attributes(id);
            var values=images.values(id);
            String sql = """
                select opt.id,coalesce(opt.price,p.sale_price) as price,coalesce(stock.available,0) as available
                from product_variant opt join product p on p.id=opt.product_id left join (
                """ + MarketplaceStock.BY_VARIANT + " and v.product_id=:id " + MarketplaceStock.VARIANT_GROUP
                    + ") stock on stock.variant_id=opt.id where opt.product_id=:id and opt.active and coalesce(opt.price,p.sale_price)>0 order by opt.id";
            for (var option:db.sql(sql).param("id",id).query(Position.class).list()) {
                var photos=gallery.stream().filter(photo -> photo.variantId()!=null ? photo.variantId()==option.id()
                        : photo.valueId()==null || values.getOrDefault(option.id(),Set.of()).contains(photo.valueId()))
                        .sorted(Comparator.comparingInt(photo -> photo.variantId()!=null ? 0 : photo.valueId()!=null ? 1 : 2))
                        .map(ProductImages.Photo::url).toList();
                choices.add(new Configuration(option.id(),attrs.get(option.id()),option.price(),option.available(),
                        photos,specs.getOrDefault(option.id(),List.of()),offers.get(option.id())));
            }
        }
        return new Details(urls.isEmpty() ? item : item.primary(urls.get(0)),offers.get(id),urls,choices,specs.getOrDefault(0L,List.of()));
    }

    @GetMapping("/products")
    public Page products(@RequestParam(defaultValue="") @Size(max=120) String q,
                         @RequestParam(defaultValue="") @Size(max=200) String category,
                         @RequestParam(defaultValue="") @Size(max=80) String merchant,
                         @RequestParam(defaultValue="") @Size(max=3) String currency,
                         @RequestParam(defaultValue="") @Size(max=100) String brand,
                         @RequestParam(defaultValue="") @Size(max=2) String country,
                         @RequestParam(defaultValue="") @Size(max=120) String city,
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
            case "low" -> "c.currency,stock.price,";
            case "high" -> "c.currency,stock.price desc,";
            case "name" -> "p.name,";
            default -> "";
        };
        String sql = PRODUCTS + """
                 and (:q='' or lower(p.name) like lower(:term) escape '!' or lower(c.display_name) like lower(:term) escape '!'
                      or lower(k.name) like lower(:term) escape '!' or lower(parent.name) like lower(:term) escape '!'
                      or lower(p.brand) like lower(:term) escape '!' or lower(p.description) like lower(:term) escape '!')
                 and (:category='' or k.name=:category or parent.name=:category)
                 and (:currency='' or c.currency=:currency)
                """ + (merchant.isBlank() ? "" : " and " + SELLER_KEY + "=:merchant")
                + (brand.isBlank() ? "" : " and lower(p.brand)=lower(:brand)")
                + (country.isBlank() ? "" : " and c.country=:country")
                + (city.isBlank() ? "" : " and exists (select 1 from branch where company_id=c.id and "
                        + RETAIL + " and lower(trim(city))=lower(:city))")
                + (min == null ? "" : " and stock.price>=:min")
                + (max == null ? "" : " and stock.price<=:max")
                + " order by " + order + "p.id desc limit :limit offset :offset";
        String prefix = search.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%";
        var query = db.sql(sql).param("q", search).param("term", "%" + prefix)
                .param("category", category).param("currency", currency)
                .param("limit", size+1).param("offset", page*size);
        if ("relevance".equals(sort)) query.param("prefix", prefix);
        if (!merchant.isBlank()) query.param("merchant", merchant);
        if (!brand.isBlank()) query.param("brand", brand.trim());
        if (!country.isBlank()) query.param("country", country.toUpperCase(Locale.ROOT));
        if (!city.isBlank()) query.param("city", city.trim());
        if (min != null) query.param("min", min);
        if (max != null) query.param("max", max);
        var rows = query.query(Listing.class).list();
        return new Page(priced(withImages(rows.subList(0, Math.min(size, rows.size())))), rows.size()>size);
    }
}
