package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import com.webmall.identity.service.RecoveryMail;
import com.webmall.realestate.PropertyRecommendations;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.mock.mockito.MockBean;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Helpers for the recommendation tests: a broker request, verified customers and the emailed invitation token. */
abstract class RecommendationTestSupport extends PropertyTestSupport {
    static final String RECOMMEND = BASE + "/me/property-recommendations";
    static final String ME = CustomerApiTests.CUSTOMERS + "/me/properties";
    @MockBean RecoveryMail mail;

    protected String body(String email, long... ids) {
        var list = new StringBuilder();
        for (long id : ids) list.append(list.length() == 0 ? "" : ",").append(id);
        return "{\"propertyIds\":[" + list + "],\"email\":\"" + email + "\",\"message\":\"Three bedrooms, as discussed.\"}";
    }

    protected int recommend(String user, String body) throws Exception {
        return mvc.perform(as(post(RECOMMEND), user, body)).andReturn().getResponse().getStatus();
    }

    /** Marks the customer's email as verified, as the activation link would. */
    protected void verified(String email) {
        jdbc.update("update customer set verified_at=current_timestamp where user_id=(select id from app_user where lower(email)=lower(?))", email);
    }

    /** A prospect who registers later with the invited address (not yet verified). */
    protected void register(String email) throws Exception {
        mvc.perform(post(CustomerApiTests.CUSTOMERS).contentType("application/json")
                .content("{\"email\":\"" + email + "\",\"fullName\":\"New Buyer\"}")).andExpect(status().isCreated());
    }

    protected JsonNode mine(String path, String user) throws Exception {
        return json.readTree(mvc.perform(get(ME + path).header("X-Mock-User", user)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    protected String inviteToken(String email) {
        var token = ArgumentCaptor.forClass(String.class);
        verify(mail, timeout(5000)).propertyRecommendation(eq(email), anyString(), any(), any(), anyList(), token.capture(), eq(true), anyLong());
        return token.getValue();
    }

    protected int claim(String user, String token) throws Exception {
        return mvc.perform(post(PropertyRecommendations.CLAIM).header("X-Mock-User", user)
                .contentType("application/json").content("{\"token\":\"" + token + "\"}")).andReturn().getResponse().getStatus();
    }
}
