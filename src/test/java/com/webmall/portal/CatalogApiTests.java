package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Products, suppliers and the global category tree: permissions, tenant isolation and the renamed category table. */
class CatalogApiTests extends PortalApiTestSupport {

    @Autowired
    private JdbcTemplate jdbc;

    private static String product(String sku, String name) {
        return "{\"sku\":\"" + sku + "\",\"name\":\"" + name + "\",\"unit\":\"BOX\",\"salePrice\":12.50}";
    }

    @Test
    void theCategoryTreeLivesInProductCategoryAndKeepsItsRows() throws Exception {
        Integer old = jdbc.queryForObject(
                "select count(*) from information_schema.tables where lower(table_name) = 'catalog_category'", Integer.class);
        assertThat(old).isZero();
        Integer rows = jdbc.queryForObject("select count(*) from product_category where category_type='PRODUCT'", Integer.class);
        assertThat(rows).isGreaterThan(6);
        JsonNode categories = fetch("/me/product-categories", OWNER);
        assertThat(categories).hasSize(rows);
        assertThat(categories.get(0).has("slug")).isTrue();
    }

    @Test
    void ownersAndManagersManageProductsButStaffOnlyRead() throws Exception {
        mvc.perform(as(post(BASE + "/me/products"), OWNER, product("OWN-1", "Owner product")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.sku").value("OWN-1"))
                .andExpect(jsonPath("$.unit").value("BOX")).andExpect(jsonPath("$.status").value("ACTIVE"));
        mvc.perform(as(post(BASE + "/me/products"), MANAGER, product("MGR-1", "Manager product")))
                .andExpect(status().isCreated());
        mvc.perform(as(post(BASE + "/me/products"), STAFF, product("STF-1", "Staff product")))
                .andExpect(status().isForbidden());
        assertThat(fetch("/me/products", STAFF).size()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void skuIsUniquePerCompanyAndFixedAfterCreation() throws Exception {
        mvc.perform(as(post(BASE + "/me/products"), OWNER, product("dup-1", "First"))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value("DUP-1"));
        mvc.perform(as(post(BASE + "/me/products"), OWNER, product("DUP-1", "Second"))).andExpect(status().isConflict());
        // another company may reuse the same SKU
        mvc.perform(as(post(BASE + "/me/products"), SOLO, product("DUP-1", "Other company")))
                .andExpect(status().isCreated());

        JsonNode created = json.readTree(mvc.perform(as(post(BASE + "/me/products"), OWNER, product("FIX-1", "Fixed")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        String update = "{\"sku\":\"CHANGED\",\"name\":\"Renamed\",\"salePrice\":3,\"version\":" + created.get("version") + "}";
        mvc.perform(as(put(BASE + "/me/products/" + created.get("id").asLong()), OWNER, update))
                .andExpect(status().isOk()).andExpect(jsonPath("$.sku").value("FIX-1"))
                .andExpect(jsonPath("$.name").value("Renamed"));
        // stale version
        mvc.perform(as(put(BASE + "/me/products/" + created.get("id").asLong()), OWNER, update))
                .andExpect(status().isConflict());
    }

    @Test
    void aCompanyNeverSeesAnotherCompanysProducts() throws Exception {
        JsonNode mine = json.readTree(mvc.perform(as(post(BASE + "/me/products"), SOLO, product("SOLO-ONLY", "Solo")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        for (JsonNode p : fetch("/me/products", OWNER)) {
            assertThat(p.get("sku").asText()).isNotEqualTo("SOLO-ONLY");
        }
        mvc.perform(get(BASE + "/me/products/" + mine.get("id").asLong()).header("X-Mock-User", OWNER))
                .andExpect(status().isNotFound());
        String update = "{\"sku\":\"X\",\"name\":\"Hijack\",\"version\":" + mine.get("version") + "}";
        mvc.perform(as(put(BASE + "/me/products/" + mine.get("id").asLong()), OWNER, update))
                .andExpect(status().isNotFound());
    }

    @Test
    void productsRejectUnknownCategoriesAndNegativePrices() throws Exception {
        mvc.perform(as(post(BASE + "/me/products"), OWNER,
                "{\"sku\":\"CAT-X\",\"name\":\"Bad category\",\"categoryId\":999999}")).andExpect(status().isConflict());
        mvc.perform(as(post(BASE + "/me/products"), OWNER,
                "{\"sku\":\"NEG-1\",\"name\":\"Negative\",\"salePrice\":-1}")).andExpect(status().isBadRequest());
        mvc.perform(as(post(BASE + "/me/products"), OWNER,
                "{\"sku\":\"UNIT-1\",\"name\":\"Bad unit\",\"unit\":\"FURLONG\"}")).andExpect(status().isBadRequest());
        long categoryId = fetch("/me/product-categories", OWNER).get(0).get("id").asLong();
        mvc.perform(as(post(BASE + "/me/products"), OWNER,
                "{\"sku\":\"CAT-OK\",\"name\":\"Classified\",\"categoryId\":" + categoryId + "}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.categoryId").value(categoryId));
    }

    @Test
    void suppliersArePerCompanyWithUniqueNamesAndPermissionChecks() throws Exception {
        String body = "{\"name\":\"Acme Supply\",\"email\":\"sales@acme.test\",\"country\":\"CA\"}";
        mvc.perform(as(post(BASE + "/me/suppliers"), OWNER, body)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Acme Supply"));
        mvc.perform(as(post(BASE + "/me/suppliers"), OWNER, body.replace("Acme Supply", "ACME SUPPLY")))
                .andExpect(status().isConflict());
        mvc.perform(as(post(BASE + "/me/suppliers"), SOLO, body)).andExpect(status().isCreated());
        mvc.perform(as(post(BASE + "/me/suppliers"), STAFF, body.replace("Acme", "Staff")))
                .andExpect(status().isForbidden());
        assertThat(fetch("/me/suppliers", STAFF)).isNotEmpty();
        mvc.perform(as(post(BASE + "/me/suppliers"), OWNER, "{\"name\":\"Bad\",\"country\":\"Canada\"}"))
                .andExpect(status().isBadRequest());
    }
}

