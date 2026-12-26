package com.webmall.community;

import com.webmall.catalog.web.MarketplaceController;
import com.webmall.community.CommunityAccess.Viewer;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;
import static com.webmall.community.CommunityAccess.*;

@RestController
@RequestMapping(CommunityApi.ROOT+"/posts")
@Transactional
public class FeedController extends CommunityApi {
    private final MarketplaceController catalog;
    public FeedController(JdbcClient db,CommunityAccess access,MarketplaceController catalog) {
        super(db,access);
        this.catalog=catalog;
    }

    record Draft(@NotBlank @Size(max=4000) String body,
                 @NotNull @Pattern(regexp="post|story|event|job|poll|service|announcement|recommendation") String kind,
                 @NotNull @Pattern(regexp="public|connections|self|selected") String audience, @Size(max=50) Set<@NotBlank @Size(max=30) String> recipients,
                 @Size(max=36) String circle,Long productId,@Size(max=100) String place,Instant starts,Instant published, @Size(max=4) List<@NotBlank @Size(max=2000000) String> images) {}

    @PostMapping(consumes="application/json")
    void publish(@RequestAttribute Viewer viewer,@Valid @RequestBody Draft draft) {
        String me=viewer.actor();
        if (draft.circle()!=null)
            access.require(db.sql("select actor from social_member where circle=? and actor=? and approved")
                    .params(draft.circle(),me).query(String.class).optional().isPresent());
        if (draft.productId()!=null) catalog.product(draft.productId());
        Instant time=draft.published()==null ? Instant.now() : draft.published();
        check(!draft.kind().equals("event") || draft.starts()!=null && draft.starts().isAfter(time));
        var keys=new org.springframework.jdbc.support.GeneratedKeyHolder();
        db.sql("insert into social_post(author,body,kind,audience,circle,product_id,place,starts,published,expires) values(?,?,?,?,?,?,?,?,?,?)")
                .params(me,draft.body(),draft.kind(),draft.audience(),draft.circle(),draft.productId(),draft.place(),
                        draft.starts()==null ? null : java.sql.Timestamp.from(draft.starts()), java.sql.Timestamp.from(time),
                        draft.kind().equals("story") ? java.sql.Timestamp.from(time.plusSeconds(86400)) : null).update(keys,"id");
        long id=Objects.requireNonNull(keys.getKey()).longValue();
        if(draft.audience().equals("selected")) {
            check(draft.recipients()!=null && !draft.recipients().isEmpty());
            int inserted=db.sql("insert into social_audience select :id,target from social_edge where actor=:me and kind='connect' and target in (:targets)")
                    .param("id",id).param("me",me).param("targets",draft.recipients()).update();
            check(inserted==draft.recipients().size());
        }
        if(draft.images()!=null) for(int i=0;i<draft.images().size();i++) photos.save(id,null,i,draft.images().get(i));
        if(!time.isAfter(Instant.now())) {
            var names=java.util.regex.Pattern.compile("(?<![a-zA-Z0-9_])@([a-z][a-z0-9_]{2,29})\\b").matcher(draft.body())
                    .results().map(m->m.group(1)).distinct().limit(10).toList();
            for(String name:names) {
                if(db.sql("select p.id from social_post p join social_profile a on a.handle=:me where p.id=:id and "+READ)
                       .param("id",id).param("me",name).query(Long.class).optional().isPresent())
                    access.notify(me,name,"mention",id);
            }
        }
    }

    record Post(long id,String author,String body,String kind,String audience,String circle,Long productId,
                String place,Instant starts,Instant published,Instant expires,boolean following,boolean liked,
                boolean saved,long likes,long comments,long positive,long negative,String choice,int images,boolean pinned,boolean canPin) {}
    record Feed(List<Post> posts,List<MarketplaceController.Listing> products) {}

