package com.webmall.sales.service;

import com.webmall.company.api.CompanyLookup;
import com.webmall.sales.repository.PaymentRepository;
import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.security.*;
import com.webmall.shared.media.MediaStorage;
import com.webmall.shared.media.ImageProcessor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/webmall/api/v1")
@RequiredArgsConstructor
@Transactional
public class BusinessEvents {
    private final MediaStorage storage;
    private final ImageProcessor images;
    private final JdbcClient db;
    private final AccessPolicy access;
    private final CustomerAccessPolicy customers;
    private final ServiceOrders orders;
    private final PaymentRepository payments;
    private final CompanyLookup companies;
    private final com.webmall.rewards.RewardService rewards;

    public record Tier(@NotBlank @Size(max=80) String name,
                       @NotNull @Positive @Digits(integer=8,fraction=2) BigDecimal price) {}
    public record Create(@NotBlank @Size(max=150) String name, @NotBlank @Size(max=2000) String description,
        @NotBlank @Size(max=80) String category, @Size(max=700000) String imageData, @NotBlank @Size(max=250) String venue,
        @NotBlank @Size(max=80) String zone, @NotNull @Future(message="Choose a start date and time in the future.") Instant starts, @NotNull Instant ends,
        @Positive int capacity, @NotNull @Pattern(regexp="INFO|EXTERNAL|FREE|PAID") String mode,
        @Size(max=1000) String externalUrl, boolean restricted, @NotNull @Size(max=20) List<@Valid @NotNull Tier> tiers) {}
    public record Option(long id,String name,BigDecimal price) {}
    public record Event(long id,String name,String description,String category,String image,String venue,String zone,
            Instant starts,Instant ends,String mode,String externalUrl,String currency,String merchant,String slug,
            boolean published,String privateKey,int capacity,int registered,List<Option> tiers,long revision,boolean ticketTermsLocked,
            Map<Long,com.webmall.rewards.RewardService.Offer> offers) {}
    public record Registration(long tier,String invite) {}
    public record Pass(long id,String name,String tier,Long orderId,String credential,String status,Instant starts,String venue) {}
    public record Scan(@NotBlank @Size(max=36) String credential) {}

    private static void check(boolean valid,String message) {
        if (!valid) throw new BusinessRuleException(message);
    }

    private long merchant() {
        var ctx=access.requireCompanyPermission(Permission.COMPANY_MANAGE);
        check(ctx.features().contains("EVENTS"),"Events license required");
        return ctx.companyId();
    }

    private static boolean https(String value) {
        try {
            var uri=java.net.URI.create(value);
            return "https".equals(uri.getScheme()) && uri.getHost()!=null && uri.getUserInfo()==null;
        } catch (IllegalArgumentException ex) { return false; }
    }

    @ExceptionHandler(org.springframework.web.bind.MethodArgumentNotValidException.class)
    public org.springframework.http.ProblemDetail invalidEvent(
            org.springframework.web.bind.MethodArgumentNotValidException failure) {
        Map<String,String> fields = new TreeMap<>();
        failure.getBindingResult().getFieldErrors().forEach(error ->
                fields.putIfAbsent(error.getField(), error.getDefaultMessage()));
        if (failure.getBindingResult().getTarget() instanceof Create event && event.starts()!=null
                && event.ends()!=null && !event.ends().isAfter(event.starts())) {
            fields.put("ends","End date and time must be after the start.");
        }
        return eventErrors(fields);
    }

    private org.springframework.http.ProblemDetail eventErrors(Map<String,String> fields) {
        StringJoiner summary = new StringJoiner(" · ");
        fields.forEach((key,message) -> summary.add(key + " — " + message));
        var problem = org.springframework.http.ProblemDetail.forStatusAndDetail(
                org.springframework.http.HttpStatus.BAD_REQUEST, summary.toString());
        problem.setTitle("Validation failed");
        problem.setProperty("errors", fields);
        return problem;
    }

    @PostMapping("/merchants/me/events")
    public long create(@Valid @RequestBody Create e) {
        long company=merchant();
        return save(company,e,null,0);
    }

    @PutMapping("/merchants/me/events/{id}")
    public void edit(@PathVariable long id,@RequestParam long revision,@Valid @RequestBody Create e) {
        save(merchant(),e,id,revision);
    }

