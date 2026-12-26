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

@org.springframework.test.context.TestPropertySource(properties={"webmall.orders.mail-start-ms=3600000","WEBMALL_COMMUNITY_MEDIA=${java.io.tmpdir}/wm-test-${random.uuid}"})
class CommunityTests extends OrderTestSupport {
    private static final String SHOP = "/webmall/api/v1/marketplace";
    private static final String AUTH = "/webmall/api/v1/customers";
    @MockBean RecoveryMail mail;
    private MockHttpSession call(String action, String payload, int code) throws Exception {
        var result = mvc.perform(post(AUTH+"/"+action).secure(true).contentType("application/json").content(payload))
                .andExpect(status().is(code)).andReturn();
        return (MockHttpSession) result.getRequest().getSession(false);
    }
    private static final String ROOT="/webmall/api/v1/community/";
    private MockHttpSession join(String handle) throws Exception {
        return join(handle,CustomerApiTests.uniqueEmail());
    }
    private MockHttpSession join(String handle,String email) throws Exception {
        when(mail.customerEnabled()).thenReturn(true);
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
        send(session,"profile","{\"handle\":\""+handle+"\",\"label\":\"Sam\",\"headline\":\"\",\"city\":\"\",\"interests\":\"\",\"bio\":\"\",\"career\":\"\"}",200);
        return session;
    }

    private void send(MockHttpSession session,String path,String body,int expected) throws Exception {
        mvc.perform(post(ROOT+path).secure(true).session(session).contentType("application/json").content(body))
                .andExpect(status().is(expected));
    }

    @Test
    void audienceAndMessages() throws Exception {
        var a=join("alpha");
        var b=join("bravo");
        send(a,"posts","{\"body\":\"Hello\",\"kind\":\"post\",\"audience\":\"connections\"}",200);
        long id=jdbc.queryForObject("select id from social_post where author='alpha'",Long.class);
        String path="posts/"+id;
        mvc.perform(get(ROOT+"posts?author=alpha")).andExpect(status().isOk()).andExpect(jsonPath("$.posts").isEmpty());
        send(b,path+"/comments","{\"body\":\"test\"}",404);
        send(b,"messages/alpha","{\"body\":\"test\"}",404);
        send(b,"relationship","{\"target\":\"alpha\",\"kind\":\"request\",\"enable\":true}",200);
        send(a,"relationship","{\"target\":\"bravo\",\"kind\":\"connect\",\"enable\":true}",200);
        mvc.perform(get(ROOT+"people?list=connect").secure(true).session(b)).andExpect(jsonPath("$[0].handle").value("alpha"));
        send(b,path+"/comments","{\"body\":\"test\"}",200);
        send(b,path+"/mark","{\"kind\":\"like\",\"enable\":true}",200);
        mvc.perform(get(ROOT+"summary").secure(true).session(a)).andExpect(jsonPath("$.likes").value(1));
        send(b,path+"/delete","{}",404);
        send(b,"messages/alpha","{\"body\":\"test\"}",200);
        mvc.perform(get(ROOT+"messages/bravo").secure(true).session(a)).andExpect(jsonPath("$[0].body").value("test"));
        mvc.perform(get(ROOT+"notifications").secure(true).session(a)).andExpect(jsonPath("$[0].kind").value("message"));
        mvc.perform(get(ROOT+"posts?view=personal").secure(true).session(b)).andExpect(jsonPath("$.posts[0].likes").value(1));
        send(a,"posts","{\"body\":\"Just you\",\"kind\":\"post\",\"audience\":\"selected\",\"recipients\":[\"bravo\"]}",200);
        mvc.perform(get(ROOT+"posts?author=alpha").secure(true).session(b)).andExpect(jsonPath("$.posts[0].body").value("Just you"));
        mvc.perform(get(ROOT+"posts?author=alpha")).andExpect(jsonPath("$.posts").isEmpty());
        send(a,"relationship","{\"target\":\"bravo\",\"kind\":\"block\",\"enable\":true}",200);
        send(b,"messages/alpha","{\"body\":\"test\"}",404);
        mvc.perform(get(ROOT+"notifications").secure(true).session(a)).andExpect(jsonPath("$").isEmpty());
        send(a,path+"/delete","{}",200);
    }

