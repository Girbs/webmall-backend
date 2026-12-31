package com.webmall.catalog.service;

import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.media.ImageProcessor;
import com.webmall.shared.media.MediaStorage;
import com.webmall.shared.security.*;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.InputStream;
import java.time.OffsetDateTime;
import java.util.*;

@Service
public class ProductImages {
    private static final org.slf4j.Logger log = LoggerFactory.getLogger(ProductImages.class);
    private final JdbcClient db;
    private final AccessPolicy access;
    private final MediaStorage storage;
    private final ImageProcessor processor;
    private final TransactionTemplate tx;

    public ProductImages(JdbcClient db, AccessPolicy access, MediaStorage storage,
                         ImageProcessor processor, TransactionTemplate tx) {
        this.db=db;
        this.access=access;
        this.storage=storage;
        this.processor=processor;
        this.tx=tx;
    }

    public record Request(String contentType, int size, UUID replaceId) {}
    public record Grant(String id) {}
    public record Photo(String id, String url, int width, int height, Long variantId, Long valueId) {}
    public record Scope(Long variantId, Long valueId) {}

    @Transactional
    public List<Photo> scope(long product, UUID image, Scope scope) {
        check(product,true);
        if (scope.variantId()!=null && scope.valueId()!=null) throw changed();
        if (scope.variantId()!=null && !db.sql("select id from product_variant where product_id=? and id=? and id<>product_id")
                .params(product,scope.variantId()).query(Long.class).optional().isPresent()) throw changed();
        if (scope.valueId()!=null && db.sql("""
            select count(*) from product_variant v join variant_attribute_value x on x.variant_id=v.id
            where v.product_id=? and x.value_id=?
            """).params(product,scope.valueId()).query(Integer.class).single()==0) throw changed();
        if (db.sql("update product_image set variant_id=?,value_id=? where product_id=? and id=? and sort_order is not null")
                .params(scope.variantId(),scope.valueId(),product,image.toString()).update()!=1) throw changed();
        return gallery(product);
    }
    private record Pending(String objectKey, String sourceType, int sourceSize, String replaceId) {}

    private boolean isProperty(long product, long company) {
        return db.sql("select count(*) from product where id=? and company_id=? and product_type='PROPERTY'")
                .params(product,company).query(Integer.class).single() > 0;
    }

    // Properties are managed with the real estate permissions; every other product with the catalog ones.
    private CompanyContext check(long product, boolean edit) {
        boolean property = isProperty(product,CompanyContextHolder.require().companyId());
        var ctx = access.requirePermission(property ? (edit ? Permission.PROPERTY_MANAGE : Permission.PROPERTY_VIEW)
                : (edit ? Permission.PRODUCT_MANAGE : Permission.PRODUCT_VIEW));
        db.sql("select id from product where id=? and company_id=?" + (edit ? " for update" : ""))
                .params(product,ctx.companyId()).query(Long.class).optional()
                .orElseThrow(() -> new NotFoundException("Product",product));
        return ctx;
    }

    private List<String> ids(long product) {
        return new ArrayList<>(db.sql("select id from product_image where product_id=? and sort_order is not null order by sort_order")
                .param(product).query(String.class).list());
    }

    public List<Photo> list(long product) {
        check(product,false);
        return gallery(product);
    }

    // MarketplaceController calls these only with products returned by its eligibility query.
    public List<Photo> gallery(long product) {
        if (!storage.enabled()) return List.of();
        return db.sql("select id,object_key,width,height,variant_id,value_id from product_image where product_id=? and sort_order is not null order by sort_order")
                .param(product).query((rs,i) -> new Photo(rs.getString(1),storage.url(rs.getString(2)),
                        rs.getInt(3),rs.getInt(4),rs.getObject(5,Long.class),rs.getObject(6,Long.class))).list();
    }

    public Map<Long,Set<Long>> values(long product) {
        Map<Long,Set<Long>> result=new HashMap<>();
        db.sql("select x.variant_id,x.value_id from variant_attribute_value x join product_variant v on v.id=x.variant_id where v.product_id=?")
                .param(product).query((rs,i)->Map.entry(rs.getLong(1),rs.getLong(2))).list()
                .forEach(pair -> result.computeIfAbsent(pair.getKey(),k->new HashSet<>()).add(pair.getValue()));
        return result;
    }

    public Map<Long,String> variantCovers(List<Long> ids) {
        if (ids.isEmpty() || !storage.enabled()) return Map.of();
        Map<Long,String> result=new HashMap<>();
        db.sql("""
            select v.id,i.object_key from product_variant v join product_image i on i.product_id=v.product_id
            where v.id in (:ids) and i.sort_order is not null and (i.variant_id=v.id or
            (i.variant_id is null and (i.value_id is null or exists
            (select 1 from variant_attribute_value x where x.variant_id=v.id and x.value_id=i.value_id))))
            order by case when i.variant_id is not null then 0 when i.value_id is not null then 1 else 2 end,i.sort_order
            """).param("ids",ids).query((rs,i)->Map.entry(rs.getLong(1),rs.getString(2))).list()
            .forEach(pair -> result.computeIfAbsent(pair.getKey(),k->storage.url(pair.getValue())));
        return result;
    }

    public Map<Long,String> primaryUrls(List<Long> products) {
        if (products.isEmpty() || !storage.enabled()) return Map.of();
        return db.sql("select product_id,object_key from product_image where product_id in (:ids) and sort_order=0")
                .param("ids",products).query((rs,i) -> Map.entry(rs.getLong(1),storage.url(rs.getString(2))))
                .list().stream().collect(java.util.stream.Collectors.toMap(Map.Entry::getKey,Map.Entry::getValue));
    }