    private long save(long company,Create e,Long editing,long revision) {
        check(ZoneId.getAvailableZoneIds().contains(e.zone()),"Unrecognized event time zone");
        check(e.ends().isAfter(e.starts()),"End date and time must be after the start.");

        check(!e.mode().equals("EXTERNAL") || e.externalUrl()!=null && https(e.externalUrl()),"Enter an HTTPS registration link");
        boolean paid=e.mode().equals("PAID");
        check(!paid || companies.licensed(company,"FINANCE"),"Paid events require Finance");
        check(paid==!e.tiers().isEmpty() && e.tiers().stream().map(Tier::name).distinct().count()==e.tiers().size(),
                "Provide unique ticket types for paid events only");
        if (editing!=null) {
            update(company,editing,revision,e);
            savePhoto(company,editing,e.imageData());
            return editing;
        }
        var keys=new GeneratedKeyHolder();
        db.sql("""
            insert into business_event(company_id,name,description,category,image,venue,zone,starts,ends,capacity,currency,mode,external_url,private_key)
            values(?,?,?,?,?,?,?,?,?,?,?,?,?,?)
            """).params(company,e.name(),e.description(),e.category(),null,e.venue(),e.zone(),
                java.sql.Timestamp.from(e.starts()),java.sql.Timestamp.from(e.ends()),e.capacity(),companies.getView(company).currency(),
                e.mode(),e.mode().equals("EXTERNAL")?e.externalUrl():null,e.restricted()?UUID.randomUUID().toString():null)
                .update(keys,"id");
        long id=keys.getKey().longValue();
        insertTiers(id,e);
        savePhoto(company,id,e.imageData());
        return id;
    }

    private String photoUrl(String image) {
        if (image == null || https(image)) return image;
        return storage.enabled() && image.startsWith("merchants/") ? storage.url(image) : null;
    }

