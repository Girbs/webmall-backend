package com.webmall.catalog.service;

import com.webmall.shared.exception.BusinessRuleException;
import com.webmall.shared.exception.NotFoundException;
import com.webmall.shared.security.AccessPolicy;
import com.webmall.shared.security.Permission;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class VariantCatalog {
    private final JdbcClient db;
    private final AccessPolicy access;
    private final JdbcTemplate batch;

    public VariantCatalog(JdbcClient db, AccessPolicy access, JdbcTemplate batch) {
        this.batch = batch;
        this.db = db;
        this.access = access;
    }

    public record Spec(String name, String kind, String content, String unit) {}
    public record Option(Long id, Map<String,String> attributes, String sku, String barcode,
                         BigDecimal price, boolean active, List<Spec> specs) {}
    public record Setup(long version, String tracking, List<Option> variants, List<Spec> specs) {}
    public record Value(long id, String name, String label) {}
    private record Header(long version, String tracking, boolean varied) {}
    private record Row(Long id,String sku,String barcode,BigDecimal price,boolean active) {}
    private record Feature(Long variantId,String name,String kind,String content,String unit) {}
    private record Choice(long variantId,long valueId,String name,String label) {}

    private Header header(long id, long company, boolean lock) {
        return db.sql("select variant_version as version,tracking,varied from product where id=? and company_id=? and not internal_service and product_type<>'PROPERTY'"
                + (lock ? " for update" : "")).params(id,company).query(Header.class).optional()
                .orElseThrow(() -> new NotFoundException("Product",id));
    }

    public List<Value> dictionary() {
        long company = access.requirePermission(Permission.PRODUCT_MANAGE).companyId();
        return db.sql("""
            select av.id,a.name,av.label from product_attribute a join attribute_value av on av.attribute_id=a.id
            where a.company_id=? order by a.name,av.label
            """).param(company).query(Value.class).list();
    }

    @Transactional(readOnly=true)
    public Setup get(long product) {
        var company = access.requirePermission(Permission.PRODUCT_VIEW).companyId();
        var h = header(product,company,false);
        var attributes = attributes(product);
        var specs = specifications(product);
        var rows = db.sql("select id,sku,barcode,price,active from product_variant where product_id=? and id<>product_id order by id")
                .param(product).query(Row.class).list().stream()
                .map(v -> new Option(v.id(),attributes.get(v.id()),v.sku(),v.barcode(),v.price(),v.active(),
                        specs.getOrDefault(v.id(),List.of()))).toList();
        return new Setup(h.version(),h.tracking(),rows,specs.getOrDefault(0L,List.of()));
    }

    public Map<Long,Map<String,String>> attributes(long product) {
        Map<Long,Map<String,String>> result = new HashMap<>();
        db.sql("""
            select v.id as variant_id,av.id as value_id,a.name,av.label from product_variant v
            join variant_attribute_value x on x.variant_id=v.id
            join attribute_value av on av.id=x.value_id join product_attribute a on a.id=av.attribute_id
            where v.product_id=? order by a.id
            """).param(product).query(Choice.class).list().forEach(c ->
                result.computeIfAbsent(c.variantId(), k -> new LinkedHashMap<>()).put(c.name(),c.label()));
        return result;
    }

    public Map<Long,List<Spec>> specifications(long product) {
        return db.sql("select variant_id,name,kind,content,unit from product_specification where product_id=? order by id")
                .param(product).query(Feature.class).list().stream().collect(Collectors.groupingBy(
                        f -> f.variantId()==null ? 0L : f.variantId(),
                        Collectors.mapping(f -> new Spec(f.name(),f.kind(),f.content(),f.unit()),Collectors.toList())));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new BusinessRuleException(message);
    }

    private static String clean(String text,int max) {
        require(text!=null && !text.isBlank() && text.trim().length()<=max,"Enter a value of 1–"+max+" characters.");
        return text.trim();
    }

    private void collectSpecs(List<Object[]> records,long product,Long variant,List<Spec> specs) {
        if (specs==null) return;
        require(specs.size()<=60,"Use up to 60 specifications.");
        Set<String> names = new HashSet<>();
        for (var s : specs) {
            require(s!=null && s.kind()!=null,"Choose a specification type.");
            String name=clean(s.name(),60), value=clean(s.content(),500);
            require(names.add(name.toLowerCase(Locale.ROOT)),"Duplicate specification: "+name);
            switch (s.kind()) {
                case "NUMBER" -> {
                    try { new BigDecimal(value); }
                    catch (NumberFormatException e) { throw new BusinessRuleException("Enter a number for "+name); }
                }
                case "BOOLEAN" -> require(value.equals("true") || value.equals("false"),"Choose true or false.");
                case "TEXT" -> { }
                default -> throw new BusinessRuleException("Unknown specification type.");
            }
            String unit = s.unit()==null || s.unit().isBlank() ? null : clean(s.unit(),24);
            records.add(new Object[]{product,variant,name,s.kind(),value,unit});
        }
    }

    // Resolve and insert dictionary terms in batches, independent of the size of the matrix.
    private Map<String,Long> terms(long company, List<Option> options) {
        Map<String,String> names = new LinkedHashMap<>();
        for (var option : options) {
            require(option!=null && option.attributes()!=null && !option.attributes().isEmpty()
                    && option.attributes().size()<=6,"Choose between one and six attributes.");
            for (String name:option.attributes().keySet()) {
                String text=clean(name,40);
                names.putIfAbsent(text.toLowerCase(Locale.ROOT),text);
            }
        }
        if (names.isEmpty()) return Map.of();
        Map<String,Long> terms=new HashMap<>();
        String axes="select normalized,id from product_attribute where company_id=:company and normalized in (:names)";
        Runnable loadAxes=()->db.sql(axes).param("company",company).param("names",names.keySet())
                .query((rs,i)->Map.entry(rs.getString(1),rs.getLong(2))).list()
                .forEach(entry->terms.put("a:"+entry.getKey(),entry.getValue()));
        loadAxes.run();
        List<Object[]> inserts=new ArrayList<>();
        names.forEach((key,text)->{
            if (!terms.containsKey("a:"+key)) inserts.add(new Object[]{company,text,key});
        });
        if (!inserts.isEmpty()) {
            batch.batchUpdate("insert into product_attribute(company_id,name,normalized) values (?,?,?)",inserts);
            loadAxes.run();
        }
        var axesIds=List.copyOf(terms.values());
        Runnable loadValues=()->db.sql("select attribute_id,normalized,id from attribute_value where attribute_id in (:axes)")
                .param("axes",axesIds).query((rs,i)->Map.entry(rs.getLong(1)+":"+rs.getString(2),rs.getLong(3)))
                .list().forEach(entry->terms.put(entry.getKey(),entry.getValue()));
        loadValues.run();
        Map<String,Object[]> missing=new LinkedHashMap<>();
        for (var option:options) option.attributes().forEach((name,raw)->{
            long axis=terms.get("a:"+name.trim().toLowerCase(Locale.ROOT));
            String text=clean(raw,48), normalized=text.toLowerCase(Locale.ROOT);
            String key=axis+":"+normalized;
            if (!terms.containsKey(key)) missing.putIfAbsent(key,new Object[]{axis,text,normalized});
        });
        if (!missing.isEmpty()) {
            batch.batchUpdate("insert into attribute_value(attribute_id,label,normalized) values (?,?,?)",new ArrayList<>(missing.values()));
            loadValues.run();
        }
        return terms;
    }

    private Map<String,Long> variantIds(long product) {
        return db.sql("select combination,id from product_variant where product_id=? and id<>product_id")
                .param(product).query((rs,i)->Map.entry(rs.getString(1),rs.getLong(2))).list()
                .stream().collect(Collectors.toMap(Map.Entry::getKey,Map.Entry::getValue));
    }

    @Transactional
    public Setup save(long product, Setup setup) {
        long company = access.requirePermission(Permission.PRODUCT_MANAGE).companyId();
        db.sql("select id from company where id=? for update").param(company).query(Long.class).single();
        var h = header(product,company,true);
        require(setup.version()==h.version(),"Options changed. Reload before editing.");
        require(setup.tracking()!=null && Set.of("NONE","LOT","SERIAL").contains(setup.tracking()),"Choose a tracking mode.");
        var options=setup.variants();
        require(options!=null && options.size()<=200,"Use up to 200 configurations.");
        boolean varied=!options.isEmpty();
        require(!h.varied() || varied,"Deactivate existing configurations to preserve their history.");
        if (h.varied()!=varied || !h.tracking().equals(setup.tracking())) {
            require(db.sql("""
                select count(*) from reception_line l join product_variant v on v.id=l.variant_id where v.product_id=?
                """).param(product).query(Long.class).single()==0,
                    "Set tracking and variations before receiving stock. Existing receipts must keep their configuration.");
        }
        var existing = variantIds(product);
        Set<String> used=new HashSet<>();
        for (var row:options) {
            require(row!=null,"Configuration required.");
            String sku=clean(row.sku(),60);
            require(sku.matches("[a-zA-Z0-9._-]+") && used.add(sku.toLowerCase(Locale.ROOT)),"Invalid or duplicate SKU: "+sku);
        }
        if (!used.isEmpty()) require(db.sql("""
                select count(*) from product_variant v join product p on p.id=v.product_id
                where p.company_id=:company and (v.product_id<>:product or v.id=v.product_id) and lower(v.sku) in (:skus)
                """).param("company",company).param("product",product).param("skus",used)
                .query(Long.class).single()==0,"A SKU is already assigned to another item.");
        Set<Long> axes=null;
        Set<String> combinations=new HashSet<>();
        var terms=terms(company,options);
        List<Object[]> additions=new ArrayList<>(), updates=new ArrayList<>(), links=new ArrayList<>(), specs=new ArrayList<>();
        Map<String,Map<Long,Long>> newChoices=new LinkedHashMap<>();
        Map<String,List<Spec>> newSpecs=new HashMap<>();
        collectSpecs(specs,product,null,setup.specs());
        for (Option option: options) {
            String sku=option.sku().trim();
            require(option.price()==null || option.price().signum()>0 && option.price().scale()<=4
                    && option.price().precision()-option.price().scale()<=15,"Enter a positive price with up to four decimals.");
            String barcode=option.barcode()==null || option.barcode().isBlank() ? null : clean(option.barcode(),60);
            Map<Long,Long> values=new TreeMap<>();
            List<String> labels=new ArrayList<>();
            for (var pair : option.attributes().entrySet()) {
                String name=clean(pair.getKey(),40), label=clean(pair.getValue(),48);
                long attr=terms.get("a:"+name.toLowerCase(Locale.ROOT));
                long value=terms.get(attr+":"+label.toLowerCase(Locale.ROOT));
                require(values.put(attr,value)==null,"Choose one value per attribute.");
                labels.add(name+": "+label);
            }
            if (axes==null) axes=values.keySet();
            require(axes.equals(values.keySet()),"Every configuration must use the same attributes.");
            String combination=values.toString();
            require(combinations.add(combination),"Duplicate configuration.");
            Long id=option.id();
            if (id==null) {
                additions.add(new Object[]{product,combination,String.join(" · ",labels),sku,barcode,option.price(),option.active()});
                newChoices.put(combination,values);
                newSpecs.put(combination,option.specs());
            } else {
                require(id.equals(existing.remove(combination)),"Keep existing combinations intact. Add a new configuration instead.");
                updates.add(new Object[]{sku,barcode,option.price(),option.active(),id,product});
                collectSpecs(specs,product,id,option.specs());
            }
        }
        require(existing.isEmpty(),"Deactivate existing configurations instead of removing them.");
        if (!updates.isEmpty()) batch.batchUpdate("update product_variant set sku=?,barcode=?,price=?,active=? where id=? and product_id=?",updates);
        if (!additions.isEmpty()) {
            batch.batchUpdate("insert into product_variant(product_id,combination,label,sku,barcode,price,active) values (?,?,?,?,?,?,?)",additions);
            var ids=variantIds(product);
            newChoices.forEach((key,values)->{
                Long id=ids.get(key);
                values.forEach((axis,value)->links.add(new Object[]{id,axis,value}));
                collectSpecs(specs,product,id,newSpecs.get(key));
            });
            batch.batchUpdate("insert into variant_attribute_value(variant_id,attribute_id,value_id) values (?,?,?)",links);
        }
        db.sql("delete from product_specification where product_id=?").param(product).update();
        if (!specs.isEmpty()) batch.batchUpdate("insert into product_specification(product_id,variant_id,name,kind,content,unit) values (?,?,?,?,?,?)",specs);
        db.sql("update product_variant set active=? where id=? and product_id=?").params(!varied,product,product).update();
        db.sql("update product set varied=?,tracking=?,variant_version=variant_version+1,version=version+1,updated_at=current_timestamp where id=?")
                .params(varied,setup.tracking(),product).update();
        return get(product);
    }
}
