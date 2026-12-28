package com.webmall.portal;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class ServiceOrderTests extends OrderTestSupport {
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
        jdbc.update("update company set sells_online=true,offers_services=true where id=?",company);
        jdbc.update("""
            insert into company_license(company_id,license_id,status)
            select ?,id,'ACTIVE' from license where code in ('SERVICES','SCHEDULING')
            and not exists(select 1 from company_license where company_id=? and license_id=license.id)
            """,company,company);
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
                {"name":"Design","sku":"CONSULT-TEST","productType":"SERVICE","pricingModel":"QUOTE"}
                """)).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asLong();
        var id = mvc.perform(as(post(ORDERS+"/request"),customer,"""
                {"slug":"%s","description":"Website design","requestKey":"11111111-1111-4111-8111-111111111111"}
                """.formatted(slug))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var replay = mvc.perform(as(post(ORDERS+"/request"),customer,"""
                {"slug":"%s","description":"Website design","requestKey":"11111111-1111-4111-8111-111111111111"}
                """.formatted(slug))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(replay).isEqualTo(id);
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
        assertThat(jdbc.queryForObject("select count(*) from order_activity where order_id=? and document_snapshot is not null",Integer.class,Long.valueOf(id))).isEqualTo(2);
    }
}