    @GetMapping
    Feed feed(@RequestAttribute Viewer viewer,@RequestParam(defaultValue="latest") String view,
              @RequestParam(defaultValue="") @Size(max=100) String q,@RequestParam(defaultValue="") String author,
              @RequestParam(defaultValue="") String circle,@RequestParam(defaultValue="0") long id,
              @RequestParam(defaultValue="0") @Min(0) @Max(5000) int page) {
        String filter=switch(view) {
            case "following" -> " and exists(select 1 from social_edge where actor=:me and target=p.author and kind='follow')";
            case "saved" -> " and exists(select 1 from social_mark where actor=:me and post=p.id and kind='save')";
            case "event" -> " and p.kind='event' and p.starts>=current_timestamp";
            case "story","job","service","poll" -> " and p.kind='"+view+"'";
            default -> "";
        };
        String rank=switch(view) {
            case "personal" -> """
                cast(p.published as date) desc,following desc,
                case when exists(select 1 from social_edge where actor=:me and target=p.author and kind='connect') then 0 else 1 end,
                likes desc,comments desc,
                """;
            case "discover" -> "cast(p.published as date) desc,likes desc,comments desc,";
            case "event" -> "p.starts asc,";
            default -> "";
        };
        if(!circle.isEmpty()) rank="p.pinned desc,"+rank;
        var posts=db.sql("""
            select p.id,p.author,p.body,p.kind,p.audience,p.circle,p.product_id,p.place,p.starts,p.published,p.expires,
            exists(select 1 from social_edge where actor=:me and target=p.author and kind='follow') as following,
            exists(select 1 from social_mark where actor=:me and post=p.id and kind='like') as liked,
            exists(select 1 from social_mark where actor=:me and post=p.id and kind='save') as saved,
            (select count(*) from social_mark where post=p.id and kind='like') as likes,
            (select count(*) from social_comment cm where cm.post=p.id and VISIBLE_COMMENT) as comments,
            (select count(*) from social_mark where post=p.id and kind='yes') as positive,
            (select count(*) from social_mark where post=p.id and kind='no') as negative,
            (select kind from social_mark where post=p.id and actor=:me and kind in ('yes','no')) as choice
            ,(select count(*) from social_photo where post=p.id) as images
            ,p.pinned,exists(select 1 from social_circle g where g.id=p.circle and g.creator=:me) as can_pin
            from social_post p where (:author='' or p.author=:author) and (:circle='' or p.circle=:circle)
            and (:id=0 or p.id=:id) and lower(concat(p.body,' ',p.author,' ',p.place)) like lower(:q)
            and not exists(select 1 from social_mark where actor=:me and post=p.id and kind='hide')
            and not exists(select 1 from social_edge where actor=:me and target=p.author and kind='mute')
            and
            """.replace("VISIBLE_COMMENT",visible("cm.actor"))+READ+filter+" order by "+rank+"p.published desc,p.id desc limit 15 offset :skip")
                .param("me",viewer.handle()).param("author",author).param("circle",circle).param("id",id)
                .param("q","%"+q+"%").param("skip",15*page).query(Post.class).list();
        var ids=posts.stream().map(Post::productId).filter(Objects::nonNull).distinct().toList();
        return new Feed(posts,ids.isEmpty()?List.of():catalog.items(ids));
    }

    record Pin(boolean pinned) {}
    @PostMapping(value="/{id}/pin",consumes="application/json")
    void pin(@RequestAttribute Viewer viewer,@PathVariable long id,@RequestBody Pin pin) {
        access.author(viewer.actor(),id);
        access.require(db.sql("update social_post set pinned=? where id=? and circle in (select id from social_circle where creator=?)")
                .params(pin.pinned(),id,viewer.actor()).update()==1);
    }

    record Edit(@NotBlank @Size(max=4000) String body,@NotNull @Pattern(regexp="public|connections|self|selected") String audience) {}
    @PostMapping(value="/{id}/edit",consumes="application/json")
    void edit(@RequestAttribute Viewer viewer,@PathVariable long id,@Valid @RequestBody Edit data) {
        access.require(db.sql("update social_post set body=?, audience=? where id=? and author=? and not removed and kind<>'poll' and (?<>'selected' or audience='selected')")
                .params(data.body(),data.audience(),id,viewer.actor(),data.audience()).update()==1);
    }

