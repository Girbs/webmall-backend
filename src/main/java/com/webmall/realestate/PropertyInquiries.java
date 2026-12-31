package com.webmall.realestate;

import com.webmall.shared.api.PageView;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.Permission;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

/** The broker's inbox. Customers see only what they chose to share: name, message and the contact they offered. */
@Validated
@RestController
@RequestMapping("/webmall/api/v1/merchants/me/property-inquiries")
@Transactional
public class PropertyInquiries {
    private final JdbcClient db;
    private final AccessPolicy access;

    PropertyInquiries(JdbcClient db, AccessPolicy access) {
        this.db = db;
        this.access = access;
    }

    public record Row(long id, long propertyId, String property, String customer, String message, String contactMethod,
                      String contactPhone, String contactEmail, String status, String broker, Instant createdAt) {}
    public record Change(@NotNull @Pattern(regexp = "NEW|IN_PROGRESS|RESPONDED|CLOSED") String status) {}

    @GetMapping
    @Transactional(readOnly = true)
    public PageView<Row> list(@RequestParam(defaultValue = "") @Pattern(regexp = "|NEW|IN_PROGRESS|RESPONDED|CLOSED") String status,
                              @RequestParam(defaultValue = "0") @Min(0) @Max(100000) int page,
                              @RequestParam(defaultValue = "25") @Min(1) @Max(100) int size) {
        var ctx = access.requirePermission(Permission.PROPERTY_VIEW);
        // A broker without PROPERTY_MANAGE sees only the inquiries assigned to them.
        boolean all = ctx.can(Permission.PROPERTY_MANAGE);
        String where = " from property_inquiry i join product p on p.id=i.product_id join customer c on c.id=i.customer_id"
                + " join app_user u on u.id=c.user_id left join app_user b on b.id=i.broker_user_id"
                + " where i.company_id=:company and (:status='' or i.status=:status) and (:all or i.broker_user_id=:user)";
        var rows = db.sql("""
            select i.id,i.product_id,p.name,u.first_name,i.message,i.contact_method,i.contact_phone,
                   (case when i.contact_method='EMAIL' then u.email end),i.status,b.first_name,i.created_at
            """ + where + " order by case when i.status='NEW' then 0 else 1 end,i.id desc limit :limit offset :offset")
                .param("company", ctx.companyId()).param("status", status).param("all", all).param("user", ctx.userId())
                .param("limit", size).param("offset", page * size)
                .query((rs, i) -> new Row(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5),
                        rs.getString(6), rs.getString(7), rs.getString(8), rs.getString(9), rs.getString(10),
                        rs.getTimestamp(11).toInstant())).list();
        long total = db.sql("select count(*)" + where).param("company", ctx.companyId()).param("status", status)
                .param("all", all).param("user", ctx.userId()).query(Long.class).single();
        return new PageView<>(rows, page, size, total, (int) ((total + size - 1) / size));
    }

    @PutMapping("/{id}/status")
    public void change(@PathVariable long id, @Valid @RequestBody Change change) {
        var ctx = access.requirePermission(Permission.PROPERTY_VIEW);
        boolean all = ctx.can(Permission.PROPERTY_MANAGE);
        if (db.sql("update property_inquiry set status=?,updated_at=current_timestamp where id=? and company_id=? and (? or broker_user_id=?)")
                .params(change.status(), id, ctx.companyId(), all, ctx.userId()).update() != 1)
            throw new NotFoundException("Inquiry", id);
    }
}
