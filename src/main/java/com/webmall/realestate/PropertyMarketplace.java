package com.webmall.realestate;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.webmall.catalog.service.ProductImages;
import com.webmall.shared.exception.NotFoundException;
import jakarta.validation.Valid;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.util.*;

/** Public property discovery. Only published, available listings of companies that still hold the license are visible. */
@RestController
@RequestMapping("/webmall/api/v1/marketplace/properties")
public class PropertyMarketplace {
    /** What makes a listing public. Uses the aliases p (product) and d (property_detail). */
    public static final String VISIBLE = "p.status='ACTIVE' and d.listing_status='PUBLISHED' and d.availability in ('AVAILABLE','RESERVED')"
            + " and exists(select 1 from company_feature cf where cf.company_id=p.company_id and cf.code='REALESTATE')";
    /** True when the company c has at least one public listing; used by the seller directory and public profile. */
    public static final String OFFERED = "exists(select 1 from property_detail d join product p on p.id=d.product_id"
            + " where d.company_id=c.id and " + VISIBLE + ")";

    // Coordinates are rounded to about a kilometre unless the broker chose to show the exact address.
    private static final String LAT = "(case when d.show_address then d.latitude else round(d.latitude,2) end)";
    private static final String LNG = "(case when d.show_address then d.longitude else round(d.longitude,2) end)";
    private static final String AREA = "(case when d.area_unit='SQFT' then coalesce(d.living_area,d.land_area)*0.092903"
            + " else coalesce(d.living_area,d.land_area) end)";
    private static final String FROM = " from product p join property_detail d on d.product_id=p.id and d.company_id=p.company_id"
            + " join company c on c.id=p.company_id join product_category k on k.id=p.category_id"
            + " join product_category g on g.id=k.parent_id where c.status='ACTIVE' and " + VISIBLE;
    private static final String COLUMNS = "select p.id,p.sku,p.name,p.sale_price,c.currency,d.transaction_type,d.rent_period,"
            + "d.price_negotiable,k.name as category,g.slug as grp,d.country,d.region,d.city,d.neighborhood,d.bedrooms,d.bathrooms,"
            + "d.living_area,d.land_area,d.area_unit,d.availability,c.display_name,"
            + "(case when c.storefront_published then c.storefront_slug end) as slug,c.verified," + LAT + " as lat," + LNG
            + " as lng,d.published_at";

    public record Card(long id, String reference, String title, BigDecimal price, String currency, String transactionType,
                       String rentPeriod, boolean negotiable, String category, String group, String country, String region,
                       String city, String neighborhood, Integer bedrooms, BigDecimal bathrooms, BigDecimal livingArea,
                       BigDecimal landArea, String areaUnit, String availability, String company, String companySlug,
                       boolean verified, BigDecimal latitude, BigDecimal longitude, Instant publishedAt, String coverUrl) {
        Card withCover(String url) {
            return new Card(id, reference, title, price, currency, transactionType, rentPeriod, negotiable, category, group, country,
                    region, city, neighborhood, bedrooms, bathrooms, livingArea, landArea, areaUnit, availability, company,
                    companySlug, verified, latitude, longitude, publishedAt, url);
        }
    }
    public record Page(List<Card> items, long total, boolean more) {}
    public record Contact(String broker, String phone, String email, String whatsapp) {}
    public record Detail(@JsonUnwrapped Card card, String description, Integer floors, Integer parking, Integer yearBuilt,
                         String furnished, String conditionState, LocalDate availableFrom, BigDecimal annualTax,
                         BigDecimal monthlyFees, String videoUrl, String tourUrl, String addressLine, String postalCode,
                         List<String> amenities, List<String> images, Contact contact, List<Card> related) {}
    public record Option(String slug, String name, String group) {}
    public record Count(String name, long count) {}
    public record Facets(List<Option> categories, List<Count> cities) {}

    private final JdbcClient db;
    private final ProductImages images;

    PropertyMarketplace(JdbcClient db, ProductImages images) {
        this.db = db;
        this.images = images;
    }

    // ---- search ----

    private static Card card(ResultSet rs) throws SQLException {
        return new Card(rs.getLong("id"), rs.getString("sku"), rs.getString("name"), rs.getBigDecimal("sale_price"),
                rs.getString("currency"), rs.getString("transaction_type"), rs.getString("rent_period"),
                rs.getBoolean("price_negotiable"), rs.getString("category"), rs.getString("grp").replace("property-", ""),
                rs.getString("country"), rs.getString("region"), rs.getString("city"), rs.getString("neighborhood"),
                rs.getObject("bedrooms", Integer.class), rs.getBigDecimal("bathrooms"), rs.getBigDecimal("living_area"),
                rs.getBigDecimal("land_area"), rs.getString("area_unit"), rs.getString("availability"),
                rs.getString("display_name"), rs.getString("slug"), rs.getBoolean("verified"), rs.getBigDecimal("lat"),
                rs.getBigDecimal("lng"), rs.getTimestamp("published_at").toInstant(), null);
    }

