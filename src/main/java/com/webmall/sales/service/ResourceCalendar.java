package com.webmall.sales.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.webmall.company.api.CompanyLookup;
import com.webmall.sales.domain.SalesOrder;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.security.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.*;
import java.util.List;
import java.util.Set;

@RestController
@RequestMapping("/webmall/api/v1")
@RequiredArgsConstructor
@Transactional
public class ResourceCalendar {
    private final JdbcClient db;
    private final AccessPolicy access;
    private final CompanyLookup companies;
    private final ObjectMapper json;

    public record Week(@NotEmpty Set<@NotNull DayOfWeek> days, @NotNull LocalTime opens, @NotNull LocalTime closes) {}
    public record Setup(@NotBlank @Size(max=100) String name,
        @NotNull @Pattern(regexp="PERSON|TEAM|ROOM|VENUE|VEHICLE|EQUIPMENT") String type,
        @NotBlank @Size(max=80) String timezone, @Valid @NotNull Week week) {}
    public record Slot(@Positive long resourceId, @Future @NotNull Instant start, @Future @NotNull Instant end) {}
    public record Block(@Valid @NotNull Slot slot,@NotNull @Pattern(regexp="BLOCKED|HOLIDAY|MAINTENANCE") String type) {}
    public record Resource(long id,String name,String timezone,String resourceType) {}
    public record Entry(long id,String name,String reservationType,Instant startAt,Instant endAt,String status) {}

    private long tenant() {
        var member=access.requireCompanyPermission(Permission.COMPANY_MANAGE);
        if (!member.features().contains("SCHEDULING")) throw new BusinessRuleException("Scheduling unavailable");
        return member.companyId();
    }

    @PostMapping("/merchants/me/resources")
    public void create(@Valid @RequestBody Setup data) {
        long company=tenant();
        if (!ZoneId.getAvailableZoneIds().contains(data.timezone()) || !data.week().opens().isBefore(data.week().closes()))
            throw new BusinessRuleException("Check timezone and opening hours");
        try {
            // H2 needs FORMAT JSON to avoid encoding a JSON string as a scalar.
            boolean h2=db.sql("select 1").query((rs,i) -> rs.getStatement().getConnection().getMetaData()
                    .getDatabaseProductName().equals("H2")).single();
            db.sql("insert into resource(company_id,name,resource_type,timezone,availability_schedule) values(?,?,?,?,"
                    +(h2 ? "? format json)" : "cast(? as jsonb))"))
                    .params(company,data.name().trim(),data.type(),data.timezone(),json.writeValueAsString(data.week())).update();
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new BusinessRuleException("Invalid weekly schedule");
        }
    }

    private List<Resource> list(long company) {
        return db.sql("select id,name,timezone,resource_type from resource where company_id=? and active order by name")
                .param(company).query(Resource.class).list();
    }

    @GetMapping("/merchants/me/resources")
    public List<Resource> resources() { return list(tenant()); }

    @GetMapping("/merchants/me/calendar")
    public List<Entry> calendar() {
        return db.sql("""
                select b.id,r.name,b.reservation_type,b.start_at,b.end_at,b.status
                from reservation b join resource r on r.id=b.resource_id
                where b.company_id=? and b.end_at>current_timestamp and
                (b.status='CONFIRMED' or (b.status='HELD' and b.expires_at>current_timestamp))
                order by b.start_at limit 200
                """).param(tenant()).query(Entry.class).list();
    }

    @PostMapping("/merchants/me/calendar")
    public void block(@RequestBody @Valid Block block) {
        long company=tenant();
        verify(company,block.slot(),false);
        var s=block.slot();
        db.sql("""
            insert into reservation(company_id,resource_id,start_at,end_at,reservation_type,status)
            values(?,?,?,?,?,'CONFIRMED')
            """).params(company,s.resourceId(),java.sql.Timestamp.from(s.start()),java.sql.Timestamp.from(s.end()),block.type()).update();
    }

    @DeleteMapping("/merchants/me/calendar/{id}")
    public void unblock(@PathVariable long id) {
        if (db.sql("update reservation set status='CANCELLED' where id=? and company_id=? and reservation_type<>'BOOKING'")
                .params(id,tenant()).update()!=1) throw new BusinessRuleException("Block unavailable");
    }

