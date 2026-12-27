package com.webmall.portal;

import com.webmall.identity.service.RecoveryMail;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.web.MockHttpSession;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@org.springframework.test.context.TestPropertySource(properties="webmall.orders.mail-start-ms=3600000")
class MarketplaceTests extends OrderTestSupport {
    private static final String SHOP = "/webmall/api/v1/marketplace";
    private static final String AUTH = "/webmall/api/v1/customers";
    @MockBean RecoveryMail mail;

    private String sellerKey(long product) throws Exception {
        var response = mvc.perform(get(SHOP + "/products/" + product)).andExpect(status().isOk()).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).get("slug").asText();
    }

    @org.springframework.beans.factory.annotation.Autowired com.webmall.sales.service.OrderWorkflow workflow;
    @org.springframework.beans.factory.annotation.Autowired com.webmall.sales.service.OrderJobs orderJobs;

    @Test
    void paidPickupSurvivesExpiryAndCanOnlyBeHandedOverOnce() throws Exception {
        long product = pricedProduct(OWNER,"UNIT","10");
        var store=mvc.perform(as(post(BASE+"/me/branches"),OWNER,
                "{\"code\":\"COLLECT\",\"name\":\"Counter\",\"type\":\"RETAIL_STORE\"}"))
                .andExpect(status().isCreated()).andReturn();
        long branch=json.readTree(store.getResponse().getContentAsString()).get("id").asLong();
        stockIn(OWNER,branch,product,"3","2");
        String user=shopper();
        String basket = """
            {"merchant":"%s","addressId":%d,"pickupBranch":%d,"lines":[{"productId":%d,"quantity":2}]}
            """.formatted(sellerKey(product),addressOf(user),branch,product);
        String path=AUTH+"/me/orders/";
        String seller=BASE+"/me/orders/";
        mvc.perform(post(path+"quote").header("X-Mock-User",user).contentType("application/json").content(basket))
                .andExpect(status().isConflict());
        mvc.perform(as(post(seller+"pickup/"+branch),OWNER,"{\"location\":\"Front desk\"}")).andExpect(status().isOk());
        var quote=json.readTree(mvc.perform(post(path+"quote").header("X-Mock-User",user)
                .contentType("application/json").content(basket)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String request = """
            {"basket":%s,"clientReference":"pickup-test","currency":"%s","total":%s}
            """.formatted(basket,quote.get("currency").asText(),quote.get("total").asText());
        var placed=mvc.perform(post(path+"confirm").header("X-Mock-User",user).contentType("application/json").content(request))
                .andExpect(status().isOk()).andExpect(jsonPath("$.progress.pickupLocation").value("Front desk")).andReturn();
        long id=json.readTree(placed.getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(as(post(seller+id+"/payments"),OWNER,"{\"method\":\"CASH\",\"amount\":10}")).andExpect(status().isCreated());
        workflow.reviewDeadline(id,companyId(OWNER));
        mvc.perform(post(path+id+"/cancel").header("X-Mock-User",user).contentType("application/json").content("{}"))
                .andExpect(status().isConflict());
        for(String step:java.util.List.of("ACCEPT","PREPARE","READY","COLLECT"))
            mvc.perform(as(post(seller+id+"/activity"),OWNER,"{\"action\":\""+step+"\"}")).andExpect(status().isOk());
        mvc.perform(as(post(seller+id+"/activity"),OWNER,"{\"action\":\"COLLECT\"}")).andExpect(status().isConflict());
        mvc.perform(get(path+id).header("X-Mock-User",user)).andExpect(jsonPath("$.progress.stage").value("PICKED_UP"));
        assertThat(onHand(OWNER,branch,product)).isEqualByComparingTo("1");
        mvc.perform(post(path+id+"/activity").header("X-Mock-User",user).contentType("application/json")
                .content("{\"action\":\"RETURN\",\"text\":\"Wrong size\"}")).andExpect(status().isOk());
        mvc.perform(as(post(seller+id+"/activity"),OWNER,"{\"action\":\"COMPLETE\"}")).andExpect(status().isConflict());
        mvc.perform(as(post(seller+id+"/activity"),OWNER,"{\"action\":\"RESOLVE\",\"text\":\"Exchanged at counter\"}"))
                .andExpect(status().isOk());
        orderJobs.deliver();
        verify(mail).orderActivity(anyString(),anyString(),eq("RETURN_REQUESTED"),eq(id),anyLong(),eq(true));
        verify(mail).orderActivity(eq(user),anyString(),eq("PICKED_UP"),eq(id),anyLong(),eq(false));
    }

    @Test
    void marketplaceWorkflowProtectsConversationsAndReleasesExpiredStock() throws Exception {
        long product = pricedProduct(OWNER,"UNIT","10");
        long branch = defaultBranchId(OWNER);
        stockIn(OWNER,branch,product,"3","2");
        String user = shopper();
        String basket = """
            {"merchant":"%s","addressId":%d,"lines":[{"productId":%d,"quantity":2}]}
            """.formatted(sellerKey(product),addressOf(user),product);
        String path = AUTH+"/me/orders/";
        var result = mvc.perform(post(path+"quote").header("X-Mock-User",user).contentType("application/json").content(basket))
                .andExpect(status().isOk()).andReturn();
        var quote=json.readTree(result.getResponse().getContentAsString());
        String request = """
            {"basket":%s,"clientReference":"workflow-test","currency":"%s","total":%s}
            """.formatted(basket,quote.get("currency").asText(),quote.get("total").asText());
        var placed=mvc.perform(post(path+"confirm").header("X-Mock-User",user).contentType("application/json").content(request))
                .andExpect(status().isOk()).andExpect(jsonPath("$.progress.stage").value("PENDING")).andReturn();
        long id=json.readTree(placed.getResponse().getContentAsString()).get("id").asLong();
        String endpoint=id+"/activity";
        mvc.perform(get(path+endpoint).header("X-Mock-User",shopper())).andExpect(status().isNotFound());
        mvc.perform(post(path+endpoint).header("X-Mock-User",user).contentType("application/json")
                .content("{\"action\":\"ACCEPT\"}")).andExpect(status().isConflict());
        for(String step:java.util.List.of("ACCEPT","PREPARE","READY"))
            mvc.perform(as(post(BASE+"/me/orders/"+endpoint),OWNER,"{\"action\":\""+step+"\"}")).andExpect(status().isOk());
        mvc.perform(get(path+endpoint).header("X-Mock-User",user)).andExpect(status().isOk())
                .andExpect(jsonPath("$[3].eventType").value("READY"));
        jdbc.update("update sales_order set reserved_until=? where id=?",java.sql.Timestamp.from(java.time.Instant.now().minusSeconds(30)),id);
        workflow.reviewDeadline(id,companyId(OWNER));
        workflow.reviewDeadline(id,companyId(OWNER));
        mvc.perform(get(path+id).header("X-Mock-User",user)).andExpect(jsonPath("$.progress.stage").value("EXPIRED"));
        assertThat(onHand(OWNER,branch,product)).isEqualByComparingTo("3");
    }

    @Test
    void catalogFollowsPostedLotsAndChannel() throws Exception {
        long id = pricedProduct(OWNER,"UNIT","14");
        String path = SHOP + "/products/" + id;
        mvc.perform(get(path)).andExpect(status().isNotFound());
        long branch = defaultBranchId(OWNER);
        draft(OWNER, branch, id, "99", "1");
        mvc.perform(get(path)).andExpect(status().isNotFound());
        stockIn(OWNER, branch, id, "10", "1");
        stockIn(OWNER, branch, id, "5", "2");
        mvc.perform(get(path)).andExpect(status().isOk()).andExpect(jsonPath("$.available").value(15))
                .andExpect(jsonPath("$.price").value(14)).andExpect(jsonPath("$.unitCost").doesNotExist())
                .andExpect(jsonPath("$.companyId").doesNotExist());
        mvc.perform(get(SHOP+"/filters")).andExpect(status().isOk());
        mvc.perform(get(SHOP+"/products?min=14&max=14&sort=low&size=1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(id));
        String buyer = shopper();
        order(buyer, orderBody(companyId(OWNER), addressOf(buyer), null, id, "14"), 201);
        mvc.perform(get(path)).andExpect(jsonPath("$.available").value(1));
        jdbc.update("update product set online=false where id=?", id);
        mvc.perform(get(path)).andExpect(status().isNotFound());
        jdbc.update("update product set online=true where id=?", id);
        order(buyer, orderBody(companyId(OWNER), addressOf(buyer), null, id, "1"), 201);
        mvc.perform(get(path)).andExpect(status().isNotFound());
    }

    @Test
    void sellOnlineWithoutCustomStorefront() throws Exception {
        long company = companyId(OWNER), branch = defaultBranchId(OWNER);
        jdbc.update("update company set storefront_published=false,tagline='Private draft' where id=?",company);
        String key = jdbc.queryForObject("select storefront_slug from company where id=?", String.class, company);
        mvc.perform(get(SHOP+"/sellers/~"+company)).andExpect(status().isNotFound());
        String seller = SHOP + "/sellers/" + key;
        try {
            mvc.perform(get(SHOP+"/sellers").param("q","Private draft"))
                    .andExpect(jsonPath("$.total").value(0));
            String sku = "LIVE" + System.nanoTime();
            String body = """
                    {"sku":"%s","name":"%s","unit":"UNIT","salePrice":10,"online":true,"inStore":true}
                    """.formatted(sku,sku);
            var created = mvc.perform(as(post(BASE+"/me/products"),OWNER,body)).andExpect(status().isCreated()).andReturn();
            long id = json.readTree(created.getResponse().getContentAsString()).get("id").asLong();
            String product = SHOP+"/products/"+id;
            String check = "/me/products/"+id+"/listing-blockers";
            assertThat(fetch(check,OWNER).toString()).contains("No posted reception");
            mvc.perform(get(BASE+check).header("X-Mock-User",SOLO)).andExpect(status().isNotFound());
            String search = SHOP+"/products?merchant="+key+"&q="+sku;
            long receipt = draft(OWNER,branch,id,"5","2").get("id").asLong();
            mvc.perform(get(product)).andExpect(status().isNotFound());
            mvc.perform(get(seller)).andExpect(status().isOk()).andExpect(jsonPath("$.email").doesNotExist())
                    .andExpect(jsonPath("$.tagline").doesNotExist()).andExpect(jsonPath("$.phone").doesNotExist());
            mvc.perform(get(SHOP+"/sellers")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].slug",org.hamcrest.Matchers.hasItem(key)));
            mvc.perform(as(post(BASE+"/me/receptions/"+receipt+"/post"),OWNER,"")).andExpect(status().isOk());
            mvc.perform(get(product)).andExpect(jsonPath("$.available").value(5)).andExpect(jsonPath("$.slug").value(key));
            assertThat(fetch(check,OWNER).size()).isZero();
            stockIn(OWNER,branch,id,"2","1");
            mvc.perform(get(search)).andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].available").value(7));
            String buyer=shopper();
            String basket = """
                    {"merchant":"%s","addressId":%d,"lines":[{"productId":%d,"quantity":7}]}
                    """.formatted(key,addressOf(buyer),id);
            mvc.perform(post(AUTH+"/me/orders/quote").header("X-Mock-User",buyer)
                    .contentType("application/json").content(basket)).andExpect(status().isOk());
            order(buyer,orderBody(company,addressOf(buyer),null,id,"7"),201);
            mvc.perform(get(product)).andExpect(status().isNotFound());
            mvc.perform(get(seller)).andExpect(status().isOk());
            assertThat(fetch(check,OWNER).toString()).contains("reserved or depleted");
            stockIn(OWNER,branch,id,"1","1");
            mvc.perform(get(product)).andExpect(jsonPath("$.available").value(1));
        } finally {
            jdbc.update("update company set storefront_published=true,storefront_slug=concat('shop-',id),tagline=null where id=?",company);
        }
    }

    @Test
    void privateListingCheckExplainsBlockedStockAndProductSettings() throws Exception {
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        stockIn(OWNER, branch, product, "4", "2");
        String check = "/me/products/" + product + "/listing-blockers";
        String listing = SHOP + "/products/" + product;
        long count = startCount(OWNER, branch).get("id").asLong();
        try {
            assertThat(fetch(check, OWNER).toString()).contains("open stock count");
            mvc.perform(get(listing)).andExpect(status().isNotFound());
        } finally {
            mvc.perform(as(post(BASE + "/me/stock-counts/" + count + "/cancel"), OWNER, ""));
        }
        mvc.perform(get(listing)).andExpect(jsonPath("$.available").value(4));
        jdbc.update("update product set online=false, sale_price=0 where id=?", product);
        assertThat(fetch(check, OWNER).toString()).contains("Sales Channels", "positive sale price");
        mvc.perform(get(listing)).andExpect(status().isNotFound());
    }

    @Test
    void relevanceRanksExactBeforePrefixAndDescriptionWithStablePagination() throws Exception {
        long branch = defaultBranchId(OWNER);
        String q = "RankProbe_" + System.nanoTime();
        for (String name : new String[]{q, q+" steel", "Travel pot", q.replace('_','X')}) {
            long id = pricedProduct(OWNER,"UNIT","11");
            jdbc.update("update product set name=?, description=? where id=?",name,
                    name.equals("Travel pot") ? "Alternative to " + q : "",id);
            stockIn(OWNER,branch,id,"2","1");
        }
        String url = SHOP+"/products?sort=relevance&size=2&q="+q;
        mvc.perform(get(url)).andExpect(jsonPath("$.items[0].name").value(q))
                .andExpect(jsonPath("$.items[1].name").value(q+" steel")).andExpect(jsonPath("$.more").value(true));
        mvc.perform(get(url+"&page=1")).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].name").value("Travel pot"));
    }

    private MockHttpSession call(String action, String payload, int code) throws Exception {
        var result = mvc.perform(post(AUTH+"/"+action).secure(true).contentType("application/json").content(payload))
                .andExpect(status().is(code)).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }

    @Test
    void verifiedSessionAndSingleUseRecovery() throws Exception {
        when(mail.customerEnabled()).thenReturn(true);
        String email = CustomerApiTests.uniqueEmail();
        String address = "{\"email\":\"" + email + "\"";
        String credentials = address + ",\"password\":\"green bicycle sunrise\"}";
        call("register", address + ",\"firstName\":\"Sam\",\"lastName\":\"Lee\",\"acceptTerms\":true,"
                + "\"password\":\"green bicycle sunrise\"}",202);
        var token = ArgumentCaptor.forClass(String.class);
        verify(mail, timeout(5000)).customerLink(eq(email), token.capture(), eq(true));
        String verify = "{\"token\":\"" + token.getValue() + "\",\"password\":\"green bicycle sunrise\"}";
        call("login",credentials,401);
        call("verify",verify,200);
        verify(mail).customerNotice(email,true);
        call("verify",verify,401);
        var session = call("login",credentials,200);
        mvc.perform(get(AUTH+"/me").secure(true).session(session)).andExpect(jsonPath("$.email").value(email));
        mvc.perform(get(BASE+"/me").secure(true).session(session)).andExpect(status().isUnauthorized());
        long item = pricedProduct(OWNER,"UNIT","15");
        stockIn(OWNER,defaultBranchId(OWNER),item,"2","1");
        for (String path : new String[]{SHOP+"/products/"+item, SHOP+"/sellers/"+sellerKey(item)}) {
            var guest=mvc.perform(get(path)).andExpect(status().isOk()).andReturn().getResponse();
            mvc.perform(get(path).secure(true).session(session)).andExpect(status().isOk())
                    .andExpect(content().json(guest.getContentAsString(),true));
        }
        call("forgot-password",address+"}",202);
        verify(mail,timeout(5000)).customerLink(eq(email),token.capture(),eq(false));
        String reset = "{\"token\":\"" + token.getValue() + "\",\"password\":\"another blue bicycle\"}";
        call("reset-password",reset,200);
        verify(mail).customerNotice(email,false);
        call("reset-password",reset,401);
        mvc.perform(get(AUTH+"/me").secure(true).session(session)).andExpect(status().isUnauthorized());
        assertThat(call("login",credentials.replace("green bicycle sunrise","another blue bicycle"),200)).isNotNull();
    }

    @Test
    void onlyAuthorizedMerchantsAndActiveProductsAcrossBranches() throws Exception {
        long id = pricedProduct(OWNER, "UNIT", "10");
        String path = SHOP + "/products/" + id;
        stockIn(OWNER, defaultBranchId(OWNER), id, "3", "1");
        stockIn(OWNER, newBranch(OWNER), id, "4", "2");
        mvc.perform(get(path)).andExpect(jsonPath("$.available").value(7));
        long company = companyId(OWNER);
        String seller = SHOP + "/sellers/" + sellerKey(id);
        try {
            jdbc.update("update company set status='SUSPENDED' where id=?", company);
            mvc.perform(get(path)).andExpect(status().isNotFound());
            mvc.perform(get(seller)).andExpect(status().isNotFound());
            jdbc.update("update company set status='ACTIVE', sells_online=false, sells_in_store=true where id=?", company);
            mvc.perform(get(path)).andExpect(status().isNotFound());
            mvc.perform(get(seller)).andExpect(status().isNotFound());
        } finally {
            jdbc.update("update company set status='ACTIVE', sells_online=true where id=?", company);
        }
        jdbc.update("update product set status='INACTIVE' where id=?", id);
        mvc.perform(get(path)).andExpect(status().isNotFound());
    }

    @Test
    void unavailableMailIsIdentifiedWithoutExposingConfiguration() throws Exception {
        when(mail.customerEnabled()).thenReturn(false);
        mvc.perform(post(AUTH+"/resend").secure(true).contentType("application/json")
                .content("{\"email\":\"customer@example.org\"}"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("EMAIL_UNAVAILABLE"));
    }

    @Test
    void duplicateSignupExpiryResendAndLogout() throws Exception {
        when(mail.customerEnabled()).thenReturn(true);
        String email = CustomerApiTests.uniqueEmail();
        String address = "{\"email\":\"" + email + "\"";
        String pass = ",\"password\":\"green bicycle sunrise\"}";
        String signup = address + ",\"firstName\":\"Sam\",\"lastName\":\"Lee\",\"acceptTerms\":true" + pass;
        call("register",signup.replace(email,"shopper@incomplete"),400);
        call("register",signup.replace("true","false"),400);
        call("register",signup,202);
        var token = ArgumentCaptor.forClass(String.class);
        verify(mail,timeout(5000)).customerLink(eq(email), token.capture(), eq(true));
        String first = "{\"token\":\"" + token.getValue() + "\"" + pass;
        call("register",signup,202);
        jdbc.update("update customer set verification_expires_at=current_timestamp where user_id=(select id from app_user where email=?)",email);
        call("verify",first,401);
        call("resend",address+"}",202);
        verify(mail,timeout(5000).times(2)).customerLink(eq(email),token.capture(),eq(true));
        call("verify",first,401);
        call("verify","{\"token\":\"" + token.getValue() + "\"" + pass,200);
        assertThat(jdbc.queryForObject("select count(*) from app_user where email=?",Integer.class,email)).isOne();
        var session = call("login",address+pass,200);
        var profile = mvc.perform(get(AUTH+"/me").secure(true).session(session)).andReturn().getResponse();
        long version = json.readTree(profile.getContentAsString()).get("version").asLong();
        mvc.perform(put(AUTH+"/me").secure(true).session(session).contentType("application/json")
                .content("{\"fullName\":\"Sam Green\",\"version\":"+version+"}")).andExpect(status().isOk());
        mvc.perform(get(AUTH+"/me").secure(true).session(session)).andExpect(jsonPath("$.fullName").value("Sam Green"));
        mvc.perform(post(AUTH+"/logout").secure(true).session(session)).andExpect(status().isOk());
        assertThat(session.isInvalid()).isTrue();
        call("forgot-password", address+"}",202);
        verify(mail,timeout(5000)).customerLink(eq(email),token.capture(),eq(false));
        jdbc.update("update app_user set reset_expires_at=current_timestamp where email=?",email);
        call("reset-password","{\"token\":\"" + token.getValue() + "\"" + pass,401);
    }

    @Test
    void allFourChannelCombinationsAreEnforcedOnBothSides() throws Exception {
        long branch = defaultBranchId(OWNER);
        String sku = "CHANNEL-" + System.nanoTime();
        String product = """
                {"sku":"%s","name":"Channel test","unit":"UNIT","salePrice":8,"online":false,"inStore":true}
                """.formatted(sku);
        String url = BASE + "/me/products";
        var result = mvc.perform(as(post(url), OWNER, product)).andExpect(status().isCreated()).andReturn();
        var saved = json.readTree(result.getResponse().getContentAsString());
        long id = saved.get("id").asLong();
        stockIn(OWNER,branch,id,"8","2");
        for (boolean online : new boolean[]{true,false}) {
            for (boolean inStore : new boolean[]{true,false}) {
                String update = """
                        {"sku":"%s","name":"Channel test","unit":"UNIT","salePrice":8,"online":%s,"inStore":%s,"version":%d}
                        """.formatted(sku,online,inStore,saved.get("version").asLong());
                result = mvc.perform(as(put(url+"/"+id), OWNER, update)).andExpect(status().isOk())
                        .andExpect(jsonPath("$.online").value(online)).andExpect(jsonPath("$.inStore").value(inStore)).andReturn();
                saved = json.readTree(result.getResponse().getContentAsString());
                mvc.perform(get(SHOP+"/products/"+id)).andExpect(status().is(online ? 200 : 404));
                String quote = """
                        {"branchId":%d,"lines":[{"productId":%d,"quantity":1}]}
                        """.formatted(branch,id);
                mvc.perform(as(post(BASE+"/me/orders/quote"), OWNER, quote)).andExpect(status().is(inStore ? 200 : 409));
            }
        }
    }

    @Test
    void matchingProductNamesStaySeparateAcrossMerchants() throws Exception {
        String other = "marketplace-owner@example.org";
        onboard("""
                {"legalName":"Example Shop Ltd","displayName":"Example Shop","merchantType":"ENTERPRISE",
                 "businessCategory":"RETAIL","email":"marketplace-shop@example.org","country":"CA",
                 "currency":"CAD","timezone":"America/Toronto","sellsOnline":true,"sellsInStore":true,
                 "offersServices":false,"ownerFullName":"Example Owner","ownerEmail":"marketplace-owner@example.org"}
                """);
        for (String owner : new String[]{OWNER, other}) {
            long product = pricedProduct(owner, "UNIT","11");
            jdbc.update("update product set name='Shared kettle' where id=?",product);
            stockIn(owner,defaultBranchId(owner),product,"3","2");
        }
        mvc.perform(get(SHOP + "/sellers").param("q", "Example Shop"))
                .andExpect(jsonPath("$.items[0].merchant").value("Example Shop"))
                .andExpect(jsonPath("$.items[0].slug").value("example-shop"))
                .andExpect(jsonPath("$.items[0].businessCategory").value("RETAIL"))
                .andExpect(jsonPath("$.cities").isArray()).andExpect(jsonPath("$.total").value(1));
        mvc.perform(get(SHOP + "/sellers").param("q","Example Shop").param("category","EVENTS"))
                .andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.items").isEmpty());
        jdbc.update("update company set storefront_published=true,storefront_slug='example-tea',slogan='Tea by the lake' where id=?",companyId(other));
        mvc.perform(get(SHOP+"/sellers").param("q","by the LAKE"))
                .andExpect(jsonPath("$.items[0].merchant").value("Example Shop"));
        jdbc.update("update company set storefront_published=false,slogan=null where id=?",companyId(other));
        String url = SHOP + "/products?q=kettle";
        mvc.perform(get(url)).andExpect(jsonPath("$.items.length()").value(2));
        mvc.perform(get(url+"&merchant=example-tea")).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].merchant").value("Example Shop"));
    }
    @Test
    void reviewDoesNotReserveAndConfirmationRechecksTotalsStockAndOwnership() throws Exception {
        long product = pricedProduct(OWNER,"UNIT","10");
        long branch = defaultBranchId(OWNER);
        stockIn(OWNER,branch,product,"3","2");
        String user = shopper();
        String basket = """
            {"merchant":"%s","addressId":%d,"lines":[{"productId":%d,"quantity":2}]}
            """.formatted(sellerKey(product),addressOf(user),product);
        String path = AUTH+"/me/orders/";
        mvc.perform(get(SHOP+"/items?ids="+product)).andExpect(jsonPath("$[0].available").value(3));
        mvc.perform(post(path+"quote").header("X-Mock-User",shopper()).contentType("application/json").content(basket))
                .andExpect(status().isNotFound());
        var result = mvc.perform(post(path+"quote").header("X-Mock-User",user).contentType("application/json").content(basket))
                .andExpect(status().isOk()).andReturn();
        var quote=json.readTree(result.getResponse().getContentAsString());
        String request = """
            {"basket":%s,"clientReference":"review-test","currency":"%s","total":%s}
            """.formatted(basket,quote.get("currency").asText(),quote.get("total").asText());
        mvc.perform(post(path+"confirm").header("X-Mock-User",user).contentType("application/json")
                .content(request.replace("\"total\":","\"total\":9"))).andExpect(status().isConflict());
        assertThat(onHand(OWNER,branch,product)).isEqualByComparingTo("3");
        for(int i=0;i<2;i++) {
            mvc.perform(post(path+"confirm").header("X-Mock-User",user).contentType("application/json").content(request))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PLACED"));
        }
        assertThat(onHand(OWNER,branch,product)).isEqualByComparingTo("1");
        mvc.perform(post(path+"confirm").header("X-Mock-User",user).contentType("application/json")
                .content(request.replace("review-test","new-order"))).andExpect(status().isConflict());
    }

    @org.springframework.beans.factory.annotation.Autowired
    com.webmall.sales.service.SellerOrderMail sellerMail;

    @Test
    void groupedCheckoutRollsBackTogetherAndOnlyQueuesNewOrders() throws Exception {
        String other = "group-owner@example.org";
        onboard("""
                {"legalName":"Group Test Ltd","displayName":"Group Shop","merchantType":"ENTERPRISE",
                 "businessCategory":"RETAIL","email":"group-shop@example.org","country":"CA",
                 "currency":"CAD","timezone":"America/Toronto","sellsOnline":true,"sellsInStore":true,
                 "offersServices":false,"ownerFullName":"Group Owner","ownerEmail":"group-owner@example.org"}
                """);
        String user = shopper();
        long address = addressOf(user);
        var batch = json.createObjectNode();
        var orders = batch.putArray("orders");
        for (String owner : new String[]{OWNER, other}) {
            long product = pricedProduct(owner, "UNIT","11");
            stockIn(owner, defaultBranchId(owner), product, "3","2");
            var entry = orders.addObject().put("clientReference","split-"+product);
            var basket = entry.putObject("basket").put("merchant",sellerKey(product)).put("addressId",address);
            basket.putArray("lines").addObject().put("productId",product).put("quantity",2);
            var quote = mvc.perform(post(ORDERS+"/quote").header("X-Mock-User",user)
                    .contentType("application/json").content(basket.toString()))
                    .andExpect(status().isOk()).andReturn().getResponse();
            var result = json.readTree(quote.getContentAsString());
            entry.put("currency",result.path("currency").asText()).put("total",result.path("total").decimalValue());
        }
        var correct = batch.toString();
        ((com.fasterxml.jackson.databind.node.ObjectNode)orders.get(1)).put("total",0);
        mvc.perform(post(ORDERS+"/confirm-group").header("X-Mock-User",user)
                .contentType("application/json").content(batch.toString())).andExpect(status().isConflict());
        String count = "select count(*) from seller_order_mail m join sales_order o on m.order_id=o.id where o.client_reference like 'split-%'";
        assertThat(jdbc.queryForObject(count,Integer.class)).isZero();
        for(int i=0;i<2;i++)
            mvc.perform(post(ORDERS+"/confirm-group").header("X-Mock-User",user)
                    .contentType("application/json").content(correct)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(2));
        assertThat(jdbc.queryForObject(count,Integer.class)).isEqualTo(2);
        doThrow(new IllegalStateException()).doNothing().when(mail)
                .orderPlaced(eq("group-shop@example.org"),anyString(),anyString(),anyLong());
        sellerMail.deliver();
        assertThat(jdbc.queryForObject(count,Integer.class)).isOne();
        jdbc.update("update seller_order_mail set due_at=current_timestamp where attempts=1");
        sellerMail.deliver();
        verify(mail,times(2)).orderPlaced(eq("group-shop@example.org"),anyString(),startsWith("CAD "),anyLong());
        assertThat(jdbc.queryForObject(count,Integer.class)).isZero();
    }
}
