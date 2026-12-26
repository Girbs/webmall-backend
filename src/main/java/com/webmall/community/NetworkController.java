package com.webmall.community;

import com.webmall.community.CommunityAccess.Viewer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

import static com.webmall.community.CommunityAccess.*;
import static com.webmall.company.api.CompanyLookup.SELLER_KEY;

@RestController
@RequestMapping(CommunityApi.ROOT)
@Transactional
public class NetworkController extends CommunityApi {
    private final CommunityUpdates updates;
    private final com.webmall.identity.service.RecoveryMail mail;
    public NetworkController(JdbcClient db, CommunityAccess access, CommunityUpdates updates, com.webmall.identity.service.RecoveryMail mail) {
        super(db,access);
        this.updates=updates;
        this.mail=mail;
    }

    @GetMapping(value="/updates", produces="text/event-stream")
    org.springframework.web.servlet.mvc.method.annotation.SseEmitter stream(@RequestAttribute Viewer viewer,
            jakarta.servlet.http.HttpServletResponse response) throws java.io.IOException {
        response.setHeader("X-Accel-Buffering","no");
        return updates.subscribe(viewer.actor());
    }

    record Preference(boolean enabled) {}
    @GetMapping("/preferences")
    Preference preference(@RequestAttribute Viewer viewer) {
        return new Preference(db.sql("select email_alerts from social_profile where handle=?")
                .param(viewer.actor()).query(Boolean.class).single());
    }
    @PostMapping(value="/preferences",consumes="application/json")
    void preference(@RequestAttribute Viewer viewer,@RequestBody Preference preference) {
        access.require(db.sql("update social_profile set email_alerts=? where handle=? and user_id=?")
                .params(preference.enabled(),viewer.actor(),viewer.user()).update()==1);
    }


    record Summary(long posts,long likes,long comments,long followers) {}
    @GetMapping("/summary")
    Summary summary(@RequestAttribute Viewer viewer) {
        return db.sql("""
            select count(*) as posts,
              coalesce(sum((select count(*) from social_mark where post=p.id and kind='like')),0) as likes,
              coalesce(sum((select count(*) from social_comment where post=p.id)),0) as comments,
              (select count(*) from social_edge where target=:me and kind='follow') as followers
            from social_post p where p.author=:me and
            """ + READ).param("me",viewer.actor()).query(Summary.class).single();
    }

    record Identity(boolean signedIn, boolean merchant, String business, String handle,boolean media) {}
    @GetMapping("/me")
    Identity me(@RequestAttribute Viewer viewer) {
        return new Identity(viewer.user()!=null,viewer.company()!=null,viewer.business(),viewer.handle(),photos.enabled());
    }

    record Profile(@NotNull @Pattern(regexp="[a-z][a-z0-9_]{2,29}") String handle,
                   @NotBlank @Size(max=150) String label, @NotNull @Size(max=150) String headline,
                   @NotNull @Size(max=100) String city, @NotNull @Size(max=2000) String bio,
                   @NotNull @Size(max=250) String interests, @NotNull @Size(max=2000) String career,
                   boolean privateMode,@Size(max=2000000) String avatar,@Size(max=2000000) String cover) {}

    @PostMapping(value="/profile", consumes="application/json")
    void profile(@RequestAttribute Viewer viewer, @RequestParam(defaultValue="false") boolean business,
                 @Valid @RequestBody Profile p) {
        String label = business ? viewer.business() : p.label().strip();
        if (viewer.handle().isEmpty()) {
            if (db.sql("select handle from social_profile where handle=?").param(p.handle()).query(String.class).optional().isPresent())
                throw new ResponseStatusException(HttpStatus.CONFLICT);
            if (business) lockCompany(viewer.company());
            db.sql("insert into social_profile(handle,user_id,company_id,label,headline,city,bio,interests,career,private_mode) values(?,?,?,?,?,?,?,?,?,?)")
                    .params(p.handle(),business ? null : viewer.user(),business ? viewer.company() : null,label,
                            p.headline(),p.city(),p.bio(),p.interests(),p.career(),p.privateMode()).update();
            if (business) {
                db.sql("insert into social_edge(actor,target,kind) select actor,?,'follow' from social_store_follow where company_id=?")
                        .params(p.handle(),viewer.company()).update();
                db.sql("delete from social_store_follow where company_id=?").param(viewer.company()).update();
            }
        } else {
            check(viewer.actor().equals(p.handle()));
            db.sql("update social_profile set label=?,headline=?,city=?,bio=?,interests=?,career=?,private_mode=? where handle=?")
                    .params(label,p.headline(),p.city(),p.bio(),p.interests(),p.career(),p.privateMode(),viewer.actor()).update();
        }
        updatePhoto(p.handle(),0,p.avatar());
        updatePhoto(p.handle(),1,p.cover());
    }

