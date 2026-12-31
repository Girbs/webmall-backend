package com.webmall.realestate;

import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/** Reads and writes the product row and its property_detail row together, always inside one company. */
@Component
class PropertyStore {
    private final JdbcClient db;

    PropertyStore(JdbcClient db) { this.db = db; }

    /** The group slug (residential, commercial, land) of a property type; groups themselves cannot be chosen. */
    String group(long categoryId) {
        return db.sql("""
            select g.slug from product_category k join product_category g on g.id=k.parent_id
            where k.id=? and k.category_type='PROPERTY' and k.status='ACTIVE'
            """).param(categoryId).query(String.class).optional()
                .orElseThrow(() -> new BusinessRuleException("Choose a property type"));
    }

    private void checkBroker(long company, Long broker) {
        if (broker != null && db.sql("select count(*) from company_user where company_id=? and user_id=? and status='ACTIVE'")
                .params(company, broker).query(Integer.class).single() == 0)
            throw new BusinessRuleException("The responsible broker must be an active member of your company");
    }

    private void checkReference(long company, String reference, long except) {
        if (db.sql("select count(*) from product where company_id=? and lower(sku)=lower(?) and id<>?")
                .params(company, reference.trim(), except).query(Integer.class).single() > 0)
            throw new BusinessRuleException("Reference '" + reference.trim() + "' is already used");
    }

    long create(long company, long actor, String actorEmail, PropertyForm f) {
        checkBroker(company, f.brokerId());
        checkReference(company, f.reference(), 0);
        var keys = new GeneratedKeyHolder();
        db.sql("""
            insert into product(company_id,category_id,category_type,sku,name,description,unit,sale_price,status,product_type,
                pricing_model,online,in_store,created_at,updated_at,created_by,updated_by,version)
            values (?,?,'PROPERTY',?,?,?,'UNIT',?,'ACTIVE','PROPERTY','FIXED',false,false,current_timestamp,current_timestamp,?,?,0)
            """).params(company, f.categoryId(), f.reference().trim(), f.title().trim(), PropertyForm.blank(f.description()),
                f.price(), actorEmail, actorEmail).update(keys, "id");
        long id = keys.getKey().longValue();
        db.sql("insert into property_detail(product_id,company_id,transaction_type,rent_period,country,city) values (?,?,?,?,?,?)")
                .params(id, company, f.transactionType(), f.rentPeriod(), f.country(), f.city().trim()).update();
        writeDetail(id, company, f, f.brokerId() == null ? actor : f.brokerId());
        return id;
    }

    void update(long company, long id, String actorEmail, PropertyForm f) {
        checkBroker(company, f.brokerId());
        if (f.version() == null) throw new BusinessRuleException("Reload the property and retry.");
        checkReference(company, f.reference(), id);
        if (db.sql("""
            update product set category_id=?,sku=?,name=?,description=?,sale_price=?,updated_at=current_timestamp,updated_by=?,version=version+1
            where id=? and company_id=? and product_type='PROPERTY' and version=?
            """).params(f.categoryId(), f.reference().trim(), f.title().trim(), PropertyForm.blank(f.description()), f.price(),
                actorEmail, id, company, f.version()).update() != 1)
            throw new BusinessRuleException("This property was changed by someone else. Reload and retry.");
        writeDetail(id, company, f, f.brokerId());
    }

    // ---- writing details and reading ----

    private void writeDetail(long id, long company, PropertyForm f, Long broker) {
        db.sql("""
            update property_detail set transaction_type=?,rent_period=?,price_negotiable=?,broker_user_id=?,country=?,region=?,city=?,
                neighborhood=?,address_line=?,postal_code=?,show_address=?,latitude=?,longitude=?,bedrooms=?,bathrooms=?,living_area=?,
                land_area=?,area_unit=?,floors=?,parking=?,year_built=?,furnished=?,condition_state=?,available_from=?,annual_tax=?,
                monthly_fees=?,video_url=?,tour_url=? where product_id=? and company_id=?
            """).params(f.transactionType(), f.rentPeriod(), f.negotiable(), broker, f.country(), PropertyForm.blank(f.region()),
                f.city().trim(), PropertyForm.blank(f.neighborhood()), PropertyForm.blank(f.addressLine()),
                PropertyForm.blank(f.postalCode()), f.showAddress(), f.latitude(), f.longitude(), f.bedrooms(), f.bathrooms(),
                f.livingArea(), f.landArea(), f.areaUnit() == null ? "SQM" : f.areaUnit(), f.floors(), f.parking(), f.yearBuilt(),
                f.furnished(), f.conditionState(), f.availableFrom(), f.annualTax(), f.monthlyFees(),
                PropertyForm.blank(f.videoUrl()), PropertyForm.blank(f.tourUrl()), id, company).update();
        db.sql("delete from property_amenity where product_id=?").param(id).update();
        if (f.amenities() != null) for (String amenity : f.amenities())
            db.sql("insert into property_amenity(product_id,amenity) values (?,?)").params(id, amenity).update();
    }

    Optional<PropertyForm> find(long company, long id) {
        return db.sql("""
            select p.sku,p.name,p.description,p.category_id,p.sale_price,p.version,d.* from product p
            join property_detail d on d.product_id=p.id and d.company_id=p.company_id
            where p.id=? and p.company_id=?
            """).params(id, company).query((rs, i) -> read(rs, amenities(id))).optional();
    }

    PropertyForm require(long company, long id) {
        return find(company, id).orElseThrow(() -> new NotFoundException("Property", id));
    }

    Set<String> amenities(long id) {
        return new TreeSet<>(db.sql("select amenity from property_amenity where product_id=?").param(id).query(String.class).list());
    }

    private static <T> T get(ResultSet rs, String column, Class<T> type) throws SQLException {
        return rs.getObject(column, type);
    }

    private static PropertyForm read(ResultSet rs, Set<String> amenities) throws SQLException {
        return new PropertyForm(rs.getString("sku"), rs.getString("name"), rs.getString("description"), get(rs, "category_id", Long.class),
                rs.getString("transaction_type"), rs.getString("rent_period"), get(rs, "sale_price", BigDecimal.class),
                rs.getBoolean("price_negotiable"), get(rs, "broker_user_id", Long.class), rs.getString("country"), rs.getString("region"),
                rs.getString("city"), rs.getString("neighborhood"), rs.getString("address_line"), rs.getString("postal_code"),
                rs.getBoolean("show_address"), get(rs, "latitude", BigDecimal.class), get(rs, "longitude", BigDecimal.class),
                get(rs, "bedrooms", Integer.class), get(rs, "bathrooms", BigDecimal.class), get(rs, "living_area", BigDecimal.class),
                get(rs, "land_area", BigDecimal.class), rs.getString("area_unit"), get(rs, "floors", Integer.class),
                get(rs, "parking", Integer.class), get(rs, "year_built", Integer.class), rs.getString("furnished"),
                rs.getString("condition_state"), get(rs, "available_from", LocalDate.class), get(rs, "annual_tax", BigDecimal.class),
                get(rs, "monthly_fees", BigDecimal.class), rs.getString("video_url"), rs.getString("tour_url"), amenities,
                get(rs, "version", Long.class));
    }
}
