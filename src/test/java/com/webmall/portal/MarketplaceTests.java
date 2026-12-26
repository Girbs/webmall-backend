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

class MarketplaceTests extends OrderTestSupport {
    private static final String SHOP = "/webmall/api/v1/marketplace";
    private static final String AUTH = "/webmall/api/v1/customers";
    @MockBean RecoveryMail mail;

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
    void onlyPublishedMerchantsAndActiveProductsAcrossBranches() throws Exception {
        long id = pricedProduct(OWNER, "UNIT", "10");
        String path = SHOP + "/products/" + id;
        stockIn(OWNER, defaultBranchId(OWNER), id, "3", "1");
        stockIn(OWNER, newBranch(OWNER), id, "4", "2");
        mvc.perform(get(path)).andExpect(jsonPath("$.available").value(7));
        long company = companyId(OWNER);
        try {
            jdbc.update("update company set status='SUSPENDED' where id=?", company);
            mvc.perform(get(path)).andExpect(status().isNotFound());
            jdbc.update("update company set status='ACTIVE', storefront_published=false where id=?", company);
            mvc.perform(get(path)).andExpect(status().isNotFound());
        } finally {
            jdbc.update("update company set status='ACTIVE', storefront_published=true where id=?", company);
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
        jdbc.update("update company set storefront_slug=concat('shop-',id),storefront_published=true where id=?",companyId(OWNER));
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
        String url = SHOP + "/products?q=kettle";
        mvc.perform(get(url)).andExpect(jsonPath("$.items.length()").value(2));
        mvc.perform(get(url+"&merchant=shop-"+companyId(other))).andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].merchant").value("Example Shop"));
    }
    @Test
    void reviewDoesNotReserveAndConfirmationRechecksTotalsStockAndOwnership() throws Exception {
        long product = pricedProduct(OWNER,"UNIT","10");
        long branch = defaultBranchId(OWNER);
        stockIn(OWNER,branch,product,"3","2");
        String user = shopper();
        String basket = """
            {"merchant":"shop-%d","addressId":%d,"lines":[{"productId":%d,"quantity":2}]}
            """.formatted(companyId(OWNER),addressOf(user),product);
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
}