    private void updatePhoto(String profile,int slot,String image) {
        if(image==null) return;
        db.sql("select storage_key from social_photo where profile=? and slot=?").params(profile,slot)
                .query(String.class).optional().ifPresent(photos::remove);
        if(!image.isEmpty()) photos.save(null,profile,slot,image);
    }

    private static final String DETAILS = """
        (not a.private_mode or a.handle=:me or exists(select 1 from social_edge
                 where actor=:me and target=a.handle and kind='connect'))
        """;

    @GetMapping(value="/people/{handle}/photos/{slot}",produces="image/jpeg")
    byte[] photo(@RequestAttribute Viewer viewer,@PathVariable String handle,@PathVariable int slot) {
        String key=db.sql("select f.storage_key from social_photo f join social_profile a on f.profile=a.handle where f.slot=:slot and a.handle=:name and "+DETAILS+" and "+visible("a.handle"))
                .param("name",handle).param("slot",slot).param("me",viewer.handle()).query(String.class).optional()
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        return photos.get(key,slot==0);
    }

    record Person(String handle,String label,String headline,String city,String bio,String interests,String career,
                  boolean privateMode,String slug,long followers,boolean following,boolean connected,boolean requested,
                  boolean incoming,boolean muted,boolean avatar,boolean cover) {}

    record Address(@NotBlank @Email @Size(max=254) @Pattern(regexp="[^\\s@]+@[^\\s@]+\\.[^\\s@.]+") String email) {}

    @PostMapping(value="/people/search",consumes="application/json")
    List<Person> byEmail(@RequestAttribute Viewer viewer,@Valid @RequestBody Address address) {
        viewer.actor();
        return db.sql("""
            select a.handle from social_profile a join app_user u on a.user_id=u.id
            where lower(u.email)=lower(:email) and
            """+DETAILS+" and "+visible("a.handle"))
            .param("email",address.email()).param("me",viewer.handle()).query(String.class).optional()
            .map(handle->people(viewer,"",handle,"")).orElse(List.of());
    }

    @GetMapping("/people")
    List<Person> people(@RequestAttribute Viewer viewer,@RequestParam(defaultValue="") @Size(max=100) String q,
                        @RequestParam(defaultValue="") String handle,@RequestParam(defaultValue="") String list) {
        String filter = switch(list) {
            case "following","connect" -> " and exists(select 1 from social_edge where actor=:me and target=a.handle and kind='"
                    + (list.equals("following")?"follow":"connect")+"')";
            case "followers" -> " and exists(select 1 from social_edge where actor=a.handle and target=:me and kind='follow')";
            case "requests" -> " and exists(select 1 from social_edge where actor=a.handle and target=:me and kind='request')";
            default -> "";
        };
        return db.sql("""
            select a.handle,coalesce(c.display_name,a.label) as label,a.headline,a.city,a.bio,a.interests,a.career,
            a.private_mode,case when c.id is not null then SLUG end as slug,
            (select count(*) from social_edge where target=a.handle and kind='follow') as followers,
            exists(select 1 from social_edge where actor=:me and target=a.handle and kind='follow') as following,
            exists(select 1 from social_edge where actor=:me and target=a.handle and kind='connect') as connected,
            exists(select 1 from social_edge where actor=:me and target=a.handle and kind='request') as requested,
            exists(select 1 from social_edge where target=:me and actor=a.handle and kind='request') as incoming,
            exists(select 1 from social_edge where actor=:me and target=a.handle and kind='mute') as muted
            ,exists(select 1 from social_photo where profile=a.handle and slot=0) as avatar
            ,exists(select 1 from social_photo where profile=a.handle and slot=1) as cover
            from social_profile a left join company c on a.company_id=c.id
            where (:handle='' or a.handle=:handle)
            and DETAILS
            and lower(concat(a.handle,' ',coalesce(c.display_name,a.label),' ',a.headline,' ',a.city,' ',a.interests,' ',a.career)) like lower(:q)
            and
            """.replace("SLUG",SELLER_KEY).replace("DETAILS",DETAILS)+visible("a.handle")+filter+" order by a.handle limit 50")
                .param("handle",handle).param("q","%"+q+"%").param("me",viewer.handle()).query(Person.class).list();
    }

