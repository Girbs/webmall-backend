\
\\\\\\\\\\\ackage com.webmall.portal;

import com.webmall.identity.service.RecoveryMail;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A company's own team cannot buy from its own store (F-03). Such orders could earn Webmall-funded campaigns, points and
 * referral rewards on sales the company controls end to end. Runs on H2, or on PostgreSQL when SPRING_DATASOURCE_URL is set.
 */
@TestPropertySource(properties = {
        "webmall.orders.mail-start-ms=3600000",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:h2:mem:selfpurchase;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1}"
})
class SelfPurchaseTests extends OrderTestSupport {
    private static final String AUTH = "/webmall/api/v1/customers";
    private static final String REFUSAL = "company you work for";
    @MockBean RecoveryMail mail;

    private String sellerKey(long product) throws Exception {
        var found = mvc.perform(get("/webmall/api/v1/marketplace/products/" + product)).andExpect(status().isOk()).andReturn();
        return json.readTree(found.getResponse().getContentAsString()).get("slug").asText();
    }

    /** A registered shopper whose account is also an active team member of the company. */
    private String teamMember(long company) throws Exception {
        String email = shopper();
        jdbc.update("""
                insert into company_user (user_id, company_id, permission_set_id, status, created_at, updated_at, version)
                select u.id, ?, ps.id, 'ACTIVE', current_timestamp, current_timestamp, 0
                from app_user u, permission_set ps where u.email = ? and ps.name = 'MERCHANT_STAFF'""", company, email);
        return email;
    }