    @Test
    void groupVisibilityAndCommerce() throws Exception {
        var a=join("charlie");
        mvc.perform(post(ROOT+"posts").secure(true).contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        send(a,"groups","{\"title\":\"Local\",\"rules\":\"Welcome\",\"closed\":true}",200);
        String circle=jdbc.queryForObject("select id from social_circle where creator='charlie'",String.class);
        long product=pricedProduct(OWNER,"UNIT","12");
        String draft="{\"kind\":\"post\",\"audience\":\"public\",\"body\":\"New\",\"circle\":\""+circle+"\",\"productId\":"+product+"}";
        send(a,"posts",draft,404);
        stockIn(OWNER,defaultBranchId(OWNER),product,"2","1");
        send(a,"posts",draft,200);
        mvc.perform(get(ROOT+"posts?circle="+circle)).andExpect(jsonPath("$.posts").isEmpty());
        mvc.perform(get(ROOT+"posts?circle="+circle).session(a).secure(true)).andExpect(jsonPath("$.products[0].price").value(12));
        jdbc.update("update product set online=false where id=?",product);
        mvc.perform(get(ROOT+"posts?circle="+circle).session(a).secure(true)).andExpect(jsonPath("$.products").isEmpty());
    }
    @Test
    void storyAndMediaRespectAudienceAndExpiry() throws Exception {
        var session=join("diana");
        String draft="{\"kind\":\"story\",\"audience\":\"self\",\"body\":\"My story\",\"images\":[\"";
        send(session,"posts",draft+"abcd\"]}",400);
        assertThat(jdbc.queryForObject("select count(*) from social_post where author='diana'",Integer.class)).isZero();
        var bytes=new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(20,20,1),"png",bytes);
        send(session,"posts",draft+java.util.Base64.getEncoder().encodeToString(bytes.toByteArray())+"\"]}",200);
        long id=jdbc.queryForObject("select id from social_post where author='diana'",Long.class);
        String url=ROOT+"posts/"+id+"/photos/0";
        mvc.perform(get(url)).andExpect(status().isNotFound());
        mvc.perform(get(url).session(session).secure(true)).andExpect(status().isOk()).andExpect(content().contentType("image/jpeg"));
        jdbc.update("update social_post set expires=current_timestamp where id=?",id);
        mvc.perform(get(url).session(session).secure(true)).andExpect(status().isNotFound());
        send(session,"posts/"+id+"/delete","{}",200);
    }