    private List<Card> withCovers(List<Card> cards) {
        var covers = images.primaryUrls(cards.stream().map(Card::id).toList());
        return cards.stream().map(card -> card.withCover(covers.get(card.id()))).toList();
    }

    /** The public cards among these ids, keyed by id. Ids that are not (or no longer) public are simply absent. */
    Map<Long, Card> cards(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        var found = db.sql(COLUMNS + FROM + " and p.id in (:ids)").param("ids", ids).query((rs, i) -> card(rs)).list();
        var result = new HashMap<Long, Card>();
        withCovers(found).forEach(card -> result.put(card.id(), card));
        return result;
    }

    @GetMapping
    public Page search(@Valid PropertyFilter filter) {
        String where = filter.where(LAT, LNG, AREA);
        String order = "area".equals(filter.sort())
                ? " order by " + AREA + " desc nulls last,p.id desc" : filter.order();
        int size = filter.pageSize();
        var rows = db.sql(COLUMNS + FROM + where + order + " limit :limit offset :offset").params(filter.params())
                .param("limit", size + 1).param("offset", filter.pageNumber() * size)
                .query((rs, i) -> card(rs)).list();
        boolean more = rows.size() > size;
        long total = db.sql("select count(*)" + FROM + where).params(filter.params()).query(Long.class).single();
        return new Page(withCovers(more ? rows.subList(0, size) : rows), total, more);
    }

    @GetMapping("/facets")
    public Facets facets() {
        var categories = db.sql("""
            select k.slug,k.name,g.slug from product_category k join product_category g on g.id=k.parent_id
            where k.category_type='PROPERTY' and k.status='ACTIVE' order by g.sort_order,k.sort_order
            """).query((rs, i) -> new Option(rs.getString(1), rs.getString(2), rs.getString(3).replace("property-", ""))).list();
        var cities = db.sql("select d.city,count(*)" + FROM + " group by d.city order by count(*) desc,d.city limit 50")
                .query((rs, i) -> new Count(rs.getString(1), rs.getLong(2))).list();
        return new Facets(categories, cities);
    }

    // ---- detail ----

    @GetMapping("/{id}")
    public Detail detail(@PathVariable long id) {
        var found = db.sql(COLUMNS + FROM + " and p.id=:id").param("id", id).query((rs, i) -> card(rs)).optional()
                .orElseThrow(() -> new NotFoundException("Property", id));
        var more = db.sql("""
            select p.description,d.floors,d.parking,d.year_built,d.furnished,d.condition_state,d.available_from,d.annual_tax,
                   d.monthly_fees,d.video_url,d.tour_url,
                   (case when d.show_address then d.address_line end) as address_line,
                   (case when d.show_address then d.postal_code end) as postal_code,
                   trim(concat(u.first_name,' ',coalesce(u.last_name,''))) as broker,u.phone as broker_phone,
                   (case when c.storefront_published then c.public_phone end) as public_phone,
                   (case when c.storefront_published then c.public_email end) as public_email,
                   (case when c.storefront_published then c.whatsapp end) as whatsapp
            from product p join property_detail d on d.product_id=p.id join company c on c.id=p.company_id
            left join app_user u on u.id=d.broker_user_id where p.id=?
            """).param(id).query((rs, i) -> new Object[]{rs.getString(1), rs.getObject(2, Integer.class), rs.getObject(3, Integer.class),
                rs.getObject(4, Integer.class), rs.getString(5), rs.getString(6), rs.getObject(7, LocalDate.class), rs.getBigDecimal(8),
                rs.getBigDecimal(9), rs.getString(10), rs.getString(11), rs.getString(12), rs.getString(13),
                new Contact(rs.getString(14), rs.getString(16) != null ? rs.getString(16) : rs.getString(15),
                        rs.getString(17), rs.getString(18))}).single();
        var amenities = db.sql("select amenity from property_amenity where product_id=? order by amenity").param(id)
                .query(String.class).list();
        var gallery = images.gallery(id).stream().map(ProductImages.Photo::url).toList();
        var related = db.sql(COLUMNS + FROM + " and p.id<>:id and (d.city=:city or g.slug=:group) and d.transaction_type=:type"
                        + " order by case when d.city=:city then 0 else 1 end,d.published_at desc limit 4")
                .param("id", id).param("city", found.city()).param("group", "property-" + found.group())
                .param("type", found.transactionType()).query((rs, i) -> card(rs)).list();
        return new Detail(found.withCover(gallery.isEmpty() ? null : gallery.get(0)), (String) more[0], (Integer) more[1],
                (Integer) more[2], (Integer) more[3], (String) more[4], (String) more[5], (LocalDate) more[6],
                (BigDecimal) more[7], (BigDecimal) more[8], (String) more[9], (String) more[10], (String) more[11],
                (String) more[12], amenities, gallery, (Contact) more[13], withCovers(related));
    }
}
