package com.webmall.platform;

import com.webmall.company.api.CompanyView;
import com.webmall.company.domain.BusinessCategory;
import com.webmall.company.domain.CompanyStatus;
import com.webmall.company.service.CompanyService;
import com.webmall.shared.exception.BusinessRuleException;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Set;

@Service
public class PlatformAdministration {
    private final JdbcTemplate db;
    private final CompanyService companies;

    public PlatformAdministration(JdbcTemplate db, CompanyService companies) {
        this.db = db;
        this.companies = companies;
    }

    public record Assignment(@NotNull Long version, @NotNull @Pattern(regexp="[A-Z_]{1,40}") String code,
                             @NotNull Instant startAt, Instant endAt,
                             @NotNull @Pattern(regexp="ACTIVE|SUSPENDED|REVOKED") String status) {}
    public record Settings(@NotNull Long version, @NotNull CompanyStatus status, @NotNull Boolean verified,
                           @NotNull Set<@NotNull BusinessCategory> categories) {}
    public record License(String code, String name, Timestamp startAt, Timestamp endAt, String status, boolean effective, Timestamp additionalStart, Timestamp additionalEnd) {}
    public record Member(long id, String email, String status, boolean owner, long version) {}
    public record Membership(@NotNull Long version, @NotNull @Pattern(regexp="ACTIVE|INACTIVE") String status) {}
    public record Change(long id, long actorId, String action, String details, Timestamp createdAt) {}
    public record Detail(CompanyView company, boolean verified, List<License> licenses,
                         List<Member> members, List<Change> history) {}

    @Transactional(readOnly=true, isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Detail detail(long id) {
        return new Detail(companies.getView(id),
            db.queryForObject("select verified from company where id=?", Boolean.class, id),
            db.query("""
                select l.code,l.name,c.start_at,c.end_at,c.status,
                       exists(select 1 from active_license a where a.company_id=c.company_id and a.code=l.code),
                       t.start_at,t.end_at
                from license l left join company_license c on c.license_id=l.id and c.company_id=?
                left join migrated_service_term t on t.company_id=c.company_id and l.code='SERVICES'
                  and not t.superseded and (t.end_at is null or t.end_at>current_timestamp)
                where l.active order by l.name
                """, (r,i) -> new License(r.getString(1),r.getString(2),r.getTimestamp(3),
                    r.getTimestamp(4),r.getString(5),r.getBoolean(6),r.getTimestamp(7),r.getTimestamp(8)), id),
            db.query("""
                select m.id,u.email,m.status,p.audience,m.version from company_user m join app_user u on u.id=m.user_id
                left join permission_set p on p.id=m.permission_set_id
                where m.company_id=? order by u.email
                """, (r,i) -> new Member(r.getLong(1),r.getString(2),r.getString(3),
                    "COMPANY_OWNER".equals(r.getString(4)),r.getLong(5)), id),
            db.query("""
                select id,actor_id,action,details,created_at from platform_audit
                where company_id=? order by id desc limit 100
                """, (r,i) -> new Change(r.getLong(1),r.getLong(2),r.getString(3),
                    r.getString(4),r.getTimestamp(5)), id));
    }

    private void lock(long id, long version) {
        var versions = db.queryForList("select version from company where id=? for update", Long.class, id);
        if (versions.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        if (versions.get(0) != version) throw new ResponseStatusException(HttpStatus.CONFLICT);
    }

    @Transactional
    public void govern(long actor, long id, Settings change) {
        lock(id, change.version());
        db.update("update company set status=?,updated_at=current_timestamp where id=?",change.status().name(),id);
        companies.govern(id,change.verified(),change.categories());
        audit(actor,id,"Company",change.status()+" · verified="+change.verified()+" · "+change.categories());
    }

    @Transactional
    public void assign(long actor, long id, Assignment change) {
        lock(id,change.version());
        if (change.endAt()!=null && !change.endAt().isAfter(change.startAt()))
            throw new BusinessRuleException("License expiry must follow its start");
        var licenses = db.queryForList("select id from license where code=? and active", Long.class, change.code());
        if (licenses.isEmpty()) throw new BusinessRuleException("Unknown license");
        if ("SERVICES".equals(change.code())) {
            db.update("update migrated_service_term set superseded=true where company_id=?",id);
        }
        long license = licenses.get(0);
        var start = Timestamp.from(change.startAt());
        var end = change.endAt()==null ? null : Timestamp.from(change.endAt());
        if (db.update("update company_license set status=?,start_at=?,end_at=? where company_id=? and license_id=?",
                change.status(),start,end,id,license)==0) {
            if (!change.status().equals("ACTIVE")) throw new BusinessRuleException("Assign the license first");
            db.update("insert into company_license(company_id,license_id,status,start_at,end_at) values(?,?,?,?,?)",
                    id,license,change.status(),start,end);
        }
        db.update("update company set version=version+1,updated_at=current_timestamp where id=?", id);
        audit(actor,id,"License",change.code()+" · "+change.status()+" · "+change.startAt()
                +(end==null ? " onwards" : " to "+change.endAt()));
    }

    @Transactional
    public void membership(long actor, long id, long member, Membership change) {
        // Owner access is governed at company level. Never disable the underlying shared identity.
        int changed = db.update("""
            update company_user set status=?,version=version+1,updated_at=current_timestamp
            where company_id=? and id=? and version=? and user_id<>? and status<>?
              and (permission_set_id is null or permission_set_id in
                  (select id from permission_set where audience='MERCHANT'))
            """,change.status(),id,member,change.version(),actor,change.status());
        if (changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT);
        audit(actor,id,"Membership","#"+member+" · "+change.status());
    }

    private void audit(long actor, long id, String action, String details) {
        db.update("insert into platform_audit(actor_id,company_id,action,details) values(?,?,?,?)",actor,id,action,details);
    }
}
