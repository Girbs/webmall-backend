package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class VariantTests extends OrderTestSupport {
    static final String SHOP="/webmall/api/v1/marketplace";
    private String config(long id){return BASE+"/me/products/"+id+"/configurations";}

    private JsonNode save(long id,String body) throws Exception {
        return json.readTree(mvc.perform(as(put(config(id)),OWNER,body)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
    }

    @Test void independentStockPricesOrdersAndCounts() throws Exception {
        long id=pricedProduct(OWNER,"UNIT","32"), branch=defaultBranchId(OWNER);
        String body="""
            {"tracking":"NONE","specs":[{"name":"Material","kind":"TEXT","content":"Cotton"}],"variants":[
              {"attributes":{"Color":"Black","Size":"M"},"sku":"PANTS-B-M","active":true,"price":28,
               "specs":[{"name":"Length","kind":"NUMBER","content":"30","unit":"in"}]},
              {"attributes":{"Size":"S","Color":"Black"},"sku":"PANTS-B-S","active":true},
              {"attributes":{"Color":"Blue","Size":"S"},"sku":"PANTS-U-S","active":true}]}
            """;
        mvc.perform(as(put(config(id)),SOLO,body)).andExpect(status().isNotFound());
        mvc.perform(as(put(config(id)),OWNER,body.replace("\"Blue\"","\"black\""))).andExpect(status().isConflict());
        var result=save(id,body);
        long m=result.at("/variants/0/id").asLong(), s=result.at("/variants/1/id").asLong();
        assertThat(m).isNotEqualTo(id);
        stockIn(OWNER,branch,m,"3","10");
        stockIn(OWNER,branch,s,"4","11");
        mvc.perform(get(SHOP+"/products/"+id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(7)).andExpect(jsonPath("$.price").value(28))
                .andExpect(jsonPath("$.specs[0].content").value("Cotton"))
                .andExpect(jsonPath("$.variants[0].specs[0].unit").value("in"))
                .andExpect(jsonPath("$.variants[2].available").value(0));
        mvc.perform(get(SHOP+"/items?ids="+m)).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].price").value(28)).andExpect(jsonPath("$[0].parentId").value(id));
        String buyer=shopper();
        long address=addressOf(buyer);
        order(buyer,orderBody(companyId(OWNER),address,null,m,"4"),409);
        order(buyer,orderBody(companyId(OWNER),address,null,m,"2"),201);
        assertThat(onHand(OWNER,branch,m)).isEqualByComparingTo("1");
        assertThat(onHand(OWNER,branch,s)).isEqualByComparingTo("4");
        long count=startCount(OWNER,branch).get("id").asLong();
        recordCount(OWNER,count,countedBody(s,"3"));
        balanceCount(OWNER,count);
        assertThat(onHand(OWNER,branch,s)).isEqualByComparingTo("3");
        assertThat(onHand(OWNER,branch,m)).isEqualByComparingTo("1");
    }

    @Test void editLaptopAndDisableOneConfiguration() throws Exception {
        long p=pricedProduct(OWNER,"UNIT","850");
        var saved=save(p,"""
                {"tracking":"NONE","variants":[
                  {"attributes":{"RAM":"16 GB","Storage":"512 GB","Color":"Silver"},"sku":"LAP-16","active":true},
                  {"attributes":{"RAM":"32 GB","Storage":"1 TB","Color":"Black"},"sku":"LAP-32","active":true}
                ]}
                """);
        var first=(com.fasterxml.jackson.databind.node.ObjectNode)saved.at("/variants/0");
        first.put("price",900);
        first.put("barcode","ABC");
        ((com.fasterxml.jackson.databind.node.ObjectNode)saved.at("/variants/1")).put("active",false);
        var result=save(p,saved.toString());
        assertThat(result.at("/variants/0/id")).isEqualTo(first.get("id"));
        assertThat(result.at("/variants/0/price").asInt()).isEqualTo(900);
        assertThat(result.at("/variants/1/active").asBoolean()).isFalse();
        mvc.perform(as(put(config(p)),OWNER,saved.toString())).andExpect(status().isConflict());
    }

    @Test void tracking() throws Exception {
        long branch=defaultBranchId(OWNER);
        for(String tracking:new String[]{"SERIAL","LOT"}){
            long p=pricedProduct(OWNER,"UNIT","100");
            save(p,"{\"tracking\":\""+tracking+"\",\"variants\":[]}");
            String receipt=BASE+"/me/receptions";
            mvc.perform(as(post(receipt),OWNER,receptionBody(branch,p,"1","10"))).andExpect(status().isConflict());
            String body=receptionBody(branch,p,"1","10").replace("\"unitCost\"","\"lotCode\":\"VIN001\",\"unitCost\"");
            for(int i=0;i<2;i++){
                var draft=mvc.perform(as(post(receipt),OWNER,body)).andExpect(status().isCreated()).andReturn();
                long r=json.readTree(draft.getResponse().getContentAsString()).get("id").asLong();
                mvc.perform(as(post(receipt+"/"+r+"/post"),OWNER,"")).andExpect(status().is(i==1&&tracking.equals("SERIAL")?409:200));
            }
        }
    }
}