    @GetMapping("/upcoming")
    List<ScheduledPost> upcoming(@RequestAttribute Viewer viewer) {
        return db.sql("select id,body,published from social_post where author=? and published>current_timestamp and not removed order by published limit 100")
                .param(viewer.actor()).query(ScheduledPost.class).list();
    }
    record ScheduledPost(long id,String body,Instant published) {}

    @GetMapping("/blocked")
    List<String> blocked(@RequestAttribute Viewer viewer) {
        return db.sql("select target from social_edge where actor=? and kind='block'").param(viewer.actor()).query(String.class).list();
    }

    record Edge(@NotBlank @Size(max=30) String target,@NotNull @Pattern(regexp="follow|connect|request|mute|block") String kind,boolean enable) {}
    @PostMapping(value="/relationship",consumes="application/json")
    void edge(@RequestAttribute Viewer viewer,@Valid @RequestBody Edge edge) {
        String me=viewer.actor(), other=edge.target(), kind=edge.kind();
        lockPair(me,other);
        if (!edge.enable()) {
            db.sql("delete from social_edge where actor=? and target=? and kind=?").params(me,other,kind).update();
            if (kind.equals("connect")) db.sql("delete from social_edge where actor=? and target=? and kind='connect'").params(other,me).update();
            return;
        }
        access.person(me,other);
        if (kind.equals("block")) {
            resolveInvites(me,other);
            db.sql("delete from social_edge where (actor=? and target=?) or (actor=? and target=?)").params(me,other,other,me).update();
        }
        if (kind.equals("connect")) {
            if(connectedAlready(me,other)) return;
            access.require(db.sql("delete from social_edge where actor=? and target=? and kind='request'").params(other,me).update()==1);
            connect(me,other);
            return;
        }
        if (db.sql("insert into social_edge select ?,?,? where not exists(select 1 from social_edge where actor=? and target=? and kind=?)")
                .params(me,other,kind,me,other,kind).update()==1 && !Set.of("block","mute").contains(kind))
            access.notify(me,other,kind,null);
    }

    private boolean connectedAlready(String me,String other) {
        return db.sql("select actor from social_edge where actor=? and target=? and kind='connect'")
                .params(me,other).query(String.class).optional().isPresent();
    }

    record Circle(String id,String creator,String title,String rules,boolean closed,Boolean approved) {}
    record Group(@NotBlank @Size(max=100) String title,@NotNull @Size(max=1000) String rules,boolean closed) {}
    @PostMapping(value="/groups",consumes="application/json")
    String group(@RequestAttribute Viewer viewer,@Valid @RequestBody Group group) {
        String id=UUID.randomUUID().toString();
        db.sql("insert into social_circle values(?,?,?,?,?)").params(id,viewer.actor(),group.title(),group.rules(),group.closed()).update();
        db.sql("insert into social_member(circle,actor,approved) values(?,?,true)").params(id,viewer.actor()).update();
        return id;
    }
    @GetMapping("/groups")
    List<Circle> groups(@RequestAttribute Viewer viewer,@RequestParam(defaultValue="") String q) {
        return db.sql("select g.*,m.approved from social_circle g left join social_member m on m.circle=g.id and m.actor=:me where lower(g.title) like lower(:q) and "
                +visible("g.creator")+" order by g.title limit 60").param("me",viewer.handle()).param("q","%"+q+"%").query(Circle.class).list();
    }
    record Member(String actor,boolean approved,boolean moderator) {}
    @GetMapping("/groups/{id}")
    List<Member> members(@RequestAttribute Viewer viewer,@PathVariable String id) {
        return db.sql("select m.actor,m.approved,m.moderator from social_member m join social_circle g on g.id=m.circle where g.id=? and g.creator=?")
                .params(id,viewer.actor()).query(Member.class).list();
    }
    record Membership(@NotBlank @Size(max=30) String target,boolean enable) {}
    @PostMapping(value="/groups/{id}",consumes="application/json")
    void membership(@RequestAttribute Viewer viewer,@PathVariable String id,@RequestBody @Valid Membership change) {
        String me=viewer.actor(), who=change.target();
        var owner=db.sql("select creator from social_circle where id=? for update").param(id).query(String.class).optional()
                .orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        check(!who.equals(owner) && (me.equals(owner)||me.equals(who)));
        if(change.enable()) access.person(owner,who);
        if(me.equals(owner)&&change.enable())
            access.require(db.sql("select actor from social_member where circle=? and actor=? and not approved")
                    .params(id,who).query(String.class).optional().isPresent());
        db.sql("delete from social_member where circle=? and actor=?").params(id,who).update();
        if (change.enable()) db.sql("insert into social_member(circle,actor,approved) select id,?,(not closed or creator=?) from social_circle where id=?")
                .params(who,me,id).update();
    }

