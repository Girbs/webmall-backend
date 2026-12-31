package com.webmall.portal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Prospects without an account: one invitation, mailbox verification, single use and expiry. */
class PropertyInvitationTests extends RecommendationTestSupport {

    @Test
    void prospectGetsOneInvitationAndClaimsAfterVerifyingTheMailbox() throws Exception {
        long first = publishedHouse(OWNER), second = publishedHouse(OWNER);
        String email = CustomerApiTests.uniqueEmail();
        assertThat(recommend(OWNER, body(email, first))).isEqualTo(202);
        assertThat(recommend(OWNER, body(email, second))).isEqualTo(202);
        String token = inviteToken(email);
        assertThat(jdbc.queryForObject("select count(*) from property_invitation where email=?", Integer.class, email)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from customer c join app_user u on u.id=c.user_id where u.email=?", Integer.class, email)).isZero();
        assertThat(jdbc.queryForObject("select token_hash from property_invitation where email=?", String.class, email)).doesNotContain(token);

        register(email);
        assertThat(claim(email, token)).isEqualTo(409);
        verified(email);
        String stranger = shopper();
        verified(stranger);
        assertThat(claim(stranger, token)).isEqualTo(409);
        assertThat(claim(email, "wrong-" + token)).isEqualTo(409);
        assertThat(claim(email, token)).isEqualTo(200);
        assertThat(mine("/recommendations", email)).hasSize(2);
        assertThat(claim(email, token)).isEqualTo(409);
        assertThat(mine("/recommendations", stranger)).isEmpty();
    }

    @Test
    void expiredInvitationIsRejected() throws Exception {
        long id = publishedHouse(OWNER);
        String email = CustomerApiTests.uniqueEmail();
        recommend(OWNER, body(email, id));
        String token = inviteToken(email);
        jdbc.update("update property_invitation set expires_at=current_timestamp - interval '1' minute where email=?", email);
        register(email);
        verified(email);
        assertThat(claim(email, token)).isEqualTo(409);
        assertThat(mine("/recommendations", email)).isEmpty();
    }

    @Test
    void recommendationsCreatedBeforeSignUpAppearOnceAnExistingAccountIsRecommendedAgain() throws Exception {
        long first = publishedHouse(OWNER), second = publishedHouse(OWNER);
        String email = CustomerApiTests.uniqueEmail();
        recommend(OWNER, body(email, first));
        register(email);
        verified(email);
        assertThat(mine("/recommendations", email)).isEmpty();
        recommend(OWNER, body(email, second));
        assertThat(mine("/recommendations", email)).hasSize(2);
    }
}
