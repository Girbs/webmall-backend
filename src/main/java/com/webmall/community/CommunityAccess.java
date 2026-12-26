package com.webmall.community;

import com.webmall.identity.security.CustomerSessions;
import com.webmall.identity.security.MerchantSessions;
import com.webmall.shared.security.CompanyContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import static com.webmall.company.api.CompanyLookup.ONLINE_SELLER;

@Service
public class CommunityAccess {
    private final org.springframework.context.ApplicationEventPublisher events;
    private final CustomerSessions customers;
    private final MerchantSessions merchants;
    private final JdbcClient db;

    public CommunityAccess(CustomerSessions customers, MerchantSessions merchants, JdbcClient db, org.springframework.context.ApplicationEventPublisher events) {
        this.events=events;
        this.customers = customers;
        this.merchants = merchants;
        this.db = db;
    }

    record Viewer(Long user, Long company, String business, String handle) {
        String actor() {
            if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
            if (handle.isEmpty()) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
            return handle;
        }
    }

    Viewer resolve(HttpServletRequest request, boolean business) {
        if (!request.getMethod().equals("GET")) MerchantSessions.checkTransport(request);
        var merchant = merchants.resolve(request);
        var user = customers.resolve(request).map(c -> c.userId()).orElseGet(() ->
                merchant.map(CompanyContext::userId).orElse(null));
        var company = merchant.filter(CompanyContext::isOwner).map(CompanyContext::companyId).orElse(null);
        String name = company == null ? null : db.sql("select display_name from company c where id=? and " + ONLINE_SELLER)
                .param(company).query(String.class).optional().orElse(null);
        if (business && name == null) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        var handle = user == null ? "" : db.sql("select handle from social_profile where " +
                (business ? "company_id=?" : "user_id=?")).param(business ? company : user)
                .query(String.class).optional().orElse("");
        return new Viewer(user,company,name,handle);
    }

    static String visible(String author) {
        return """
            exists(select 1 from social_profile sp
            left join app_user u on sp.user_id=u.id left join company c on c.id=sp.company_id
            where sp.handle=AUTHOR and (u.status='ACTIVE' or (SELLER))
            and not exists(select 1 from social_edge b where b.kind='block' and
            ((b.actor=:me and b.target=sp.handle) or (b.actor=sp.handle and b.target=:me))))
            """.replace("AUTHOR",author).replace("SELLER",ONLINE_SELLER);
    }

    static final String READ = visible("p.author") + """
        and not p.removed and p.published<=current_timestamp and (p.expires is null or p.expires>current_timestamp)
        and (p.author=:me or p.audience='public' or ((p.audience='connections' or
            (p.audience='selected' and exists(select 1 from social_audience s where s.post=p.id and s.actor=:me))) and exists
            (select 1 from social_edge e where e.actor=:me and e.target=p.author and e.kind='connect')))
        and (p.circle is null or exists(select 1 from social_circle g where g.id=p.circle and
            (not g.closed or exists(select 1 from social_member m where m.circle=g.id and m.actor=:me and m.approved))))
        """;

    void require(boolean ok) {
        if (!ok) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    void person(String me, String other) {
        require(!me.equals(other) && db.sql("select handle from social_profile a where handle=:other and " + visible("a.handle"))
                .param("other",other).param("me",me).query(String.class).optional().isPresent());
    }

    String author(String me,long post) {
        return db.sql("select p.author from social_post p where p.id=:post and " + READ)
                .param("me",me).param("post",post).query(String.class).optional()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    void refresh(String target) {
        events.publishEvent(new CommunityUpdates.Change(target,false));
    }

    void notify(String me,String target,String kind,Long post) {
        if (me.equals(target)) return;
        db.sql("insert into social_notice(actor,recipient,kind,post) values(?,?,?,?)")
                .params(me,target,kind,post).update();
        events.publishEvent(new CommunityUpdates.Change(target,kind.equals("message")||kind.equals("request")));
    }
}