    @Test
    void privacyAndModeration() throws Exception {
        var session=join("david");
        mvc.perform(get(ROOT+"me?business=true").secure(true).session(session)).andExpect(status().isForbidden());
        mvc.perform(post(ROOT+"posts").secure(true).session(session).header("Sec-Fetch-Site","cross-site")
            .contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/webmall/api/v1/platform/community/reports").secure(true).session(session)).andExpect(status().isUnauthorized());
        send(session,"posts","{\"kind\":\"post\",\"body\":\"Hello @david\",\"audience\":\"public\"}",200);
        long id=jdbc.queryForObject("select id from social_post where author='david'",Long.class);
        String path="posts/"+id;
        send(session,path+"/edit","{\"body\":\"Changed\",\"audience\":\"self\"}",200);
        mvc.perform(get(ROOT+"posts?id="+id)).andExpect(jsonPath("$.posts").isEmpty());
        send(session,path+"/delete","{}",200);
    }
    @Test
    void privateGroupApprovalAndClosure() throws Exception {
        var owner=join("groupowner");
        var guest=join("visitor");
        send(owner,"groups","{\"title\":\"Friends\",\"rules\":\"Welcome\",\"closed\":true}",200);
        String id=jdbc.queryForObject("select id from social_circle where creator='groupowner'",String.class);
        String group="groups/"+id;
        send(owner,"posts","{\"kind\":\"poll\",\"body\":\"Ready?\",\"audience\":\"public\",\"circle\":\""+id+"\"}",200);
        String request="{\"target\":\"visitor\",\"enable\":true}";
        send(guest,group,request,200);
        mvc.perform(get(ROOT+"posts?circle="+id).secure(true).session(guest)).andExpect(jsonPath("$.posts").isEmpty());
        send(guest,group+"/chat","{\"body\":\"Private\"}",404);
        send(owner,group,request,200);
        send(guest,group+"/chat","{\"body\":\"Private\"}",200);
        mvc.perform(get(ROOT+group+"/chat").secure(true).session(owner)).andExpect(jsonPath("$[0].body").value("Private"));
        mvc.perform(get(ROOT+"posts?circle="+id).secure(true).session(guest)).andExpect(jsonPath("$.posts[0].kind").value("poll"));
        send(guest,"preferences","{\"enabled\":true}",200);
        mvc.perform(get(ROOT+"preferences").secure(true).session(guest)).andExpect(jsonPath("$.enabled").value(true));
        mvc.perform(get(ROOT+"export").secure(true).session(guest)).andExpect(jsonPath("$.posts").isEmpty());
        send(guest,"close","{\"handle\":\"groupowner\"}",400);
        send(guest,"close","{\"handle\":\"visitor\"}",200);
        mvc.perform(get(ROOT+"me").secure(true).session(guest)).andExpect(jsonPath("$.handle").value(""));
        mvc.perform(get(ROOT+"people?handle=visitor")).andExpect(jsonPath("$").isEmpty());
    }
    @Test
    void publishingAsBusinessRequiresOwnerAndUsesRealCompany() throws Exception {
        onboard("""
            {"legalName":"Community Ltd","displayName":"Community Shop","merchantType":"ENTERPRISE","businessCategory":"RETAIL",
             "email":"social@partner.test","country":"CA","currency":"CAD","timezone":"America/Toronto",
             "sellsOnline":true,"ownerFullName":"Pat Partner","ownerEmail":"social@partner.test"}""");
        var session=(MockHttpSession)mvc.perform(post(BASE+"/login").secure(true).contentType("application/json")
                .content("""
                {"email":"social@partner.test","password":"test only passphrase for onboarding"}"""))
                .andExpect(status().isNoContent()).andReturn().getRequest().getSession(false);
        var fan=join("storefan");
        String slug="~"+jdbc.queryForObject("select id from company where display_name='Community Shop'",Long.class);
        String follow=json.writeValueAsString(java.util.Map.of("slug",slug,"follow",true));
        send(fan,"stores",follow,200);
        send(fan,"stores",follow,200);
        mvc.perform(get(ROOT+"stores").secure(true).session(fan)).andExpect(jsonPath("$[0].following").value(true));
        send(session,"profile?business=true","""
            {"handle":"company","label":"Other Store","city":"","bio":"","interests":"","career":"","headline":""}""",200);
        mvc.perform(get(ROOT+"people?handle=company")).andExpect(jsonPath("$[0].label").value("Community Shop"))
                .andExpect(jsonPath("$[0].slug").isNotEmpty()).andExpect(jsonPath("$[0].email").doesNotExist());
        mvc.perform(get(ROOT+"stores").secure(true).session(fan)).andExpect(jsonPath("$[0].handle").value("company"));
        send(fan,"stores",follow.replace("true","false"),200);
        mvc.perform(get(ROOT+"stores").secure(true).session(fan)).andExpect(jsonPath("$").isEmpty());
        String body="""
            {"body":"News","kind":"announcement","audience":"public"}""";
        send(session,"posts",body,403);
        send(session,"posts?business=true&asProfile=other",body,409);
        send(session,"posts?business=true&asProfile=company",body,200);
        mvc.perform(get(ROOT+"posts?author=company")).andExpect(jsonPath("$.posts[0].author").value("company"));
        jdbc.update("update company set sells_online=false,sells_in_store=true where display_name='Community Shop'");
        send(session,"posts?business=true",body,403);
        mvc.perform(get(ROOT+"posts?author=company")).andExpect(jsonPath("$.posts").isEmpty());
    }
    @Test
    void invitationRequiresMatchingVerifiedAccountAndConsent() throws Exception {
        var sender=join("sender");
        var other=join("otherperson");
        String email=CustomerApiTests.uniqueEmail();
        String address=json.writeValueAsString(java.util.Map.of("email",email));
        send(sender,"invitations",address,200);
        send(sender,"invitations",address,200);
        verify(mail,times(1)).communityInvitation(email,"sender");
        String accept="""
            {"sender":"sender","accept":true}""";
        send(other,"invitations/respond",accept,404);
        var recipient=join("recipient",email);
        mvc.perform(get(ROOT+"invitations").secure(true).session(recipient)).andExpect(jsonPath("$[0]").value("sender"));
        mvc.perform(post(ROOT+"people/search").secure(true).session(sender).contentType("application/json")
                .content(address.replace(email,email.toUpperCase(java.util.Locale.ROOT))))
                .andExpect(jsonPath("$[0].handle").value("recipient")).andExpect(jsonPath("$[0].email").doesNotExist());
        mvc.perform(get(ROOT+"people?list=connect").session(sender).secure(true)).andExpect(jsonPath("$").isEmpty());
        send(recipient,"invitations/respond",accept,200);
        send(recipient,"invitations/respond",accept,404);
        mvc.perform(get(ROOT+"people?list=connect").session(sender).secure(true)).andExpect(jsonPath("$[0].handle").value("recipient"));
        mvc.perform(get(ROOT+"people?list=connect").session(recipient).secure(true)).andExpect(jsonPath("$[0].handle").value("sender"));
    }
}