    // Null preserves the saved image. An empty string explicitly removes it.
    private void savePhoto(long company,long id,String data) {
        if (data == null) return;
        String prefix = "merchants/" + company + "/events/" + id + "/";
        String old = db.sql("select coalesce(image,'') from business_event where company_id=? and id=?")
                .params(company,id).query(String.class).single();
        String next = data.isEmpty() ? null : prefix + UUID.randomUUID() + ".jpg";
        if (next != null || old.startsWith(prefix)) check(storage.enabled(),"Event image storage is unavailable.");
        byte[] jpeg = null;
        if (next != null) {
            byte[] input;
            try {
                input = Base64.getDecoder().decode(data);
            } catch (IllegalArgumentException invalid) {
                throw new BusinessRuleException("Choose a valid event image.");
            }
            jpeg = images.process(new java.io.ByteArrayInputStream(input),"image/jpeg",input.length).bytes();
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCompletion(int status) {
                String retired = status == STATUS_COMMITTED ? old : status == STATUS_ROLLED_BACK ? next : null;
                if (retired == null || !retired.startsWith(prefix)) return;
                try {
                    storage.remove(retired);
                } catch (RuntimeException failure) {
                    org.slf4j.LoggerFactory.getLogger(BusinessEvents.class).warn("Photo cleanup needed for event {}",id);
                }
            }
        });
        if (next != null) {
            storage.put(next,jpeg,"image/jpeg");
            storage.verify(next,jpeg);
        }
        db.sql("update business_event set image=? where company_id=? and id=?").params(next,company,id).update();
    }

    private void insertTiers(long id,Create e) {
        if (e.mode().equals("FREE")) addTier(id,"General admission",BigDecimal.ZERO);
        for (var tier:e.tiers()) addTier(id,tier.name(),tier.price());
    }

    private boolean hasAdmissions(long id) {
        return db.sql("select exists(select 1 from admission where event_id=?)").param(id).query(Boolean.class).single();
    }

    private List<Option> options(long id) {
        return db.sql("select id,name,price from admission_tier where event_id=? order by price,id")
                .param(id).query(Option.class).list();
    }

    private void update(long company,long id,long revision,Create e) {
        // Registration takes the same row lock before checking capacity and prices.
        var mode=db.sql("""
            select mode from business_event where id=? and company_id=? and revision=?
            and starts>current_timestamp for update
            """).params(id,company,revision).query(String.class).optional()
                .orElseThrow(()->new BusinessRuleException("Event unavailable or changed. Refresh the events list."));
        check(e.capacity()>=count(id),"Capacity cannot be lower than current reservations.");
        boolean changed=!mode.equals(e.mode());
        if (!changed && mode.equals("PAID")) {
            var prices=new TreeMap<String,BigDecimal>();
            for (var tier:options(id)) prices.put(tier.name(),tier.price().stripTrailingZeros());
            changed=prices.size()!=e.tiers().size() || e.tiers().stream().anyMatch(t ->
                !t.price().stripTrailingZeros().equals(prices.get(t.name())));
        }
        if (changed) {
            check(!hasAdmissions(id),"Registration type and prices are locked after the first reservation.");
            db.sql("delete from admission_tier where event_id=?").param(id).update();
            insertTiers(id,e);
        }
        db.sql("""
            update business_event set name=?,description=?,category=?,venue=?,starts=?,ends=?,
                capacity=?,mode=?,external_url=?,revision=revision+1,
                private_key=case when ? then coalesce(private_key,?) else null end
            where id=? and company_id=?
            """).params(e.name(),e.description(),e.category(),e.venue(),
                java.sql.Timestamp.from(e.starts()),java.sql.Timestamp.from(e.ends()),e.capacity(),e.mode(),
                e.mode().equals("EXTERNAL")?e.externalUrl():null,e.restricted(),UUID.randomUUID().toString(),id,company).update();
    }

    private void addTier(long event,String name,BigDecimal price) {
        db.sql("insert into admission_tier(event_id,name,price) values(?,?,?)").params(event,name,price).update();
    }

    @PostMapping("/merchants/me/events/{id}/publication")
    public void publish(@PathVariable long id,@RequestParam boolean published) {
        long company=merchant();
        var profile=companies.getView(company);
        check(!published || profile.storefrontPublished() && (profile.directoryVisible() && companies.licensed(company,"PRESENCE")
                || profile.sellsOnline() && companies.licensed(company,"COMMERCE")),"Publish your business profile first");
        check(db.sql("update business_event set published=?,revision=revision+1 where company_id=? and id=? and ends>current_timestamp")
                .params(published,company,id).update()==1,"Event unavailable");
    }

    private static final String PUBLIC = """
        e.published and e.starts>current_timestamp and c.storefront_published
        and exists(select 1 from company_feature f where f.company_id=c.id and f.code='EVENTS')
        and (e.mode<>'PAID' or (e.currency=c.currency and exists(select 1 from company_feature f where f.company_id=c.id and f.code='FINANCE')))
        and """ + " " + CompanyLookup.DIRECTORY;

    private int count(long event) {
        return db.sql("""
            select count(*) from admission a left join sales_order o on o.id=a.order_id
            where a.event_id=? and (a.order_id is null or o.status<>'CANCELLED' or a.checked_at is not null)
            """).param(event).query(Integer.class).single();
    }

    @GetMapping("/merchants/me/events")
    public List<Event> mine() { return list(merchant(),"",""); }

    @GetMapping("/marketplace/events")
    public List<Event> discover(@RequestParam(defaultValue="") String slug,@RequestParam(defaultValue="") String invite) {
        return list(null,slug,invite);
    }

    private List<Event> list(Long company,String slug,String invite) {
        var query=db.sql("select e.*,c.display_name,c.storefront_slug from business_event e join company c on c.id=e.company_id where "
            +(company!=null?"e.company_id=? order by e.starts desc":PUBLIC+
                " and (?='' or c.storefront_slug=?) and (e.private_key is null or e.private_key=?) order by e.starts")+" limit 100");
        if (company!=null) query.param(company); else query.params(slug,slug,invite);
        var events=query.query((r,i)-> {
            long id=r.getLong("id");
            return new Event(id,r.getString("name"),r.getString("description"),r.getString("category"),photoUrl(r.getString("image")),
                r.getString("venue"),r.getString("zone"),r.getTimestamp("starts").toInstant(),r.getTimestamp("ends").toInstant(),
                r.getString("mode"),r.getString("external_url"),r.getString("currency"),r.getString("display_name"),
                r.getString("storefront_slug"),r.getBoolean("published"),company==null?null:r.getString("private_key"),
                r.getInt("capacity"),count(id),options(id),r.getLong("revision"),company!=null && hasAdmissions(id),Map.of());
        }).list();
        if (company!=null) return events;
        // Public listings show the same automatic event promotion that registration will apply to a paid ticket.
        var owners=new HashMap<Long,Long>();
        db.sql("select id,company_id from business_event where id in (:ids)").param("ids",events.isEmpty()?List.of(-1L):events.stream().map(Event::id).toList())
            .query((r,i)->{owners.put(r.getLong(1),r.getLong(2));return 0;}).list();
        var listed=new ArrayList<com.webmall.rewards.RewardService.Listed>();
        for (var e:events) if ("PAID".equals(e.mode()) && owners.containsKey(e.id()))
            for (var tier:e.tiers()) listed.add(new com.webmall.rewards.RewardService.Listed(tier.id(),owners.get(e.id()),e.currency(),tier.price(),null,e.id()));
        var offers=rewards.offers("EVENT",listed);
        return events.stream().map(e->{
            var mine=new HashMap<Long,com.webmall.rewards.RewardService.Offer>();
            e.tiers().forEach(t->{ if (offers.containsKey(t.id())) mine.put(t.id(),offers.get(t.id())); });
            return new Event(e.id(),e.name(),e.description(),e.category(),e.image(),e.venue(),e.zone(),e.starts(),e.ends(),e.mode(),
                e.externalUrl(),e.currency(),e.merchant(),e.slug(),e.published(),e.privateKey(),e.capacity(),e.registered(),e.tiers(),
                e.revision(),e.ticketTermsLocked(),mine);
        }).toList();
    }

    @PostMapping("/customers/me/events/{id}")
    public void register(@PathVariable long id,@RequestBody Registration registration) {
        long customer=customers.require(Permission.ORDER_PLACE).customerId();
        var company=db.sql("select company_id from business_event where id=? for update").param(id)
                .query(Long.class).optional().orElseThrow(()->new BusinessRuleException("Event unavailable"));
        var tier=db.sql("""
            select t.id,t.name,t.price from admission_tier t join business_event e on e.id=t.event_id
            join company c on c.id=e.company_id where e.id=? and t.id=? and (e.private_key is null or e.private_key=?)
            and """+" "+PUBLIC).params(id,registration.tier(),registration.invite()).query(Option.class).optional()
                .orElseThrow(()->new BusinessRuleException("Ticket unavailable"));
        if (!db.sql("select id from admission where event_id=? and customer_id=?").params(id,customer).query(Long.class).list().isEmpty()) return;
        check(count(id)<db.sql("select capacity from business_event where id=?").param(id).query(Integer.class).single(),"Sold out");
        String title=db.sql("select name from business_event where id=?").param(id).query(String.class).single();
        Long order=tier.price().signum()==0?null:orders.ticketOrder(id,company,customer,title+" · "+tier.name(),tier.price());
        db.sql("insert into admission(event_id,tier_id,customer_id,order_id,credential) values(?,?,?,?,?)")
            .params(id,tier.id(),customer,order,UUID.randomUUID().toString()).update();
    }

    private static final String PASSES="""
        select a.id,e.name,t.name as tier,a.order_id,a.credential,a.checked_at,e.starts,e.venue,o.status,o.total,e.ends
        from admission a join business_event e on e.id=a.event_id join admission_tier t on t.id=a.tier_id
        left join sales_order o on o.id=a.order_id where
        """;

    private List<Pass> passes(String condition,Object... args) {
        return db.sql(PASSES+condition).params(args).query((r,i)->{
            Long order=r.getObject(4,Long.class);
            String status=r.getTimestamp(6)!=null?"USED":"CANCELLED".equals(r.getString(9))?"CANCELLED":
                    !r.getTimestamp(11).toInstant().isAfter(Instant.now())?"EXPIRED":
                    order!=null && payments.receivedFor(order).compareTo(r.getBigDecimal(10))<0?"UNPAID":"VALID";
            return new Pass(r.getLong(1),r.getString(2),r.getString(3),order,
                status.equals("VALID")?r.getString(5):null,status,r.getTimestamp(7).toInstant(),r.getString(8));
        }).list();
    }

    @GetMapping("/customers/me/tickets")
    public List<Pass> tickets() {
        return passes("a.customer_id=? order by e.starts desc",customers.require(Permission.ORDER_PLACE).customerId());
    }

    @GetMapping("/merchants/me/events/{id}/tickets")
    public List<Pass> admissions(@PathVariable long id) {
        return passes("e.company_id=? and e.id=? order by a.id desc",merchant(),id).stream()
            .map(t -> new Pass(t.id(),t.name(),t.tier(),t.orderId(),null,t.status(),t.starts(),t.venue())).toList();
    }

    @PostMapping("/merchants/me/events/{id}/check-in")
    public Map<String,String> admit(@PathVariable long id,@Valid @RequestBody Scan scan) {
        long company=merchant();
        // Serialize with payment voids and cancellation before rechecking ticket validity.
        var orderIds=db.sql("""
            select a.order_id from admission a join business_event e on e.id=a.event_id
            where e.company_id=? and e.id=? and a.credential=? and a.order_id is not null
            """).params(company,id,scan.credential()).query(Long.class).list();
        if (!orderIds.isEmpty()) db.sql("select id from sales_order where id=? and company_id=? for update")
                .params(orderIds.get(0),company).query(Long.class).single();
        var matches=passes("e.company_id=? and e.id=? and a.credential=?",company,id,scan.credential());
        check(matches.size()==1 && matches.get(0).status().equals("VALID"),"Invalid, unpaid or already used ticket");
        var ticket=matches.get(0);
        check(db.sql("update admission set checked_at=current_timestamp where id=? and checked_at is null")
            .param(ticket.id()).update()==1,"Already checked in");
        return Map.of("message","Admitted · "+ticket.tier());
    }
}
