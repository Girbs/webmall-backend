package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.webmall.realestate.PropertyRecommendations;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Recommendations to an existing customer and the rules that guard who may send them. */
class PropertyRecommendationTests extends RecommendationTestSupport {

    @Test
    void existingCustomerReceivesRecommendationsSeparatelyFromFavorites() throws Exception {
        long first = publishedHouse(OWNER), second = publishedHouse(OWNER);
        String user = shopper();
        verified(user);
        assertThat(recommend(OWNER, body(user, first, second))).isEqualTo(202);
        assertThat(recommend(OWNER, body(user, first, second))).isEqualTo(202);
        JsonNode recommended = mine("/recommendations", user);
        assertThat(recommended).hasSize(2);
        assertThat(recommended.get(0).get("company").asText()).isNotBlank();
        assertThat(recommended.get(0).get("message").asText()).contains("Three bedrooms");
        assertThat(mine("/favorites", user)).isEmpty();
        mvc.perform(put(ME + "/favorites/" + first).header("X-Mock-User", user)).andExpect(status().isOk());
        mvc.perform(delete(ME + "/recommendations/" + recommended.get(0).get("id").asLong()).header("X-Mock-User", user))
                .andExpect(status().isNoContent());
        assertThat(mine("/recommendations", user)).hasSize(1);
        assertThat(mine("/favorites", user)).hasSize(1);
        verify(mail, timeout(5000).times(1)).propertyRecommendation(eq(user), anyString(), any(), any(), anyList(), isNull(), eq(false), anyLong());
        assertThat(jdbc.queryForObject("select count(*) from property_invitation where email=?", Integer.class, user)).isZero();
    }

    @Test
    void brokersCannotRecommendForeignUnpublishedOrUnlicensedListings() throws Exception {
        long mine = publishedHouse(OWNER);
        long draft = createProperty(OWNER, house(uniqueReference(), ""));
        licenseRealEstate(SOLO);
        String email = CustomerApiTests.uniqueEmail();
        assertThat(recommend(SOLO, body(email, mine))).isEqualTo(409);
        assertThat(recommend(OWNER, body(email, draft))).isEqualTo(409);
        assertThat(recommend(STAFF, body(email, mine))).isEqualTo(403);
        assertThat(recommend(OWNER, body("not-an-email", mine))).isEqualTo(400);
        assertThat(recommend(OWNER, "{\"propertyIds\":[],\"email\":\"" + email + "\"}")).isEqualTo(400);
        assertThat(jdbc.queryForObject("select count(*) from property_recommendation where recipient_email=?", Integer.class, email)).isZero();
    }

    @Test
    void dailyRecipientLimitStopsBulkMailing() throws Exception {
        long id = publishedHouse(OWNER);
        long owner = jdbc.queryForObject("select id from app_user where email=?", Long.class, OWNER);
        long company = companyId(OWNER);
        String marker = "bulk" + System.nanoTime();
        try {
            for (int i = 0; i < PropertyRecommendations.PER_SENDER_RECIPIENTS; i++)
                jdbc.update("insert into property_recommendation(product_id,company_id,sender_user_id,recipient_email) values (?,?,?,?)",
                        id, company, owner, marker + "-" + i + "@limit.test");
            assertThat(recommend(OWNER, body(CustomerApiTests.uniqueEmail(), id))).isEqualTo(409);
        } finally {
            // The tests share one database: leave the broker's daily allowance as it was found.
            jdbc.update("delete from property_recommendation where recipient_email like ?", marker + "-%");
        }
    }
}
