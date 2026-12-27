package com.webmall.portal;

import com.webmall.shared.media.*;
import com.webmall.shared.exception.BusinessRuleException;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.mock.env.MockEnvironment;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.security.KeyPairGenerator;
import java.util.Base64;
import javax.imageio.ImageIO;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProductImageTests extends OrderTestSupport {
    @MockBean MediaStorage storage;
    private byte[] png;
    private String path, request;

    @BeforeEach void setup() throws Exception {
        when(storage.enabled()).thenReturn(true);
        when(storage.url(anyString())).thenAnswer(call -> "https://cdn.example/"+call.getArgument(0));
        var out = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(4,3,BufferedImage.TYPE_INT_RGB),"png",out);
        png = out.toByteArray();
        request = "{\"contentType\":\"image/png\",\"size\":"+png.length+"}";
    }

    private String grant(String body) throws Exception {
        var response = mvc.perform(as(post(path+"/authorize"),OWNER,body)).andExpect(status().isOk()).andReturn();
        return json.readTree(response.getResponse().getContentAsString()).get("id").asText();
    }

    @Test void oneColorPhotoServesTwoSizes() throws Exception {
        long p = pricedProduct(OWNER,"UNIT","10");
        path=BASE+"/me/products/"+p+"/images";
        String body="""
            {"tracking":"NONE","variants":[
            {"sku":"BLACK-S","attributes":{"Color":"Black","Size":"S"},"active":true},
            {"sku":"BLACK-M","attributes":{"Color":"Black","Size":"M"},"active":true},
            {"sku":"RED-S","attributes":{"Color":"Red","Size":"S"},"active":true}]}
            """;
        var response=mvc.perform(as(put(BASE+"/me/products/"+p+"/configurations"),OWNER,body))
                .andExpect(status().isOk()).andReturn();
        var options=json.readTree(response.getResponse().getContentAsString()).get("variants");
        long item=options.get(0).get("id").asLong();
        stockIn(OWNER,defaultBranchId(OWNER),item,"5","2");
        String a=grant(request);
        mvc.perform(post(path+"/"+a).header("X-Mock-User",OWNER).contentType("image/png").content(png))
                .andExpect(status().isOk());
        var value=db.sql("select value_id from variant_attribute_value x join attribute_value v on v.id=x.value_id where variant_id=? and v.label='Black'")
                .param(item).query(Long.class).single();
        mvc.perform(as(put(path+"/"+a+"/scope"),OWNER,"{\"valueId\":"+value+"}")).andExpect(status().isOk());
        mvc.perform(get("/webmall/api/v1/marketplace/products/"+p)).andExpect(status().isOk())
                .andExpect(jsonPath("$.variants[0].imageUrls.length()").value(1))
                .andExpect(jsonPath("$.variants[1].imageUrls.length()").value(1))
                .andExpect(jsonPath("$.variants[2].imageUrls.length()").value(0));
        mvc.perform(get("/webmall/api/v1/marketplace/items?ids="+item))
                .andExpect(jsonPath("$[0].imageUrl").isNotEmpty());
    }

    @Test void gallery() throws Exception {
        long p = pricedProduct(OWNER,"UNIT","10");
        path = BASE+"/me/products/"+p+"/images";
        String shop = "/webmall/api/v1/marketplace/products/"+p;
        mvc.perform(get(path).header("X-Mock-User","unknown@example.test")).andExpect(status().is4xxClientError());
        mvc.perform(as(post(path+"/authorize"),SOLO,request)).andExpect(status().isNotFound());
        mvc.perform(as(post(path+"/authorize"),OWNER,"{\"contentType\":\"image/png\",\"size\":5242881}"))
                .andExpect(status().isConflict());
        String a = grant(request), b = grant(request);
        mvc.perform(post(path+"/"+a).header("X-Mock-User",OWNER).contentType("image/png").content(new byte[png.length]))
                .andExpect(status().isConflict());
        verify(storage,never()).put(any(),any(),any());
        for (String id : new String[]{a,b})
            mvc.perform(post(path+"/"+id).header("X-Mock-User",OWNER).contentType("image/png").content(png))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].width").value(4));
        mvc.perform(post(path+"/"+a).header("X-Mock-User",OWNER).contentType("image/png").content(png))
                .andExpect(status().isConflict());
        mvc.perform(get(shop)).andExpect(status().isNotFound());
        stockIn(OWNER,defaultBranchId(OWNER),p,"3","2");
        mvc.perform(as(put(path),OWNER,"[\""+b+"\",\""+a+"\"]")).andExpect(status().isOk());
        String prefix = "https://cdn.example/products/"+companyId(OWNER)+"/"+p+"/";
        mvc.perform(get(shop)).andExpect(status().isOk()).andExpect(jsonPath("$.imageUrl").value(prefix+b+".jpg"))
                .andExpect(jsonPath("$.imageUrls[1]").value(prefix+a+".jpg"));
        mvc.perform(get("/webmall/api/v1/marketplace/items?ids="+p)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].imageUrl").value(prefix+b+".jpg"));
        String c = grant(request.replace("}",",\"replaceId\":\""+b+"\"}"));
        doThrow(new BusinessRuleException("Unavailable")).doNothing().when(storage).put(any(),any(),any());
        mvc.perform(post(path+"/"+c).header("X-Mock-User",OWNER).contentType("image/png").content(png))
                .andExpect(status().isConflict());
        mvc.perform(get(shop)).andExpect(jsonPath("$.imageUrl").value(prefix+b+".jpg"));
        mvc.perform(post(path+"/"+c).header("X-Mock-User",OWNER).contentType("image/png").content(png))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(c));
        mvc.perform(delete(path+"/"+c).header("X-Mock-User",SOLO)).andExpect(status().isNotFound());
        mvc.perform(delete(path+"/"+c).header("X-Mock-User",OWNER)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(a));
    }

    @org.springframework.beans.factory.annotation.Autowired org.springframework.jdbc.core.simple.JdbcClient db;
    @org.springframework.beans.factory.annotation.Autowired com.webmall.catalog.service.ProductImages images;

    @Test void expiredGrantIsRejectedAndCleanupRetries() throws Exception {
        long p = pricedProduct(OWNER,"UNIT","10");
        path = BASE+"/me/products/"+p+"/images";
        String id = grant(request);
        db.sql("update product_image set expires_at=? where id=?")
                .params(java.time.OffsetDateTime.now().minusMinutes(10),id).update();
        mvc.perform(post(path+"/"+id).header("X-Mock-User",OWNER).contentType("image/png").content(png))
                .andExpect(status().isConflict());
        String key = "products/"+companyId(OWNER)+"/"+p+"/"+id+".jpg";
        doThrow(new BusinessRuleException("Unavailable")).doNothing().when(storage).remove(key);
        images.cleanup();
        images.cleanup();
        images.cleanup();
        verify(storage,times(2)).remove(key);
        verify(storage,never()).put(any(),any(),any());
    }

    @Test void rejectsMismatchedAndOversizedBodies() {
        var processor = new ImageProcessor();
        assertThatThrownBy(() -> processor.process(new java.io.ByteArrayInputStream(png),"image/jpeg",png.length))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> processor.process(new java.io.ByteArrayInputStream(png),"image/png",png.length-1))
                .isInstanceOf(BusinessRuleException.class);
        assertThatThrownBy(() -> processor.validate("image/svg+xml",123)).isInstanceOf(BusinessRuleException.class);
    }

    @Test void webpIsReencodedAsJpeg() throws Exception {
        byte[] webp = Base64.getDecoder().decode("UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA");
        var result = new ImageProcessor().process(new java.io.ByteArrayInputStream(webp),"image/webp",webp.length);
        assertThat(result.bytes()).startsWith((byte)0xff,(byte)0xd8);
        assertThat(result.width()).isEqualTo(1);
    }

    @Test void signing() throws Exception {
        var env = new MockEnvironment();
        assertThat(new MediaStorage(env).enabled()).isFalse();
        var key = KeyPairGenerator.getInstance("RSA");
        key.initialize(2048);
        env.withProperty("MEDIA_SIGNED_DELIVERY_ENABLED","true").withProperty("aws.s3.region","test-1")
                .withProperty("aws.s3.bucket","test-bucket").withProperty("aws.s3.media-base-url","https://cdn.example/")
                .withProperty("MEDIA_CLOUDFRONT_KEY_ID","EXAMPLE")
                .withProperty("MEDIA_CLOUDFRONT_PRIVATE_KEY",Base64.getEncoder().encodeToString(key.generateKeyPair().getPrivate().getEncoded()));
        var media = new MediaStorage(env);
        assertThat(media.url("products/1/2/test.jpg")).startsWith("https://cdn.example/products/1/2/test.jpg?")
                .contains("Key-Pair-Id=EXAMPLE","Signature=","Expires=");
        media.close();
        env.setProperty("aws.s3.media-base-url","http://cdn.example");
        assertThatThrownBy(() -> new MediaStorage(env)).isInstanceOf(IllegalStateException.class);
    }
}
