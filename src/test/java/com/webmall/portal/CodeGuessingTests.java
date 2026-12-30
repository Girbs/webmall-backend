package com.webmall.portal;

import com.webmall.identity.service.RecoveryMail;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Guessing coupon codes through the signed-in review call is limited per account (audit F-06). */
@TestPropertySource(properties = {
        "webmall.orders.mail-start-ms=3600000",
        "spring.datasource.url=${SPRING_DATASOURCE_URL:jdbc:h2:mem:codeguessing;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1}"
})
class CodeGuessingTests extends OrderTestSupport {
    private static final String AUTH = "/webmall/api/v1/customers";
    @MockBean RecoveryMail mail;

    private String review(String user, String basket, String currency, Object total, String code) throws Exception {
        String body = """
                {"orders":[{"basket":%s,"clientReference":"guess","currency":"%s","total":%s}],"codes":["%s"]}
                """.formatted(basket, currency, total, code);
        return Integer.toString(mvc.perform(as(post(AUTH + "/me/orders/promotions"), user, body))
                .andReturn().getResponse().getStatus());
    }

    @Test
    void aShopperCannotTryCodesWithoutLimitAndOtherShoppersAreNotAffected() throws Exception {
        long product = pricedProduct(OWNER, "UNIT", "100");
        stockIn(OWNER, defaultBranchId(OWNER), product, "5", "2");
        String currency = fetch("/me", OWNER).get("currency").asText();
        String seller = json.readTree(mvc.perform(get("/webmall/api/v1/marketplace/products/" + product))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("slug").asText();
        String guesser = shopper();
        String bystander = shopper();
        String basket = """
                {"merchant":"%s","addressId":%d,"lines":[{"productId":%d,"quantity":1}]}
                """.formatted(seller, addressOf(guesser), product);
        var quote = json.readTree(mvc.perform(as(post(AUTH + "/me/orders/quote"), guesser, basket))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        int allowed = 0;
        for (int attempt = 0; attempt < 80; attempt++)
            if (!review(guesser, basket, currency, quote.get("total"), "GUESS-" + attempt).equals("429")) allowed++;
        assertThat(allowed).as("a normal review session is not refused").isGreaterThanOrEqualTo(10);
        assertThat(allowed).as("guesses allowed before the account is refused").isLessThan(80);

        String bystanderBasket = basket.replace(Long.toString(addressOf(guesser)), Long.toString(addressOf(bystander)));
        assertThat(review(bystander, bystanderBasket, currency, quote.get("total"), "GUESS-1")).isNotEqualTo("429");
    }

    private int guestReview(String contact, String basket, String currency, Object total, String code) throws Exception {
        String body = """
                {"contact":%s,"checkout":{"orders":[{"basket":%s,"clientReference":"guess","currency":"%s","total":%s}],
                 "codes":["%s"]},"key":"%s"}
                """.formatted(contact, basket, currency, total, code, java.util.UUID.randomUUID());
        return mvc.perform(post(AUTH + "/guest/promotions").secure(true).contentType("application/json").content(body))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void aGuestCannotTryCodesWithoutLimitFromOneSource() throws Exception {
        long product = pricedProduct(OWNER, "UNIT", "100");
        stockIn(OWNER, defaultBranchId(OWNER), product, "5", "2");
        String currency = fetch("/me", OWNER).get("currency").asText();
        String seller = json.readTree(mvc.perform(get("/webmall/api/v1/marketplace/products/" + product))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("slug").asText();
        String contact = """
                {"firstName":"Gus","lastName":"Guest","email":"%s","addressLine1":"1 Main","city":"Toronto",
                 "postalCode":"M5H","country":"CA","consent":true}
                """.formatted(CustomerApiTests.uniqueEmail());
        String basket = """
                {"merchant":"%s","addressId":0,"lines":[{"productId":%d,"quantity":1}]}
                """.formatted(seller, product);
        var quote = json.readTree(mvc.perform(post(AUTH + "/guest/quote").secure(true).contentType("application/json")
                .content("{\"contact\":" + contact + ",\"basket\":" + basket + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

        int allowed = 0;
        for (int attempt = 0; attempt < 60; attempt++)
            if (guestReview(contact, basket, currency, quote.get("total"), "GUESS-" + attempt) != 429) allowed++;
        assertThat(allowed).as("a normal review session is not refused").isGreaterThanOrEqualTo(10);
        assertThat(allowed).as("guesses allowed before the source is refused").isLessThan(60);
    }
}