    record Chat(long id,String actor,String body,Instant created,boolean canDelete) {}
    private void member(String me,String id) {
        access.require(db.sql("select actor from social_member where circle=? and actor=? and approved")
                .params(id,me).query(String.class).optional().isPresent());
    }

    @PostMapping(value="/groups/{id}/moderator",consumes="application/json")
    void moderator(@RequestAttribute Viewer viewer,@PathVariable String id,@Valid @RequestBody Membership change) {
        access.require(db.sql("""
            update social_member set moderator=? where actor=? and approved and circle=? and
            exists(select 1 from social_circle where id=? and creator=?)
            """).params(change.enable(),change.target(),id,id,viewer.actor()).update()==1);
    }

    @GetMapping("/groups/{id}/chat")
    List<Chat> chat(@RequestAttribute Viewer viewer,@PathVariable String id) {
        member(viewer.actor(),id);
        return db.sql("""
            select h.id,h.actor,h.body,h.created,
            (h.actor=:me or g.creator=:me or m.moderator) as can_delete
            from social_chat h join social_circle g on h.circle=g.id
            join social_member m on m.circle=h.circle and m.actor=:me and m.approved
            where h.circle=:id and
            """+visible("h.actor")+" order by h.id desc limit 100")
                .param("me",viewer.actor()).param("id",id).query(Chat.class).list();
    }

    @PostMapping(value="/groups/{id}/chat",consumes="application/json")
    void chat(@RequestAttribute Viewer viewer,@PathVariable String id,@Valid @RequestBody Text data) {
        member(viewer.actor(),id);
        db.sql("insert into social_chat(circle,actor,body) values(?,?,?)").params(id,viewer.actor(),data.body()).update();
        db.sql("select a.actor from social_member a where a.circle=:id and a.approved and a.actor<>:me and "+
                visible("a.actor")+" limit 200").param("me",viewer.actor()).param("id",id).query(String.class)
                .list().forEach(access::refresh);
    }

    @PostMapping(value="/groups/{id}/chat/{message}/delete",consumes="application/json")
    void removeChat(@RequestAttribute Viewer viewer,@PathVariable String id,@PathVariable long message) {
        member(viewer.actor(),id);
        access.require(db.sql("""
            delete from social_chat where id=? and circle=? and (actor=? or exists(
            select 1 from social_member m join social_circle g on g.id=m.circle where m.actor=?
            and m.circle=? and m.approved and (m.moderator or g.creator=m.actor)))
            """).params(message,id,viewer.actor(),viewer.actor(),id).update()==1);
    }

    record Message(long id,String actor,String recipient,String body,Instant created,boolean seen,Long parent,boolean liked,boolean edited) {}
    private void connected(String me,String target) {
        access.person(me,target);
        access.require(db.sql("select target from social_edge where actor=? and target=? and kind='connect'")
                .params(me,target).query(String.class).optional().isPresent());
    }
    @GetMapping("/messages/{target}")
    List<Message> messages(@RequestAttribute Viewer viewer,@PathVariable String target) {
        String me=viewer.actor();
        connected(me,target);
        return db.sql("select * from social_message where (actor=? and recipient=?) or (actor=? and recipient=?) order by id desc limit 100")
                .params(me,target,target,me).query(Message.class).list();
    }
    record Text(@NotBlank @Size(max=2000) String body,Long parent) {}
    @PostMapping(value="/messages/{target}",consumes="application/json")
    void send(@RequestAttribute Viewer viewer,@PathVariable String target,@Valid @RequestBody Text message) {
        connected(viewer.actor(),target);
        if(message.parent()!=null) access.require(db.sql("select id from social_message where id=? and ((actor=? and recipient=?) or (actor=? and recipient=?))")
                .params(message.parent(),viewer.actor(),target,target,viewer.actor()).query(Long.class).optional().isPresent());
        db.sql("insert into social_message(actor,recipient,body,parent) values(?,?,?,?)")
                .params(viewer.actor(),target,message.body(),message.parent()).update();
        access.notify(viewer.actor(),target,"message",null);
    }
    record Update(@NotNull @Pattern(regexp="delete|like|unlike|edit") String action,@Size(max=2000) String body) {}
    @PostMapping(value="/messages/{target}/{id}",consumes="application/json")
    void update(@RequestAttribute Viewer viewer,@PathVariable String target,@PathVariable long id,@Valid @RequestBody Update update) {
        String actor=viewer.actor();
        connected(actor,target);
        int rows=switch(update.action()) {
            case "like","unlike" -> db.sql("update social_message set liked=? where id=? and recipient=? and actor=?")
                    .params(update.action().equals("like"),id,actor,target).update();
            case "edit" -> {
                check(update.body()!=null&&!update.body().isBlank());
                yield db.sql("update social_message set body=?,edited=true where id=? and actor=? and recipient=?")
                        .params(update.body(),id,actor,target).update();
            }
            default -> db.sql("delete from social_message where id=? and actor=? and recipient=?").params(id,actor,target).update();
        };
        access.require(rows==1);
        access.refresh(target);
    }

