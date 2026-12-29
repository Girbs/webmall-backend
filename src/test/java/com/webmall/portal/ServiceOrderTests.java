package com.webmall.portal;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class ServiceOrderTests extends OrderTestSupport {
    @org.springframework.boot.test.mock.mockito.MockBean com.webmall.shared.media.MediaStorage storage;

    @Test void uploadedPhotoIsStoredByKeyAndPreservedOnEdit() throws Exception {
        long company=companyId(OWNER);
        jdbc.update("insert into company_license(company_id,license_id,status) select ?,id,'ACTIVE' from license where code='EVENTS'",company);
        org.mockito.Mockito.when(storage.enabled()).thenReturn(true);
        String path=BASE+"/me/events";
        String body="""
            {"name":"Concert","category":"Music","description":"Live","venue":"Hall","zone":"UTC",
             "starts":"2099-01-01T10:00:00Z","ends":"2099-01-01T12:00:00Z","mode":"INFO","capacity":1,
             "imageData":%s,"tiers":[]}
            """;
        var bytes=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(32,16,1),"jpg",bytes);
        String data=json.writeValueAsString(java.util.Base64.getEncoder().encodeToString(bytes.toByteArray()));
        String id=mvc.perform(as(post(path),OWNER,body.formatted(data))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String key=jdbc.queryForObject("select image from business_event where id=?",String.class,Long.valueOf(id));
        assertThat(key).startsWith("merchants/"+company+"/events/"+id+"/").endsWith(".jpg");
        org.mockito.Mockito.verify(storage).verify(org.mockito.Mockito.eq(key),org.mockito.Mockito.any(byte[].class));
        org.mockito.Mockito.when(storage.url(key)).thenReturn("https://cdn.example.test/photo.jpg");
        String edit=path+"/"+id+"?revision=";
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(edit+0),OWNER,body.formatted("null")))
                .andExpect(status().isOk());
        assertThat(fetch("/me/events",OWNER).at("/0/image").asText()).isEqualTo("https://cdn.example.test/photo.jpg");
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(edit+1),OWNER,body.formatted("\"\"")))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select image from business_event where id=?",String.class,Long.valueOf(id))).isNull();
    }

    @Test void invalidEventIdentifiesDatesAndTicketPrice() throws Exception {
        String response=mvc.perform(as(post(BASE+"/me/events"),OWNER,"""
            {"name":"Concert","category":"Music","description":"Live","venue":"Hall","zone":"UTC",
            "starts":"2020-12-28T16:43:00Z","ends":"2020-12-25T16:43:00Z","mode":"PAID","capacity":213,
            "tiers":[{"name":"General admission","price":0}]}
            """)).andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString();
        var problem=json.readTree(response);
        assertThat(problem.path("detail").asText()).contains("starts","ends","tiers[0].price");
        assertThat(problem.at("/errors/starts").asText()).contains("future");
        assertThat(problem.at("/errors/ends").asText()).contains("after");
    }

    @Test void fixedServiceUsesPublishedPriceAndNoInventory() throws Exception {
        long company=companyId(OWNER);
        jdbc.update("update company set offers_services=true,storefront_published=true,directory_visible=true where id=?",company);
        jdbc.update("""
            insert into company_license(company_id,license_id,status)
            select ?,id,'ACTIVE' from license where code='SERVICES'
            and not exists(select 1 from company_license where company_id=? and license_id=license.id)
            """,company,company);
        var id=json.readTree(mvc.perform(as(post(BASE+"/me/products"),OWNER,"""
            {"name":"Training","sku":"TRAIN-FIXED","online":true,"productType":"SERVICE","pricingModel":"FIXED","salePrice":40}
            """)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(as(post(BASE+"/me/promotions"),OWNER,"""
            {"name":"Service offer","productId":%d,"currency":"%s","offering":"SERVICE",
             "startsAt":"2020-01-01T00:00:00Z","percentOff":10}
            """.formatted(id,fetch("/me",OWNER).get("currency").asText()))).andExpect(status().isOk());
        String path="/webmall/api/v1/customers/me/services/"+id+"/purchase";
        String body=json.writeValueAsString(java.util.Map.of("requestKey",java.util.UUID.randomUUID(),"price",40,
            "currency",fetch("/me",OWNER).get("currency").asText()));
        var customer=shopper();
        mvc.perform(as(post(path),customer,body.replace(":40",":30"))).andExpect(status().is4xxClientError());
        var order=mvc.perform(as(post(path),customer,body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(mvc.perform(as(post(path),customer,body)).andReturn().getResponse().getContentAsString()).isEqualTo(order);
        assertThat(jdbc.queryForObject("select subtotal from sales_order where id=?",Integer.class,Long.valueOf(order))).isEqualTo(36);
        assertThat(jdbc.queryForObject("select count(*) from order_line where order_id=? and stock_id is null",Integer.class,Long.valueOf(order))).isOne();
    }

    @Test void directServiceListingShowsTheSamePromotionTheOrderReceives() throws Exception {
        long company=companyId(OWNER);
        jdbc.update("update company set offers_services=true,storefront_published=true,directory_visible=true where id=?",company);
        jdbc.update("""
            insert into company_license(company_id,license_id,status)
            select ?,id,'ACTIVE' from license where code='SERVICES'
            and not exists(select 1 from company_license where company_id=? and license_id=license.id)
            """,company,company);
        var slug=fetch("/me",OWNER).get("storefrontSlug").asText();
        var currency=fetch("/me",OWNER).get("currency").asText();
        var id=json.readTree(mvc.perform(as(post(BASE+"/me/products"),OWNER,"""
            {"name":"Coaching","sku":"COACH-PROMO","online":true,"productType":"SERVICE","pricingModel":"FIXED","salePrice":40}
            """)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        String listing="/webmall/api/v1/marketplace/services?slug="+slug;
        var get=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(listing);
        var before=json.readTree(mvc.perform(get).andReturn().getResponse().getContentAsString()).get(0);
        assertThat(before.get("price").decimalValue()).isEqualByComparingTo("40");
        assertThat(before.get("offer").isNull()).isTrue();
        mvc.perform(as(post(BASE+"/me/promotions"),OWNER,"""
            {"name":"Service offer","productId":%d,"currency":"%s","offering":"SERVICE",
             "startsAt":"2020-01-01T00:00:00Z","percentOff":10}
            """.formatted(id,currency))).andExpect(status().isOk());
        var offer=json.readTree(mvc.perform(get).andReturn().getResponse().getContentAsString()).get(0).get("offer");
        assertThat(offer.get("price").decimalValue()).isEqualByComparingTo("36");
        assertThat(offer.get("saving").decimalValue()).isEqualByComparingTo("4");
        assertThat(offer.get("limited").asBoolean()).isFalse();
        String body=json.writeValueAsString(java.util.Map.of("requestKey",java.util.UUID.randomUUID(),"price",40,"currency",currency));
        var order=mvc.perform(as(post("/webmall/api/v1/customers/me/services/"+id+"/purchase"),shopper(),body))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(jdbc.queryForObject("select subtotal from sales_order where id=?",java.math.BigDecimal.class,Long.valueOf(order)))
            .isEqualByComparingTo(offer.get("price").decimalValue());
    }

    @Test void quoteServicesNeverCarryAPromotion() throws Exception {
        long company=companyId(OWNER);
        jdbc.update("update company set offers_services=true,storefront_published=true,directory_visible=true where id=?",company);
        jdbc.update("""
            insert into company_license(company_id,license_id,status)
            select ?,id,'ACTIVE' from license where code='SERVICES'
            and not exists(select 1 from company_license where company_id=? and license_id=license.id)
            """,company,company);
        var slug=fetch("/me",OWNER).get("storefrontSlug").asText();
        mvc.perform(as(post(BASE+"/me/products"),OWNER,"""
            {"name":"Audit","sku":"AUDIT-QUOTE","online":true,"productType":"SERVICE","pricingModel":"QUOTE"}
            """)).andExpect(status().isCreated());
        mvc.perform(as(post(BASE+"/me/promotions"),OWNER,"""
            {"name":"Everything","currency":"%s","offering":"SERVICE","startsAt":"2020-01-01T00:00:00Z","percentOff":10}
            """.formatted(fetch("/me",OWNER).get("currency").asText()))).andExpect(status().isOk());
        var listed=json.readTree(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
            .get("/webmall/api/v1/marketplace/services?slug="+slug)).andReturn().getResponse().getContentAsString()).get(0);
        assertThat(listed.get("directSale").asBoolean()).isFalse();
        assertThat(listed.get("offer").isNull()).isTrue();
    }

    @Test void eventListingShowsTheTierPromotionTheTicketOrderReceives() throws Exception {
        var company=companyId(OWNER);
        jdbc.update("update company set directory_visible=true,storefront_published=true where id=?",company);
        jdbc.update("insert into company_license(company_id,license_id,status) select ?,id,'ACTIVE' from license where code='EVENTS'",company);
        var currency=fetch("/me",OWNER).get("currency").asText();
        String events=BASE+"/me/events";
        var id=mvc.perform(as(post(events),OWNER,"""
            {"name":"Gala","category":"Music","description":"Live","venue":"Hall","zone":"UTC",
            "starts":"2099-01-01T10:00:00Z","ends":"2099-01-01T12:00:00Z","mode":"PAID","capacity":5,
            "tiers":[{"name":"General","price":20}]}
            """)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mvc.perform(as(post(events+"/"+id+"/publication?published=true"),OWNER,"{}")).andExpect(status().isOk());
        var get=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/webmall/api/v1/marketplace/events");
        var plain=json.readTree(mvc.perform(get).andReturn().getResponse().getContentAsString()).get(0);
        long tier=plain.at("/tiers/0/id").asLong();
        assertThat(plain.get("offers").isEmpty()).isTrue();
        mvc.perform(as(post(BASE+"/me/promotions"),OWNER,"""
            {"name":"Early bird","eventId":%s,"currency":"%s","offering":"EVENT",
             "startsAt":"2020-01-01T00:00:00Z","percentOff":25}
            """.formatted(id,currency))).andExpect(status().isOk());
        var offer=json.readTree(mvc.perform(get).andReturn().getResponse().getContentAsString()).at("/0/offers/"+tier);
        assertThat(offer.get("price").decimalValue()).isEqualByComparingTo("15");
        assertThat(offer.get("saving").decimalValue()).isEqualByComparingTo("5");
        mvc.perform(as(post("/webmall/api/v1/customers/me/events/"+id),shopper(),"{\"tier\":"+tier+"}")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select subtotal from sales_order where order_type='SERVICE' and company_id=? order by id desc limit 1",
            java.math.BigDecimal.class,company)).isEqualByComparingTo(offer.get("price").decimalValue());
    }

    @Test void invitationOnlyWorkshopDoesNotLeakThroughDiscovery() throws Exception {
        var company=companyId(OWNER);
        jdbc.update("update company set directory_visible=true,storefront_published=true where id=?",company);
        jdbc.update("insert into company_license(company_id,license_id,status) select ?,id,'ACTIVE' from license where code='EVENTS'",company);
        String events=BASE+"/me/events";
        var id=mvc.perform(as(post(events),OWNER,"""
            {"name":"Workshop","category":"Training","description":"Private","venue":"Online","zone":"UTC",
            "starts":"2099-01-01T10:00:00Z","ends":"2099-01-01T12:00:00Z","mode":"FREE","capacity":4,
            "restricted":true,"tiers":[]}
            """)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mvc.perform(as(post(events+"/"+id+"/publication?published=true"),OWNER,"{}")).andExpect(status().isOk());
        var event=fetch("/me/events",OWNER).get(0);
        String invite=event.get("privateKey").asText();
        String path="/webmall/api/v1/marketplace/events";
        assertThat(json.readTree(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path))
            .andReturn().getResponse().getContentAsString())).isEmpty();
        var publicEvents=json.readTree(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path+"?invite="+invite))
            .andReturn().getResponse().getContentAsString());
        assertThat(publicEvents).hasSize(1);
        assertThat(publicEvents.toString()).doesNotContain(invite);
        String register="/webmall/api/v1/customers/me/events/"+id;
        var buyer=shopper();
        long tier=event.at("/tiers/0/id").asLong();
        mvc.perform(as(post(register),buyer,json.writeValueAsString(java.util.Map.of("tier",tier)))).andExpect(status().is4xxClientError());
        mvc.perform(as(post(register),buyer,json.writeValueAsString(java.util.Map.of("tier",tier,"invite",invite)))).andExpect(status().isOk());
        jdbc.update("update company_license set status='SUSPENDED' where company_id=?",company);
        assertThat(json.readTree(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path+"?invite="+invite))
            .andReturn().getResponse().getContentAsString())).isEmpty();
    }

    @Test void editPublishedEventPreservesAdmissionAndRejectsStaleChanges() throws Exception {
        long company=companyId(OWNER);
        jdbc.update("update company set directory_visible=true,storefront_published=true where id=?",company);
        jdbc.update("insert into company_license(company_id,license_id,status) select ?,id,'ACTIVE' from license where code='EVENTS'",company);
        String events=BASE+"/me/events";
        String body="""
            {"name":"Workshop","category":"Training","description":"Live","venue":"Old hall","zone":"UTC",
            "starts":"2099-01-01T10:00:00Z","ends":"2099-01-01T12:00:00Z","mode":"FREE","capacity":4,"tiers":[]}
            """;
        var id=mvc.perform(as(post(events),OWNER,body)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        mvc.perform(as(post(events+"/"+id+"/publication?published=true"),OWNER,"{}")).andExpect(status().isOk());
        long tier=fetch("/me/events",OWNER).at("/0/tiers/0/id").asLong();
        mvc.perform(as(post("/webmall/api/v1/customers/me/events/"+id),shopper(),"{\"tier\":"+tier+"}")).andExpect(status().isOk());
        String edit=events+"/"+id+"?revision=";
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(edit+1),OWNER,
            body.replace("Old hall","New hall"))).andExpect(status().isOk());
        var event=fetch("/me/events",OWNER).get(0);
        assertThat(event.get("venue").asText()).isEqualTo("New hall");
        assertThat(event.get("published").asBoolean()).isTrue();
        assertThat(event.at("/tiers/0/id").asLong()).isEqualTo(tier);
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(edit+1),OWNER,body)).andExpect(status().isConflict());
        mvc.perform(as(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(edit+2),OWNER,
            body.replace("FREE","INFO"))).andExpect(status().isConflict());
    }

    @Test void paidAdmissionRequiresPaymentAndCannotBeReused() throws Exception {
        var company=companyId(OWNER);
        jdbc.update("update company set directory_visible=true,storefront_published=true where id=?",company);
        jdbc.update("insert into company_license(company_id,license_id,status) select ?,id,'ACTIVE' from license where code='EVENTS'",company);
        String events=BASE+"/me/events";
        var id=mvc.perform(as(post(events),OWNER,"""
            {"name":"Concert","category":"Music","description":"Live","venue":"Hall","zone":"UTC",
            "starts":"2099-01-01T10:00:00Z","ends":"2099-01-01T12:00:00Z","mode":"PAID","capacity":1,
            "tiers":[{"name":"General","price":20}]}
            """)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var get=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/webmall/api/v1/marketplace/events");
        mvc.perform(get).andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().json("[]"));
        mvc.perform(as(post(events+"/"+id+"/publication?published=true"),OWNER,"{}")).andExpect(status().isOk());
        var tier=json.readTree(mvc.perform(get).andReturn().getResponse().getContentAsString()).at("/0/tiers/0/id");
        var customer=shopper();
        String path="/webmall/api/v1/customers/me/";
        String body="{\"tier\":"+tier+"}";
        mvc.perform(as(post(path+"events/"+id),customer,body)).andExpect(status().isOk());
        mvc.perform(as(post(path+"events/"+id),shopper(),body)).andExpect(status().is4xxClientError());
        var tickets=org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path+"tickets");
        var pass=json.readTree(mvc.perform(as(tickets,customer,"")).andReturn().getResponse().getContentAsString()).get(0);
        assertThat(pass.get("status").asText()).isEqualTo("UNPAID");
        var order=pass.get("orderId").asLong();
        var total=jdbc.queryForObject("select total from sales_order where id=?",java.math.BigDecimal.class,order);
        mvc.perform(as(post(BASE+"/me/orders/"+order+"/payments"),OWNER,
            "{\"method\":\"CASH\",\"amount\":"+total+"}")).andExpect(status().isCreated());
        var token=json.readTree(mvc.perform(as(tickets,customer,"")).andReturn().getResponse().getContentAsString()).at("/0/credential");
        var scan="{\"credential\":"+token+"}";
        mvc.perform(as(post(events+"/"+id+"/check-in"),OWNER,scan)).andExpect(status().isOk());
        mvc.perform(as(post(events+"/"+id+"/check-in"),OWNER,scan)).andExpect(status().is4xxClientError());
    }

    @Test
    void presenceRequiresPublicationAndNeverReturnsPrivateContact() throws Exception {
        var company=companyId(OWNER);
        var slug=fetch("/me",OWNER).get("storefrontSlug").asText();
        var path="/webmall/api/v1/marketplace/sellers/"+slug;
        jdbc.update("""
                update company set sells_online=false,storefront_published=true,directory_visible=false,
                public_email='public@example.test' where id=?
                """,company);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path)).andExpect(status().isNotFound());
        jdbc.update("update company set directory_visible=true where id=?",company);
        var seller=json.readTree(mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(seller.get("shopping").asBoolean()).isFalse();
        assertThat(seller.get("publicEmail").asText()).isEqualTo("public@example.test");
        assertThat(seller.has("email")).isFalse();
        assertThat(seller.has("taxId")).isFalse();
        jdbc.update("update company_license set status='SUSPENDED' where company_id=?",company);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(path)).andExpect(status().isNotFound());
    }

    @Test
    void overlappingBlocksAreRejectedAndSuspensionIsImmediate() throws Exception {
        long company=companyId(OWNER);
        jdbc.update("insert into company_license(company_id,license_id,status) select ?,id,'ACTIVE' from license where code='SCHEDULING'",company);
        var base=BASE+"/me/";
        mvc.perform(as(post(base+"resources"),OWNER,"""
            {"name":"Studio","type":"ROOM","timezone":"America/Toronto","week":{"opens":"08:00","closes":"17:00","days":["MONDAY"]}}
            """)).andExpect(status().isOk());
        long resource=fetch("/me/resources",OWNER).get(0).get("id").asLong();
        var block="""
            {"slot":{"resourceId":%d,"start":"2099-05-01T13:00:00Z","end":"2099-05-01T14:00:00Z"},"type":"BLOCKED"}
            """.formatted(resource);
        mvc.perform(as(post(base+"calendar"),OWNER,block)).andExpect(status().isOk());
        mvc.perform(as(post(base+"calendar"),OWNER,block)).andExpect(status().is4xxClientError());
        assertThat(fetch("/me/calendar",OWNER)).hasSize(1);
        jdbc.update("update company_license set status='SUSPENDED' where company_id=?",company);
        mvc.perform(as(post(base+"calendar"),OWNER,block.replace("2099","2100"))).andExpect(status().is4xxClientError());
    }

    @Test
    void performanceAndMerchandiseShareOrderAndPayment() throws Exception {
        var company=companyId(OWNER);
        jdbc.update("update company set storefront_published=true,sells_online=true,offers_services=true where id=?",company);
        jdbc.update("""
            insert into company_license(company_id,license_id,status)
            select ?,id,'ACTIVE' from license where code in ('SERVICES','SCHEDULING')
            and not exists(select 1 from company_license where company_id=? and license_id=license.id)
            """,company,company);
        jdbc.update("update company_license set status='ACTIVE' where company_id=? and license_id=(select id from license where code='SERVICES')",company);
        var slug=fetch("/me",OWNER).get("storefrontSlug").asText();
        var customer=shopper();
        mvc.perform(as(post(BASE+"/me/resources"),OWNER,"""
            {"name":"Performer","type":"PERSON","timezone":"America/Toronto","week":{"opens":"08:00","closes":"17:00",
            "days":["MONDAY","TUESDAY","WEDNESDAY","THURSDAY","FRIDAY","SATURDAY","SUNDAY"]}}
            """)).andExpect(status().isOk());
        long resource=fetch("/me/resources",OWNER).get(0).get("id").asLong();
        long cd=pricedProduct(OWNER,"UNIT","20");
        stockIn(OWNER,defaultBranchId(OWNER),cd,"10","2");
        var id=mvc.perform(as(post(ORDERS+"/request"),customer,"""
            {"slug":"%s","description":"Concert with two CDs"}
            """.formatted(slug))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var path=BASE+"/me/orders/"+id;
        var proposal="""
            {"revision":0,"items":[{"variantId":0,"description":"Performance","quantity":1,"price":100},
            {"physical":true,"variantId":%d,"description":"CD","quantity":2,"price":20}],
            "slot":{"resourceId":%d,"start":"2099-05-01T14:00:00Z","end":"2099-05-01T15:00:00Z"},
            "deposit":30,"terms":"Main hall","validUntil":"2099-04-30T00:00:00Z"}
            """.formatted(cd,resource);
        mvc.perform(as(post(path+"/proposal"),OWNER,proposal)).andExpect(status().isOk());
        assertThat(fetch("/me/orders/"+id,OWNER).get("lines")).hasSize(2);
        assertThat(fetch("/me/calendar",OWNER).get(0).get("status").asText()).isEqualTo("HELD");
        mvc.perform(as(post(ORDERS+"/"+id+"/decision"),customer,"""
            {"revision":1,"accept":true}
            """)).andExpect(status().isOk());
        mvc.perform(as(post(path+"/advance?from=ACCEPTED"),OWNER,"{}")).andExpect(status().is4xxClientError());
        mvc.perform(as(post(path+"/payments"),OWNER,"""
            {"method":"CASH","amount":30}
            """)).andExpect(status().isCreated());
        assertThat(fetch("/me/calendar",OWNER).get(0).get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("select count(*) from order_line where order_id=? and stock_id is not null",Integer.class,Long.valueOf(id))).isOne();
    }

    @Test
    void requestReviseAcceptAndCompleteWithoutStock() throws Exception {
        var company = companyId(OWNER);
        jdbc.update("update company set offers_services=true,directory_visible=true,storefront_published=true,sells_online=false where id=?",company);
        jdbc.update("""
            insert into company_license(company_id,license_id,status)
            select ?,id,'ACTIVE' from license where code='SERVICES'
            and not exists(select 1 from company_license where company_id=? and license_id=license.id)
            """,company,company);
        var slug = fetch("/me",OWNER).get("storefrontSlug").asText();
        var customer = shopper();
        var item = json.readTree(mvc.perform(as(post(BASE+"/me/products"),OWNER,"""
                {"name":"Design","online":true,"sku":"CONSULT-TEST","productType":"SERVICE","pricingModel":"QUOTE"}
                """)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/webmall/api/v1/marketplace/services?slug="+slug))
            .andExpect(status().isOk()).andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[0].name").value("Design"));
        var id = mvc.perform(as(post(ORDERS+"/request"),customer,"""
                {"slug":"%s","serviceId":%d,"description":"Website design","requestKey":"11111111-1111-4111-8111-111111111111"}
                """.formatted(slug,item))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var replay = mvc.perform(as(post(ORDERS+"/request"),customer,"""
                {"slug":"%s","serviceId":%d,"description":"Website design","requestKey":"11111111-1111-4111-8111-111111111111"}
                """.formatted(slug,item))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(replay).isEqualTo(id);
        assertThat(jdbc.queryForObject("select requested_service_id from sales_order where id=?",Long.class,Long.valueOf(id))).isEqualTo(item);
        var path = BASE+"/me/orders/"+id;
        var quote = """
            {"revision":%d,"items":[{"variantId":%d,"description":"Website","quantity":1,"price":100}],
             "deposit":0,"terms":"Two pages","validUntil":"2099-01-01T00:00:00Z"}
            """;
        for (int i=0;i<2;i++)
            mvc.perform(as(post(path+"/proposal"),OWNER,quote.formatted(i,i==0 ? 0 : item))).andExpect(status().isOk());
        var decision = ORDERS+"/"+id+"/decision";
        var accept = """
            {"revision":%d,"accept":true}
            """;
        mvc.perform(as(post(decision),customer,accept.formatted(1))).andExpect(status().is4xxClientError());
        mvc.perform(as(post(decision),shopper(),accept.formatted(2))).andExpect(status().is4xxClientError());
        mvc.perform(as(post(decision),customer,accept.formatted(2))).andExpect(status().isOk());
        mvc.perform(as(post(path+"/proposal"),OWNER,quote.formatted(2,item))).andExpect(status().is4xxClientError());
        for (String from : java.util.List.of("ACCEPTED","CONFIRMED"))
            mvc.perform(as(post(path+"/advance?from="+from),OWNER,"{}")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select count(*) from order_line where order_id=? and stock_id is null",Integer.class,Long.valueOf(id))).isOne();
        String rating=ORDERS+"/"+id+"/rating";
        mvc.perform(as(post(rating),shopper(),"{\"stars\":5}")).andExpect(status().is4xxClientError());
        mvc.perform(as(post(rating),customer,"{\"stars\":4}")).andExpect(status().isOk());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/webmall/api/v1/marketplace/sellers/"+slug+"/ratings"))
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$[0].stars").value(4));
        assertThat(jdbc.queryForObject("select count(*) from order_activity where order_id=? and document_snapshot is not null",Integer.class,Long.valueOf(id))).isEqualTo(2);
    }
}