    @GetMapping("/marketplace/availability")
    public boolean available(@RequestParam String slug, @RequestParam Instant start, @RequestParam Instant end) {
        var company=db.sql("select c.id from company c where c.storefront_slug=? and " + CompanyLookup.REQUESTS + " and "
                +CompanyLookup.DIRECTORY).param(slug).query(Long.class).optional();
        if (company.isEmpty() || !companies.licensed(company.get(),"SCHEDULING")
                || !companies.acceptsRequests(company.get())) return false;
        for (var resource:list(company.get())) {
            try {
                verify(company.get(),new Slot(resource.id(),start,end),true,false);
                return true;
            } catch (BusinessRuleException unavailable) {
                // Public callers see only whether some resource can accommodate the interval.
            }
        }
        return false;
    }

    private void verify(long company,Slot slot,boolean booking) {
        verify(company,slot,booking,true);
    }

    private void verify(long company,Slot slot,boolean booking,boolean lock) {
        if (!slot.end().isAfter(slot.start()) || !slot.start().isAfter(Instant.now()))
            throw new BusinessRuleException("Choose a future interval");
        var zone=db.sql("select timezone from resource where company_id=? and id=? and active" + (lock ? " for update" : ""))
                .params(company,slot.resourceId()).query(String.class).optional()
                .orElseThrow(() -> new BusinessRuleException("Resource unavailable"));
        if (booking) {
            var raw=db.sql("select availability_schedule from resource where id=?").param(slot.resourceId())
                    .query((rs,i)->rs.getString(1)).single();
            var start=slot.start().atZone(ZoneId.of(zone));
            var end=slot.end().atZone(start.getZone());
            try {
                Week week=json.readValue(raw,Week.class);
                if (!week.days().contains(start.getDayOfWeek()) || !start.toLocalDate().equals(end.toLocalDate())
                        || start.toLocalTime().isBefore(week.opens()) || end.toLocalTime().isAfter(week.closes()))
                    throw new BusinessRuleException("Outside working hours");
            } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
                throw new BusinessRuleException("Invalid calendar");
            }
        }
        var conflicts=db.sql("""
                select count(*) from reservation where resource_id=? and start_at<? and end_at>?
                and (status='CONFIRMED' or (status='HELD' and expires_at>current_timestamp))
                """).params(slot.resourceId(),java.sql.Timestamp.from(slot.end()),java.sql.Timestamp.from(slot.start())).query(Long.class).single();
        if (conflicts>0) throw new BusinessRuleException("Time unavailable");
    }

    void hold(SalesOrder order, Slot slot) {
        if (!companies.licensed(order.getCompanyId(),"SCHEDULING") || !order.getValidUntil().isBefore(slot.start()))
            throw new BusinessRuleException("Scheduling required and quote must expire before the appointment");
        verify(order.getCompanyId(),slot,true);
        db.sql("""
            insert into reservation(company_id,resource_id,start_at,end_at,reservation_type,status,
                                    order_id,branch_id,order_line_item_id,expires_at)
            values(?,?,?,?,'BOOKING','HELD',?,?,?,?)
            """).params(order.getCompanyId(),slot.resourceId(),java.sql.Timestamp.from(slot.start()),java.sql.Timestamp.from(slot.end()),order.getId(),order.getBranchId(),
                        order.getLines().get(0).getId(),java.sql.Timestamp.from(order.getValidUntil())).update();
    }

    void confirm(SalesOrder order) {
        db.sql("select id from resource where id in (select resource_id from reservation where order_id=? and status='HELD') for update")
                .param(order.getId()).query(Long.class).list();
        if (!order.getValidUntil().isAfter(Instant.now())) throw new BusinessRuleException("The hold expired");
        if (!companies.licensed(order.getCompanyId(),"SCHEDULING") ||
            db.sql("""
                update reservation set status='CONFIRMED' where order_id=? and status='HELD'
                and expires_at>current_timestamp
                """).param(order.getId()).update()!=1) throw new BusinessRuleException("Hold expired. Request a revised quotation.");
    }
}
