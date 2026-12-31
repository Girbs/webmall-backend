package com.webmall.realestate;

import jakarta.validation.constraints.*;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/** Public search filters. Every value is bound as a parameter; only the sort order maps to a fixed SQL fragment. */
public record PropertyFilter(
        @Size(max = 120) String q, @Pattern(regexp = "|SALE|RENT|LEASE|SHORT_TERM|VACATION") String type,
        @Pattern(regexp = "|residential|commercial|land") String group, @Size(max = 80) String category,
        @Size(max = 2) String country, @Size(max = 80) String city, @Size(max = 80) String merchant,
        @PositiveOrZero BigDecimal min, @PositiveOrZero BigDecimal max, @Min(0) @Max(99) Integer bedrooms,
        @Min(0) @Max(99) Integer bathrooms, @PositiveOrZero BigDecimal minArea, @PositiveOrZero BigDecimal maxArea,
        @Pattern(regexp = "|POOL|GARAGE|GARDEN|BALCONY|ELEVATOR|AIR_CONDITIONING|HEATING|FIREPLACE|SECURITY|GYM|LAUNDRY|STORAGE|WATERFRONT|ACCESSIBLE|PETS_ALLOWED|INTERNET") String amenity,
        @DecimalMin("-90") @DecimalMax("90") BigDecimal south, @DecimalMin("-90") @DecimalMax("90") BigDecimal north,
        @DecimalMin("-180") @DecimalMax("180") BigDecimal west, @DecimalMin("-180") @DecimalMax("180") BigDecimal east,
        @Pattern(regexp = "|new|price_asc|price_desc|area") String sort,
        @Min(0) @Max(100000) Integer page, @Min(1) @Max(60) Integer size) {

    private static String text(String value) { return value == null ? "" : value.trim(); }

    int pageNumber() { return page == null ? 0 : page; }

    int pageSize() { return size == null ? 24 : size; }

    Map<String, Object> params() {
        var values = new HashMap<String, Object>();
        values.put("q", text(q)); values.put("type", text(type)); values.put("grp", text(group));
        values.put("category", text(category)); values.put("country", text(country).toUpperCase(java.util.Locale.ROOT));
        values.put("city", text(city)); values.put("merchant", text(merchant)); values.put("amenity", text(amenity));
        values.put("min", min); values.put("max", max); values.put("beds", bedrooms); values.put("baths", bathrooms);
        values.put("minArea", minArea); values.put("maxArea", maxArea);
        values.put("south", south); values.put("north", north); values.put("west", west); values.put("east", east);
        return values;
    }

    /** Appended after the listing's base conditions; null parameters switch their condition off. */
    String where(String lat, String lng, String area) {
        return """
             and (:q='' or position(lower(:q) in lower(p.name))>0 or position(lower(:q) in lower(d.city))>0
                  or position(lower(:q) in lower(coalesce(d.neighborhood,'')))>0 or position(lower(:q) in lower(p.sku))>0)
             and (:type='' or d.transaction_type=:type) and (:grp='' or g.slug=concat('property-',:grp))
             and (:category='' or k.slug=:category) and (:country='' or d.country=:country)
             and (:city='' or lower(d.city)=lower(:city)) and (:merchant='' or c.storefront_slug=:merchant)
             and (cast(:min as numeric) is null or p.sale_price>=:min) and (cast(:max as numeric) is null or p.sale_price<=:max)
             and (cast(:beds as integer) is null or d.bedrooms>=:beds) and (cast(:baths as integer) is null or d.bathrooms>=:baths)
             and (cast(:minArea as numeric) is null or %1$s>=:minArea) and (cast(:maxArea as numeric) is null or %1$s<=:maxArea)
             and (:amenity='' or exists(select 1 from property_amenity a where a.product_id=p.id and a.amenity=:amenity))
             and (cast(:south as numeric) is null or %2$s>=:south) and (cast(:north as numeric) is null or %2$s<=:north)
             and (cast(:west as numeric) is null or %3$s>=:west) and (cast(:east as numeric) is null or %3$s<=:east)
            """.formatted(area, lat, lng);
    }

    String order() {
        return switch (sort == null ? "new" : sort) {
            case "price_asc" -> " order by p.sale_price,p.id";
            case "price_desc" -> " order by p.sale_price desc,p.id desc";
            default -> " order by d.published_at desc,p.id desc";
        };
    }
}