    @PostMapping(value="/read",consumes="application/json")
    void read(@RequestAttribute Viewer viewer,@RequestBody Map<String,String> data) {
        String target=data.get("target");
        if (target==null) db.sql("update social_notice set seen=true where recipient=?").param(viewer.actor()).update();
        else {
            connected(viewer.actor(),target);
            if(db.sql("update social_message set seen=true where recipient=? and actor=? and not seen")
                    .params(viewer.actor(),target).update()>0) access.refresh(target);
            db.sql("update social_notice set seen=true where recipient=? and actor=? and kind='message'").params(viewer.actor(),target).update();
        }
    }
    record Notice(long id,String actor,String kind,Long post,boolean seen,Instant created) {}
    @GetMapping("/notifications")
    List<Notice> notices(@RequestAttribute Viewer viewer) {
        return db.sql("select n.id,n.actor,n.kind,n.post,n.seen,n.created from social_notice n where n.recipient=:me and "
                +visible("n.actor")+" and (n.post is null or exists(select 1 from social_post p where p.id=n.post and "
                +READ+")) order by n.id desc limit 80").param("me",viewer.actor()).query(Notice.class).list();
    }
    private void lockCompany(long id) {
        db.sql("select id from company where id=? for update").param(id).query(Long.class).single();
    }

    record Store(String slug,String merchant,String handle,boolean following) {}

    @GetMapping("/stores")
    List<Store> stores(@RequestAttribute Viewer viewer,@RequestParam(defaultValue="") String slug) {
        return db.sql("""
            select * from (select SELLER_KEY as slug,c.display_name as merchant,a.handle,
            (exists(select 1 from social_store_follow s where s.company_id=c.id and s.actor=:me)
             or exists(select 1 from social_edge e where e.actor=:me and e.target=a.handle and e.kind='follow')) as following
            from company c left join social_profile a on a.company_id=c.id
            where ONLINE and (:slug='' or SELLER_KEY=:slug)
            and (a.handle is null or (DETAILS and VISIBLE))) stores where :slug<>'' or following order by merchant
            """.replace("ONLINE",com.webmall.company.api.CompanyLookup.ONLINE_SELLER)
                .replace("SELLER_KEY",SELLER_KEY).replace("DETAILS",DETAILS).replace("VISIBLE",visible("a.handle"))
                ).param("me",viewer.handle()).param("slug",slug).query(Store.class).list();
    }

    record StoreChange(@NotBlank @Size(max=254) String slug,boolean follow) {}
    @PostMapping(value="/stores",consumes="application/json")
    void followStore(@RequestAttribute Viewer viewer,@Valid @RequestBody StoreChange change) {
        String actor=viewer.actor();
        var id=db.sql("select c.id from company c where "+SELLER_KEY+"=? and "+com.webmall.company.api.CompanyLookup.ONLINE_SELLER)
                .param(change.slug()).query(Long.class).optional().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        lockCompany(id);
        var store=stores(viewer,change.slug()).stream().findFirst().orElseThrow(()->new ResponseStatusException(HttpStatus.NOT_FOUND));
        if(store.following()==change.follow()) return;
        if(store.handle()!=null) edge(viewer,new Edge(store.handle(),"follow",change.follow()));
        else if(change.follow()) db.sql("insert into social_store_follow values(?,?)").params(actor,id).update();
        else db.sql("delete from social_store_follow where actor=? and company_id=?").params(actor,id).update();
    }
    private void lockPair(String me,String other) {
        db.sql("select handle from social_profile where handle in (?,?) order by handle for update")
                .params(me,other).query(String.class).list();
    }

