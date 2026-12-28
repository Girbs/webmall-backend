package com.webmall.portal;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ShopFilterTests extends OrderTestSupport {
    @Test
    @Transactional
    void filterByMakeAndPublicSellerLocation() throws Exception {
        String market = "/webmall/api/v1/marketplace";
        String body = """
                {"sku":"TEST-BRAND","name":"Kettle","brand":" River ","unit":"UNIT","online":true,"salePrice":30}
                """;
        var result = mvc.perform(as(post(BASE + "/me/products"), OWNER, body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.brand").value("River")).andReturn();
        long id = json.readTree(result.getResponse().getContentAsString()).get("id").asLong();
        long branch = defaultBranchId(OWNER);
        stockIn(OWNER, branch, id, "3", "2");
        jdbc.update("update company set country='CA', sells_online=true where id=?", companyId(OWNER));
        jdbc.update("update branch set city='Toronto', branch_type='RETAIL_STORE' where id=?", branch);
        mvc.perform(get(market + "/filters")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.brand=='River' && @.city=='Toronto' && @.country=='CA')]").isNotEmpty());
        String url = market + "/products?brand=river&country=CA&min=25&max=50&city=";
        mvc.perform(get(url + "Toronto")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(id));
        mvc.perform(get(url + "Montreal")).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
    }
}