    @PostMapping(value="/{id}/delete",consumes="application/json")
    void delete(@RequestAttribute Viewer viewer,@PathVariable long id) {
        var files=db.sql("select storage_key from social_photo where post=? and exists(select 1 from social_post where id=? and author=?)")
                .params(id,id,viewer.actor()).query(String.class).list();
        files.forEach(photos::remove);
        access.require(db.sql("delete from social_post where id=? and author=?").params(id,viewer.actor()).update()==1);
    }

    @GetMapping(value="/{id}/photos/{slot}", produces="image/jpeg")
    byte[] photo(@RequestAttribute Viewer viewer,@PathVariable long id,@PathVariable int slot,
                 @RequestParam(defaultValue="true") boolean thumb) {
        String key=db.sql("select f.storage_key from social_photo f join social_post p on p.id=f.post where p.id=:id and f.slot=:slot and "+READ)
                .param("id",id).param("slot",slot).param("me",viewer.handle()).query(String.class).optional()
                .orElseThrow(()->new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.NOT_FOUND));
        return photos.get(key,thumb);
    }

    record Mark(@NotNull @Pattern(regexp="save|hide|like|yes|no") String kind,boolean enable) {}
    @PostMapping(value="/{id}/mark",consumes="application/json")
    void mark(@RequestAttribute Viewer viewer,@PathVariable long id,@Valid @RequestBody Mark data) {
        String me=viewer.actor(), kind=data.kind();
        String author=access.author(me,id);
        String type=db.sql("select kind from social_post where id=? for update").param(id).query(String.class).single();
        if (Set.of("yes","no").contains(kind)) {
            check(type.equals("poll")||type.equals("event"));
            db.sql("delete from social_mark where actor=? and post=? and kind in ('yes','no')").params(me,id).update();
        }
        if (!data.enable()) db.sql("delete from social_mark where actor=? and post=? and kind=?").params(me,id,kind).update();
        else if (db.sql("insert into social_mark select ?,?,? where not exists(select 1 from social_mark where post=? and actor=? and kind=?)")
                .params(id,me,kind,id,me,kind).update()==1 && kind.equals("like"))
            access.notify(me,author,"like",id);
    }

    record Comment(long id,String actor,String body,Instant created,Long parent) {}
    @GetMapping("/{id}/comments")
    List<Comment> comments(@RequestAttribute Viewer viewer,@PathVariable long id) {
        access.author(viewer.handle(),id);
        return db.sql("select cm.id,cm.actor,cm.body,cm.created,cm.parent from social_comment cm where post=:id and "
                +visible("cm.actor")+" order by cm.id desc limit 100").param("me",viewer.handle()).param("id",id).query(Comment.class).list();
    }

    record Reply(@NotBlank @Size(max=1000) String body,Long parent) {}
    @PostMapping(value="/{id}/comments",consumes="application/json")
    void reply(@RequestAttribute Viewer viewer,@PathVariable long id,@Valid @RequestBody Reply data) {
        String me=viewer.actor(),author=access.author(me,id);
        if (data.parent()!=null) {
            var target=db.sql("select actor from social_comment where post=? and id=?").params(id,data.parent()).query(String.class).optional();
            access.require(target.isPresent());
            if (!me.equals(target.get())) access.person(me,target.get());
            if (!author.equals(target.get())) access.notify(me,target.get(),"reply",id);
        }
        db.sql("insert into social_comment(post,actor,body,parent) values(?,?,?,?)").params(id,me,data.body(),data.parent()).update();
        access.notify(me,author,"comment",id);
    }

    record Report(@NotBlank @Size(max=500) String reason) {}
    @PostMapping(value="/{id}/report",consumes="application/json")
    void report(@RequestAttribute Viewer viewer,@PathVariable long id,@Valid @RequestBody Report data) {
        access.author(viewer.actor(),id);
        db.sql("insert into social_report(post,actor,reason) select ?,?,? where not exists(select 1 from social_report where post=? and actor=?)")
                .params(id,viewer.actor(),data.reason(),id,viewer.actor()).update();
    }
}