    private void resolveInvites(String me,String other) {
        db.sql("select a.handle,u.email from social_profile a join app_user u on a.user_id=u.id where a.handle in (?,?)")
                .params(me,other).query((rs,n)->Map.entry(rs.getString(1),rs.getString(2))).list()
                .forEach(person->db.sql("update social_invite set resolved=true where sender=? and recipient_hash=?")
                        .params(person.getKey().equals(me)?other:me,digest(person.getValue())).update());
    }

    private void connect(String me,String other) {
        resolveInvites(me,other);
        if (connectedAlready(me,other)) return;
        db.sql("delete from social_edge where kind='request' and ((actor=? and target=?) or (actor=? and target=?))")
                .params(me,other,other,me).update();
        db.sql("insert into social_edge values(?,?,'connect'),(?,?,'connect')").params(me,other,other,me).update();
        access.notify(me,other,"connect",null);
    }

    private String recipient(Viewer viewer) {
        viewer.actor();
        return db.sql("select u.email from app_user u join social_profile a on u.id=a.user_id where a.handle=? and u.id=?")
                .params(viewer.handle(),viewer.user()).query(String.class).optional()
                .orElseThrow(()->new ResponseStatusException(HttpStatus.FORBIDDEN));
    }

    private static String digest(String email) {
        try {
            var sha=java.security.MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha.digest(email.strip().toLowerCase(Locale.ROOT)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch(java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @PostMapping(value="/invitations",consumes="application/json")
    void invite(@RequestAttribute Viewer viewer,@Valid @RequestBody Address address) {
        String me=viewer.actor();
        String hash=digest(address.email());
        check(!hash.equals(digest(recipient(viewer))));
        db.sql("select handle from social_profile where handle=? for update").param(me).query(String.class).single();
        var yesterday=java.sql.Timestamp.from(Instant.now().minusSeconds(86400));
        if(db.sql("select count(*) from social_invite where sender=? and sent_at>?")
                .params(me,yesterday).query(Long.class).single()>=10)
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        if(db.sql("select count(*) from social_invite where sender=? and recipient_hash=? and sent_at>?")
                .params(me,hash,yesterday).query(Long.class).single()>0) return;
        boolean unavailable=db.sql("""
            select count(*) from social_profile a join app_user u on a.user_id=u.id
            join social_edge e on ((e.actor=a.handle and e.target=?) or (e.target=a.handle and e.actor=?))
            where lower(u.email)=lower(?) and e.kind in ('connect','block')
            """).params(me,me,address.email()).query(Long.class).single()>0;
        if(unavailable) return;
        db.sql("delete from social_invite where sender=? and recipient_hash=?").params(me,hash).update();
        db.sql("insert into social_invite(sender,recipient_hash,sent_at,expires_at) values(?,?,current_timestamp,?)")
                .params(me,hash,java.sql.Timestamp.from(Instant.now().plusSeconds(604800))).update();
        try {
            mail.communityInvitation(address.email(),me);
        } catch(RuntimeException failure) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    @GetMapping("/invitations")
    List<String> invitations(@RequestAttribute Viewer viewer) {
        return db.sql("""
            select i.sender from social_invite i where i.recipient_hash=:hash and not i.resolved and i.expires_at>current_timestamp
            and not exists(select 1 from social_edge where actor=:me and target=i.sender and kind='connect') and
            """ + visible("i.sender")+" order by i.sent_at desc limit 100")
                .param("hash",digest(recipient(viewer))).param("me",viewer.actor()).query(String.class).list();
    }

    record Answer(@NotBlank @Size(max=30) String sender,boolean accept) {}
    @PostMapping(value="/invitations/respond",consumes="application/json")
    void respond(@RequestAttribute Viewer viewer,@Valid @RequestBody Answer answer) {
        String me=viewer.actor(),sender=answer.sender();
        lockPair(me,sender);
        access.person(me,sender);
        access.require(db.sql("""
            update social_invite set resolved=true where sender=? and recipient_hash=? and not resolved
            and expires_at>current_timestamp
            """).params(sender,digest(recipient(viewer))).update()==1);
        if(answer.accept()) connect(me,sender);
    }
}
