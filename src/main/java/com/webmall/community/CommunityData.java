package com.webmall.community;

import com.webmall.community.CommunityAccess.Viewer;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping(CommunityApi.ROOT)
@Transactional
public class CommunityData extends CommunityApi {
    public CommunityData(JdbcClient db,CommunityAccess access) { super(db,access); }

    @GetMapping("/export")
    public Map<String,Object> export(@RequestAttribute Viewer viewer,jakarta.servlet.http.HttpServletResponse response) {
        String actor=viewer.actor();
        response.setHeader("Content-Disposition","attachment; filename=community.json");
        return Map.of(
            "profile",db.sql("select handle,label,headline,city,bio,interests,career,private_mode,email_alerts from social_profile where handle=?").param(actor).query().singleRow(),
            "posts",db.sql("select id,body,audience,kind,place,starts,published from social_post where author=? and (expires is null or expires>current_timestamp)").param(actor).query().listOfRows(),
            "comments",db.sql("select post,body,created from social_comment where actor=?").param(actor).query().listOfRows(),
            "chat",db.sql("select circle,body,created from social_chat where actor=?").param(actor).query().listOfRows(),
            "messages",db.sql("select recipient,body,created from social_message where actor=?").param(actor).query().listOfRows(),
            "relationships",db.sql("select target,kind from social_edge where actor=?").param(actor).query().listOfRows(),
            "groups",db.sql("select circle,approved from social_member where actor=?").param(actor).query().listOfRows(),
            "actions",db.sql("select post,kind from social_mark where actor=?").param(actor).query().listOfRows()
        );
    }

    record Confirm(String handle) {}
    @PostMapping(value="/close",consumes="application/json")
    public void close(@RequestAttribute Viewer viewer,@RequestBody Confirm confirmation) {
        String actor=viewer.actor();
        check(actor.equals(confirmation.handle()));
        db.sql("select handle from social_profile where handle=? for update").param(actor).query(String.class).single();
        db.sql("select storage_key from social_photo where profile=? or post in (select id from social_post where author=?)")
                .params(actor,actor).query(String.class).list().forEach(photos::remove);
        db.sql("delete from social_post where author=?").param(actor).update();
        db.sql("delete from social_comment where actor=?").param(actor).update();
        db.sql("delete from social_audience where actor=?").param(actor).update();
        db.sql("delete from social_mark where actor=?").param(actor).update();
        db.sql("delete from social_report where actor=?").param(actor).update();
        db.sql("delete from social_chat where actor=?").param(actor).update();
        db.sql("delete from social_message where actor=? or recipient=?").params(actor,actor).update();
        db.sql("delete from social_notice where actor=? or recipient=?").params(actor,actor).update();
        db.sql("delete from social_invite where sender=?").param(actor).update();
        db.sql("delete from social_store_follow where actor=?").param(actor).update();
        db.sql("delete from social_edge where actor=? or target=?").params(actor,actor).update();
        db.sql("delete from social_member where actor=?").param(actor).update();
        // Existing members retain access to their discussions. The closed group cannot admit new members.
        db.sql("update social_circle set title='Archived group',rules='',closed=true where creator=?").param(actor).update();
        db.sql("""
            update social_profile set user_id=null, company_id=null, label='', headline='', city='', bio='', interests='',
                career='', private_mode=true,email_alerts=false,last_alert=null,retired=true where handle=?
            """).param(actor).update();
    }

    @Scheduled(fixedDelay=60000)
    public void expireStories() {
        db.sql("delete from social_invite where expires_at<=current_timestamp").update();
        var expired=db.sql("select id from social_post where expires<=current_timestamp order by expires limit 200 for update")
                .query(Long.class).list();
        if(expired.isEmpty()) return;
        db.sql("select storage_key from social_photo where post in (:ids)").param("ids",expired)
                .query(String.class).list().forEach(photos::remove);
        db.sql("delete from social_post where id in (:ids)").param("ids",expired).update();
    }
}