    private void validateTarget(List<String> current, String replace) {
        if (replace != null && !current.contains(replace)) throw changed();
        if (replace == null && current.size() >= 8) throw new BusinessRuleException("A product can have up to eight images.");
    }

    @Transactional
    public Grant authorize(long product, Request request) {
        var ctx = check(product,true);
        processor.validate(request.contentType(),request.size());
        if (!storage.enabled()) throw new BusinessRuleException("Image uploads have not been enabled.");
        String replace = Objects.toString(request.replaceId(),null);
        validateTarget(ids(product),replace);
        if (db.sql("select count(*) from product_image where product_id=? and expires_at>current_timestamp")
                .param(product).query(Integer.class).single() >= 8)
            throw new BusinessRuleException("Too many pending uploads. Retry in five minutes.");
        String id = UUID.randomUUID().toString();
        String key = "products/"+ctx.companyId()+"/"+product+"/"+id+".jpg";
        db.sql("""
            insert into product_image(id,product_id,requested_by,object_key,source_type,source_size,replace_id,expires_at)
            values (?,?,?,?,?,?,?,?)
            """).params(id,product,ctx.userId(),key,request.contentType(),request.size(),replace,
                    OffsetDateTime.now().plusMinutes(5)).update();
        return new Grant(id);
    }

    private Pending pending(long product, String grant, CompanyContext ctx, boolean lock) {
        return db.sql("""
            select object_key,source_type,source_size,replace_id from product_image
            where product_id=? and id=? and requested_by=? and size_bytes is null and expires_at>current_timestamp
            """ + (lock ? " for update" : "")).params(product,grant,ctx.userId()).query(Pending.class)
                .optional().orElseThrow(() -> new BusinessRuleException("Upload expired or unavailable. Choose the file again."));
    }

    public List<Photo> upload(long product, UUID grant, String type, InputStream stream) {
        String id = grant.toString();
        var ctx = check(product,false);
        access.requirePermission(isProperty(product,ctx.companyId()) ? Permission.PROPERTY_MANAGE : Permission.PRODUCT_MANAGE);
        var request = pending(product,id,ctx,false);
        if (!request.sourceType().equals(type)) throw changed();
        var image = processor.process(stream,type,request.sourceSize());
        // Read and decode outside the lock. Recheck the grant under lock before writing to S3.
        var result = tx.execute(status -> {
            var locked = check(product,true);
            var target = pending(product,id,locked,true);
            var current = ids(product);
            validateTarget(current,target.replaceId());
            int index = current.size();
            if (target.replaceId()!=null) {
                index = current.indexOf(target.replaceId());
                db.sql("""
                    update product_image set variant_id=(select variant_id from product_image where id=?),
                    value_id=(select value_id from product_image where id=?) where id=?
                    """).params(target.replaceId(),target.replaceId(),id).update();
                retire(product,target.replaceId());
            }
            try {
                storage.put(target.objectKey(),image.bytes(),"image/jpeg");
            } catch (RuntimeException failure) {
                log.warn("Product image upload failed product={} actor={}",product,ctx.userId());
                throw failure;
            }
            db.sql("update product_image set sort_order=?,expires_at=null,width=?,height=?,size_bytes=? where product_id=? and id=?")
                    .params(index,image.width(),image.height(),image.bytes().length,product,id).update();
            return gallery(product);
        });
        log.info("Product image stored product={} actor={} replacement={}",product,ctx.userId(),request.replaceId()!=null);
        return result;
    }

    private BusinessRuleException changed() {
        return new BusinessRuleException("Image selection changed. Refresh and try again.");
    }

    private void retire(long product, String id) {
        db.sql("update product_image set sort_order=null,expires_at=current_timestamp where product_id=? and id=?")
                .params(product,id).update();
    }

    @Transactional
    public List<Photo> update(long product, List<String> order, String remove) {
        var ctx = check(product,true);
        if (!storage.enabled()) throw new BusinessRuleException("Image management is disabled.");
        var current = ids(product);
        if (remove != null) {
            if (!current.remove(remove)) throw changed();
            retire(product,remove);
            order = current;
        }
        if (order == null || order.size()!=current.size() || !order.containsAll(current)) throw changed();
        for (int i=0;i<order.size();i++)
            db.sql("update product_image set sort_order=? where product_id=? and id=?").params(i,product,order.get(i)).update();
        log.info("Product gallery updated product={} actor={} removal={}",product,ctx.userId(),remove!=null);
        return gallery(product);
    }

    // Expired grants cover abandoned requests and S3 writes followed by a database rollback.
    @Scheduled(fixedDelay=300000)
    public void cleanup() {
        if (!storage.enabled()) return;
        var cutoff = OffsetDateTime.now().minusMinutes(1);
        var expired = db.sql("select id from product_image where expires_at<? order by expires_at limit 50")
                .param(cutoff).query(String.class).list();
        for (var id : expired) {
            try {
                tx.executeWithoutResult(status -> db.sql("select object_key from product_image where id=? and expires_at<? for update")
                        .params(id,cutoff).query(String.class).optional().ifPresent(key -> {
                            storage.remove(key);
                            db.sql("delete from product_image where id=?").param(id).update();
                        }));
            } catch (RuntimeException failure) {
                log.warn("Product image cleanup deferred");
                break;
            }
        }
    }
}
