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

// Other cached Spring contexts run their own mail workers against the default H2 database.
// Keep these manually driven queues private while allowing explicit PostgreSQL test runs.
@org.springframework.test.context.TestPropertySource(properties = {
        "webmall.orders.mail-start-ms=3600000",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:h2:mem:marketplace;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1}"
})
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
        for (String text : java.util.List.of("Hello", "Can I change delivery?")) {
            mvc.perform(post(path+endpoint).header("X-Mock-User",user).contentType("application/json")
                    .content(json.writeValueAsBytes(java.util.Map.of("action","MESSAGE","text",text))))
                    .andExpect(status().isOk());
        }
        String inbox="/me/orders/pending-replies";
        var pending=fetch(inbox+"?branchId="+branch,OWNER);
        assertThat(pending.size()).isEqualTo(1);
        assertThat(fetch(inbox,SOLO).size()).isZero();
        assertThat(pending.get(0).has("detail")).isFalse();
        assertThat(pending.get(0).get("orderId").asLong()).isEqualTo(id);
        assertThat(fetch("/me/orders/"+endpoint,OWNER).get(5).get("detail").asText()).isEqualTo("Can I change delivery?");
        orderJobs.deliver();
        String companyEmail = jdbc.queryForObject("select email from company where id=?",String.class,companyId(OWNER));
        verify(mail,times(2)).orderActivity(eq(companyEmail),anyString(),eq("CUSTOMER_MESSAGE"),eq(id),anyLong(),eq(true));
        mvc.perform(as(post(BASE+"/me/orders/"+endpoint),OWNER,"{\"action\":\"MESSAGE\",\"text\":\"Yes\"}"))
                .andExpect(status().isOk());
        assertThat(fetch(inbox,OWNER).size()).isZero();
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
        var baseline = fetch("/me/dashboard", OWNER).at("/store/published").asInt();
        draft(OWNER, branch, id, "99", "1");
        mvc.perform(get(path)).andExpect(status().isNotFound());
        stockIn(OWNER, branch, id, "10", "1");
        stockIn(OWNER, branch, id, "5", "2");
        assertThat(fetch("/me/dashboard", OWNER).at("/store/published").asInt()).isEqualTo(baseline+1);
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
        assertThat(fetch("/me/dashboard", OWNER).at("/store/published").asInt()).isEqualTo(baseline);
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
        // Put only the failed notice safely before the database clock, independent of timestamp rounding.
        int rescheduled = jdbc.update("""
                update seller_order_mail set due_at=? where attempts=1 and order_id in
                (select id from sales_order where customer_id=(select customer_id from customer_address where id=?)
                 and client_reference=?)
                """, java.time.OffsetDateTime.parse("2000-01-01T00:00:00Z"), address,
                orders.get(1).path("clientReference").asText());
        assertThat(rescheduled).isOne();
        sellerMail.deliver();
        verify(mail,times(2)).orderPlaced(eq("group-shop@example.org"),anyString(),startsWith("CAD "),anyLong());
        assertThat(jdbc.queryForObject(count,Integer.class)).isZero();
    }

    @Test
    void guestPurchasesBeforeVerificationAndTrackingIsScoped() throws Exception {
        long product=pricedProduct(OWNER,"UNIT","10");
        stockIn(OWNER,defaultBranchId(OWNER),product,"3","2");
        String email=CustomerApiTests.uniqueEmail();
        String contact="""
            {"firstName":"Sam","lastName":"Lee","email":"%s","addressLine1":"1 Main",
             "city":"Toronto","postalCode":"M5H","country":"CA","consent":true}
            """.formatted(email);
        String basket="""
            {"merchant":"%s","addressId":0,"lines":[{"productId":%d,"quantity":1}]}
            """.formatted(sellerKey(product),product);
        String data="{\"contact\":"+contact+",\"basket\":"+basket+"}";
        var result=mvc.perform(post(AUTH+"/guest/quote").secure(true).contentType("application/json").content(data))
                .andExpect(status().isOk()).andReturn();
        var q=json.readTree(result.getResponse().getContentAsString());
        String purchase="""
            {"key":"%s","contact":%s,"orders":[{"basket":%s,"clientReference":"test","currency":"%s","total":%s}]}
            """.formatted(java.util.UUID.randomUUID(),contact,basket,q.path("currency").asText(),q.path("total"));
        call("guest/confirm",purchase,200);
        call("guest/confirm",purchase,200);
        var tracking=ArgumentCaptor.forClass(String.class);
        var activation=ArgumentCaptor.forClass(String.class);
        verify(mail,timeout(3000)).purchaseLink(eq(email),tracking.capture(),activation.capture());
        String proof="{\"token\":\""+tracking.getValue()+"\"}";
        call("guest/track",proof,200);
        String signup="""
            {"firstName":"Sam","lastName":"Lee","password":"green bicycle sunrise","token":"%s","acceptTerms":true}
            """.formatted(activation.getValue());
        call("guest/activate",signup,200);
        call("guest/activate",signup,409);
        call("guest/track",proof,409);
    }

    @Test
    void authorizedPromotionIsAppliedOnceAcrossRetries() throws Exception {
        String code="TEST-"+java.util.UUID.randomUUID().toString().toUpperCase();
        long product=pricedProduct(OWNER,"UNIT","10");
        stockIn(OWNER,defaultBranchId(OWNER),product,"3","2");
        String user=shopper();
        String basket="""
            {"merchant":"%s","addressId":%d,"lines":[{"productId":%d,"quantity":1}]}
            """.formatted(sellerKey(product),addressOf(user),product);
        String path=AUTH+"/me/orders/";
        var q=json.readTree(mvc.perform(as(post(path+"quote"),user,basket)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        String rule="""
            {"id":"%s","kind":"PROMOTION","title":"Test","code":"%s","approvedBy":"test","amount":2,
             "minimum":0,"currency":"%s","effectiveFrom":"2025-01-01T00:00:00Z","maxUses":1}
            """.formatted(code,code,q.path("currency").asText());
        mvc.perform(post(BASE+"/reward-rules").secure(true).contentType("application/json").content(rule))
                .andExpect(status().isUnauthorized());
        for(int i=0;i<2;i++) mvc.perform(post(BASE+"/reward-rules").secure(true)
                .header("Authorization","Bearer integration-fixture-for-tests-only").contentType("application/json").content(rule))
                .andExpect(status().isOk());
        String request="""
            {"orders":[{"basket":%s,"clientReference":"promo","currency":"%s","total":%s}],
             "codes":["%s"],"approved":{"%s":2}}
            """.formatted(basket,q.path("currency").asText(),q.path("total"),code,code);
        for(int i=0;i<2;i++) mvc.perform(as(post(path+"promotions"),user,request))
                .andExpect(status().isOk()).andExpect(jsonPath("$.placed[0].total").value(q.path("total").asDouble()-2));
        mvc.perform(as(post(path+"promotions"),user,request.replace("promo","second"))).andExpect(status().isConflict());
    }

    @Test
    void counterRegistrationCompletesSaleBeforeActivationAndRewardsOnce() throws Exception {
        long branch=newBranch(OWNER);
        long product=pricedProduct(OWNER,"UNIT","5");
        stockIn(OWNER,branch,product,"10","2");
        var user=jdbc.queryForObject("select id from app_user where email=?",Long.class,OWNER);
        long before=jdbc.queryForObject("select reward_points_balance from app_user where id=?",Long.class,user);
        for(String kind:new String[]{"WELCOME","REFERRAL_REWARD","POINTS_CONVERSION"}) {
            String rule="""
                {"id":"%s","kind":"%s","title":"Test","approvedBy":"test","amount":2,"points":10,
                "minimum":0,"currency":"CAD","effectiveFrom":"2025-02-01T00:00:00Z","maxUses":1}
                """.formatted(kind,kind);
            mvc.perform(post(BASE+"/reward-rules").secure(true)
                    .header("Authorization","Bearer integration-fixture-for-tests-only").contentType("application/json").content(rule))
                    .andExpect(status().isOk());
        }
        String email=CustomerApiTests.uniqueEmail();
        String sale="""
            {"branchId":%d,"key":"invite","method":"CASH","amount":%s,"currency":"CAD",
            "buyer":{"email":"%s","name":"Sam Lee","consent":%s},"lines":[{"productId":%d,"quantity":2}]}
            """;
        var amount=json.readTree(mvc.perform(as(post(BASE+"/me/orders/quote"),OWNER,
                "{\"branchId\":"+branch+",\"lines\":[{\"productId\":"+product+",\"quantity\":2}]}"))
                .andReturn().getResponse().getContentAsString()).path("total");
        String url=BASE+"/me/orders/checkout";
        mvc.perform(as(post(url),OWNER,sale.formatted(branch,amount,email,false,product))).andExpect(status().isConflict());
        for(int i=0;i<2;i++) mvc.perform(as(post(url),OWNER,sale.formatted(branch,amount,email,true,product))).andExpect(status().isOk());
        assertThat(onHand(OWNER,branch,product)).isEqualByComparingTo("8");
        var activation=ArgumentCaptor.forClass(String.class);
        verify(mail,timeout(3000)).purchaseLink(eq(email),isNull(),activation.capture());
        assertThat(jdbc.queryForObject("select count(*) from app_user where email=?",Integer.class,email)).isZero();
        call("guest/activate","""
            {"firstName":"Sam","lastName":"Lee","password":"green bicycle sunrise","token":"%s","acceptTerms":true}
            """.formatted(activation.getValue()),200);
        assertThat(jdbc.queryForObject("select reward_points_balance from app_user where id=?",Long.class,user)).isEqualTo(before+10);
        var key=java.util.UUID.randomUUID();
        rewards.convert(user,"CAD",key);
        rewards.convert(user,"CAD",key);
        assertThat(rewards.wallet(user).balance()).isEqualTo(before);
        assertThat(jdbc.queryForObject("select count(*) from reward_coupon where source=?",Integer.class,key.toString())).isOne();
    }
    @org.springframework.beans.factory.annotation.Autowired com.webmall.rewards.Rewards rewards;

    @Test
    @org.springframework.transaction.annotation.Transactional
    void fifoPromotions() throws Exception {
        long product=pricedProduct(OWNER,"UNIT","1200");
        long branch=defaultBranchId(OWNER);
        stockIn(OWNER,branch,product,"1","1000");
        stockIn(OWNER,branch,product,"2","900");
        String path=BASE+"/me/promotions";
        var targets=json.readTree(mvc.perform(get(path+"/targets").header("X-Mock-User",OWNER)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        long lot=0;
        for(var target:targets) if(target.get("productId").asLong()==product && target.get("cost").asInt()==900)
            lot=target.get("stockId").asLong();
        assertThat(lot).isPositive();
        var currency=fetch("/me",OWNER).get("currency").asText();
        String payload="""
            {"name":"Lot offer","productId":%d,"stockId":%d,"currency":"%s",
             "startsAt":"2020-01-01T00:00:00Z","percentOff":15,"combinable":true}
            """.formatted(product,lot,currency);
        mvc.perform(as(post(path),OWNER,payload)).andExpect(status().isOk());
        mvc.perform(get(path).header("X-Mock-User",OWNER)).andExpect(status().isOk());
        var user=shopper();
        String basket="""
            {"merchant":"%s","addressId":%d,"lines":[{"productId":%d,"quantity":3}]}
            """.formatted(sellerKey(product),addressOf(user),product);
        var quote=json.readTree(mvc.perform(as(post(AUTH+"/me/orders/quote"),user,basket))
            .andExpect(status().isOk()).andExpect(jsonPath("$.subtotal").value(3240))
            .andReturn().getResponse().getContentAsString());
        long actor=jdbc.queryForObject("select created_by from reward where stock_id=?",Long.class,lot);
        campaigns.create(null,actor,new com.webmall.rewards.RewardService.Create("Marketplace",null,null,null,
                currency,java.math.BigDecimal.TEN,java.time.Instant.EPOCH,null,true,1,"PHYSICAL",null));
        var offer=campaigns.report(null).rewards().get(0);
        org.assertj.core.api.Assertions.assertThatThrownBy(()->campaigns.enable(-1L,actor,offer.id(),false))
                .isInstanceOf(com.webmall.shared.exception.BusinessRuleException.class);
        jdbc.update("update customer set verified_at=current_timestamp where user_id=(select id from app_user where email=?)",user);
        var adjustment=new com.webmall.rewards.Rewards.Adjustment(java.util.UUID.randomUUID(),user,35,"Customer service");
        var balance=rewards.adjust(actor,adjustment);
        assertThat(rewards.adjust(actor,adjustment)).isEqualTo(balance);
        assertThat(balance.balance()).isGreaterThanOrEqualTo(35);
        var gift=new com.webmall.rewards.Rewards.Grant(java.util.UUID.randomUUID(),user,"GIFT",currency,
                java.math.BigDecimal.valueOf(200),"Service recovery");
        rewards.grant(actor,gift);
        rewards.grant(actor,gift);
        long buyer=jdbc.queryForObject("select id from app_user where email=?",Long.class,user);
        var credits=rewards.wallet(buyer).credits();
        assertThat(credits).hasSize(1);
        String code=credits.get(0).code();
        assertThat(rewards.price(buyer,java.util.List.of(code),currency,java.math.BigDecimal.TEN,"ONLINE").get(code))
                .isEqualByComparingTo("10");
        var original=quote.get("total").decimalValue();
        quote=json.readTree(mvc.perform(as(post(AUTH+"/me/orders/quote"),user,basket))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(original.subtract(quote.get("total").decimalValue())).isEqualByComparingTo("324");
        String confirm="""
            {"basket":%s,"clientReference":"stock-offer","currency":"%s","total":%s}
            """.formatted(basket,currency,quote.get("total"));
        rewards.publish(new com.webmall.rewards.Rewards.Rule("test-checkout-points","POINTS_CONVERSION",currency,
            java.time.Instant.now().minusSeconds(30),null,10,java.math.BigDecimal.ONE,java.math.BigDecimal.ZERO,
            null,false,true,1,"Checkout points",null,"operator","ONLINE"));
        var split=rewards.price(buyer,java.util.List.of("@POINTS-10",code),currency,java.math.BigDecimal.TEN,"ONLINE");
        assertThat(split.get(code)).isEqualByComparingTo("9");
        var payment="""
            {"orders":[%s],"codes":["@POINTS-10","%s"],"approved":{"@POINTS-10":1,"%s":200}}
            """.formatted(confirm,code,code);
        for(int i=0;i<2;i++) mvc.perform(as(post(AUTH+"/me/orders/promotions"),user,payment))
            .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select sum(amount) from reward_transaction t join order_line l on l.id=t.line_id where l.stock_id=? and t.funding='MERCHANT'",Integer.class,lot)).isEqualTo(360);
        long order=jdbc.queryForObject("select distinct order_id from reward_transaction where funding='MERCHANT' and reward_id in (select id from reward where stock_id=?)",Long.class,lot);
        assertThat(jdbc.queryForObject("select platform_funding from reward_settlement where order_id=?",Integer.class,order)).isEqualTo(525);
        assertThat(rewards.wallet(buyer).balance()).isEqualTo(balance.balance()-10);
        assertThat(rewards.wallet(buyer).credits().get(0).balance()).isEqualByComparingTo("0");
        assertThat(jdbc.queryForObject("select voucher_credit from reward_reconciliation where order_id=?",Integer.class,order)).isEqualTo(200);
        assertThat(jdbc.queryForObject("select points_credit from reward_reconciliation where order_id=?",Integer.class,order)).isOne();
        rewards.release(order);
        rewards.release(order);
        assertThat(rewards.wallet(buyer).credits().get(0).balance()).isEqualByComparingTo("200");
        assertThat(rewards.wallet(buyer).balance()).isEqualTo(balance.balance());
        assertThat(jdbc.queryForObject("select count(*) from reward_transaction where order_id=? and kind='REVERSAL'",Integer.class,order)).isEqualTo(3);
    }
    @org.springframework.beans.factory.annotation.Autowired com.webmall.rewards.RewardService campaigns;

    @jakarta.persistence.PersistenceContext jakarta.persistence.EntityManager rewardEntityManager;

    @Test
    @org.springframework.transaction.annotation.Transactional
    void voucherAndCashRefundOnExclusivePromotion() throws Exception {
        long product=pricedProduct(OWNER,"UNIT","100");
        stockIn(OWNER,defaultBranchId(OWNER),product,"3","2");
        String user=shopper();
        long buyer=jdbc.queryForObject("select id from app_user where email=?",Long.class,user);
        long actor=jdbc.queryForObject("select id from app_user where email=?",Long.class,OWNER);
        jdbc.update("update customer set verified_at=current_timestamp where user_id=?",buyer);
        String currency=fetch("/me",OWNER).get("currency").asText();
        rewards.grant(actor,new com.webmall.rewards.Rewards.Grant(java.util.UUID.randomUUID(),user,"REFUND",
                currency,java.math.BigDecimal.TEN,"Credit"));
        String voucher=rewards.wallet(buyer).credits().get(0).code();
        campaigns.create(companyId(OWNER),actor,new com.webmall.rewards.RewardService.Create("Exclusive",
                null,product,null,currency,java.math.BigDecimal.TEN,java.time.Instant.EPOCH,null,false,1,"PHYSICAL",null));
        String basket="""
            {"merchant":"%s","addressId":%d,"lines":[{"productId":%d,"quantity":1}]}
            """.formatted(sellerKey(product),addressOf(user),product);
        String path=AUTH+"/me/orders/";
        var quote=json.readTree(mvc.perform(as(post(path+"quote"),user,basket))
            .andExpect(status().isOk()).andExpect(jsonPath("$.allowsCoupons").value(false))
            .andReturn().getResponse().getContentAsString());
        String checkout="""
            {"orders":[{"basket":%s,"clientReference":"mixed","currency":"%s","total":%s}],
             "codes":["%s"],"approved":{"%s":10}}
            """.formatted(basket,currency,quote.get("total"),voucher,voucher);
        var order=json.readTree(mvc.perform(as(post(path+"promotions"),user,checkout))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/placed/0");
        long id=order.get("id").asLong();
        var payment=json.readTree(mvc.perform(as(post(BASE+"/me/orders/"+id+"/payments"),OWNER,
            "{\"method\":\"CASH\",\"amount\":"+order.get("total")+"}")).andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString());
        rewardEntityManager.flush();
        rewardEntityManager.clear();
        jdbc.update("update sales_order set stage='COMPLETED' where id=?",id);
        long line=jdbc.queryForObject("select id from order_line where order_id=?",Long.class,id);
        String refund="""
            {"key":"half","lineId":%d,"amount":%s,"reason":"Half returned"}
            """.formatted(line,order.get("total").decimalValue().divide(java.math.BigDecimal.valueOf(2)));
        for(int i=0;i<2;i++) mvc.perform(as(post(BASE+"/me/payments/"+payment.get("id")+"/refunds"),OWNER,refund))
            .andExpect(status().isOk());
        assertThat(rewards.wallet(buyer).credits().get(0).balance()).isEqualByComparingTo("5");
    }
}