    private String refusal(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString()).path("detail").asText();
    }

    private int ordersOf(String email) {
        return jdbc.queryForObject("""
                select count(*) from sales_order o join customer c on c.id = o.customer_id
                left join app_user u on u.id = c.user_id where u.email = ? or c.contact_email = ?""",
                Integer.class, email, email);
    }

    @Test
    void aTeamMemberCannotQuoteOrPlaceAnOrderWithTheirOwnCompany() throws Exception {
        long company = companyId(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "100");
        stockIn(OWNER, defaultBranchId(OWNER), product, "5", "2");
        String member = teamMember(company);
        String basket = """
                {"merchant":"%s","addressId":%d,"lines":[{"productId":%d,"quantity":1}]}
                """.formatted(sellerKey(product), addressOf(member), product);

        var quote = mvc.perform(as(post(AUTH + "/me/orders/quote"), member, basket)).andExpect(status().isConflict()).andReturn();
        assertThat(refusal(quote)).contains(REFUSAL);
        var placed = mvc.perform(as(post(AUTH + "/me/orders"), member, orderBody(company, addressOf(member), "own-store", product, "1")))
                .andExpect(status().isConflict()).andReturn();
        assertThat(refusal(placed)).contains(REFUSAL);
        assertThat(ordersOf(member)).isZero();

        // Anyone else may still buy from the same store.
        String other = shopper();
        order(other, orderBody(company, addressOf(other), null, product, "1"), 201);
    }

    @Test
    void aTeamMemberCannotCheckOutAsAGuestWithTheirOwnEmail() throws Exception {
        long company = companyId(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "10");
        stockIn(OWNER, defaultBranchId(OWNER), product, "3", "2");
        String member = teamMember(company);
        String contact = """
                {"firstName":"Sam","lastName":"Lee","email":"%s","addressLine1":"1 Main",
                 "city":"Toronto","postalCode":"M5H","country":"CA","consent":true}
                """.formatted(member);
        String basket = """
                {"merchant":"%s","addressId":0,"lines":[{"productId":%d,"quantity":1}]}
                """.formatted(sellerKey(product), product);
        var refused = mvc.perform(post(AUTH + "/guest/quote").secure(true).contentType("application/json")
                .content("{\"contact\":" + contact + ",\"basket\":" + basket + "}")).andExpect(status().isConflict()).andReturn();
        assertThat(refusal(refused)).contains(REFUSAL);

        // Even without a quote, the confirmation itself is refused and leaves no order or guest profile behind.
        String purchase = """
                {"key":"%s","contact":%s,"orders":[{"basket":%s,"clientReference":"own-store","currency":"CAD","total":10}]}
                """.formatted(java.util.UUID.randomUUID(), contact, basket);
        var confirmed = mvc.perform(post(AUTH + "/guest/confirm").secure(true).contentType("application/json").content(purchase))
                .andExpect(status().isConflict()).andReturn();
        assertThat(refusal(confirmed)).contains(REFUSAL);
        assertThat(ordersOf(member)).isZero();
    }

    @Test
    void aTeamMemberCannotBuyAFixedPriceServiceFromTheirOwnCompany() throws Exception {
        long company = companyId(OWNER);
        jdbc.update("update company set offers_services=true,storefront_published=true,directory_visible=true where id=?", company);
        jdbc.update("""
                insert into company_license(company_id,license_id,status)
                select ?,id,'ACTIVE' from license where code='SERVICES'
                and not exists(select 1 from company_license where company_id=? and license_id=license.id)
                """, company, company);
        String currency = fetch("/me", OWNER).get("currency").asText();
        long service = json.readTree(mvc.perform(as(post(BASE + "/me/products"), OWNER, """
                {"name":"Own training","sku":"OWN-%d","online":true,"productType":"SERVICE","pricingModel":"FIXED","salePrice":40}
                """.formatted(System.nanoTime()))).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString())
                .get("id").asLong();
        String path = AUTH + "/me/services/" + service + "/purchase";
        String body = json.writeValueAsString(java.util.Map.of("requestKey", java.util.UUID.randomUUID(), "price", 40, "currency", currency));
        String member = teamMember(company);

        var refused = mvc.perform(as(post(path), member, body)).andExpect(status().isConflict()).andReturn();
        assertThat(refusal(refused)).contains(REFUSAL);
        assertThat(ordersOf(member)).isZero();
        mvc.perform(as(post(path), shopper(), body)).andExpect(status().isOk());
    }

    @Test
    void aTeamMemberCannotRegisterThemselvesAsTheBuyerAtTheCounter() throws Exception {
        long branch = newBranch(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "5");
        stockIn(OWNER, branch, product, "10", "2");
        String sale = """
                {"branchId":%d,"key":"%s","method":"CASH","amount":%s,"currency":"CAD",
                 "buyer":{"email":"%s","name":"Sam Lee","consent":true},"lines":[{"productId":%d,"quantity":2}]}
                """;
        var total = json.readTree(mvc.perform(as(post(BASE + "/me/orders/quote"), OWNER,
                "{\"branchId\":" + branch + ",\"lines\":[{\"productId\":" + product + ",\"quantity\":2}]}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).path("total");
        String url = BASE + "/me/orders/checkout";

        var refused = mvc.perform(as(post(url), OWNER, sale.formatted(branch, "own-sale", total, OWNER, product)))
                .andExpect(status().isConflict()).andReturn();
        assertThat(refusal(refused)).contains(REFUSAL);
        assertThat(ordersOf(OWNER)).isZero();
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("10");

        // A walk-in with another address is still served, and the sale is recorded.
        mvc.perform(as(post(url), OWNER, sale.formatted(branch, "walk-in", total, CustomerApiTests.uniqueEmail(), product)))
                .andExpect(status().isOk());
        assertThat(onHand(OWNER, branch, product)).isEqualByComparingTo("8");
    }

    @Test
    void anAccountThatIsOnlyACustomerOfTheCompanyMayStillBuy() throws Exception {
        long company = companyId(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "20");
        stockIn(OWNER, defaultBranchId(OWNER), product, "3", "2");
        String buyer = shopper();
        jdbc.update("""
                insert into company_user (user_id, company_id, permission_set_id, status, created_at, updated_at, version)
                select u.id, ?, ps.id, 'ACTIVE', current_timestamp, current_timestamp, 0
                from app_user u, permission_set ps where u.email = ? and ps.name = 'STANDARD_CUSTOMER'""", company, buyer);
        order(buyer, orderBody(company, addressOf(buyer), null, product, "1"), 201);
    }

    @Test
    void aFormerTeamMemberMayBuyOnceTheirMembershipIsInactive() throws Exception {
        long company = companyId(OWNER);
        long product = pricedProduct(OWNER, "UNIT", "20");
        stockIn(OWNER, defaultBranchId(OWNER), product, "3", "2");
        String member = teamMember(company);
        jdbc.update("""
                update company_user set status = 'INACTIVE' where company_id = ?
                and user_id = (select id from app_user where email = ?)""", company, member);
        order(member, orderBody(company, addressOf(member), null, product, "1"), 201);
    }
}
