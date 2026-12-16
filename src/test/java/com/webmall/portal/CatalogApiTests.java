package com.webmall.portal;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Category tree, product + variant rules, images, role permissions and tenant isolation of the catalog. */
class CatalogApiTests extends PortalApiTestSupport {

    static final String CATALOG = BASE + "/me/catalog";

    long categoryId(String slug) throws Exception {
        for (JsonNode c : fetch("/me/catalog/categories", OWNER)) {
            if (slug.equals(c.get("slug").asText())) {
                return c.get("id").asLong();
            }
        }
        throw new IllegalStateException("No category " + slug);
    }

    String product(String name, long categoryId, String sku, String status) {
        return """
                {"name":"%s","categoryId":%d,"status":"%s","variants":[{"sku":"%s","price":19.99}]}"""
                .formatted(name, categoryId, status, sku);
    }

    JsonNode create(String user, String body) throws Exception {
        String out = mvc.perform(as(post(CATALOG + "/products"), user, body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(out);
    }

    @Test
    void categoryTreeMarksLeavesAndRejectsParentCategories() throws Exception {
        JsonNode tree = fetch("/me/catalog/categories", STAFF);
        assertThat(tree.size()).isGreaterThan(10);
        long parent = categoryId("fashion");
        long leaf = categoryId("fashion-men");
        for (JsonNode c : tree) {
            if (c.get("id").asLong() == parent) {
                assertThat(c.get("leaf").asBoolean()).isFalse();
            }
            if (c.get("id").asLong() == leaf) {
                assertThat(c.get("leaf").asBoolean()).isTrue();
            }
        }
        mvc.perform(as(post(CATALOG + "/products"), OWNER, product("Parent cat", parent, "PARENT-1", "DRAFT")))
                .andExpect(status().isConflict());
    }

    @Test
    void ownerCreatesAProductAndSkuIsNormalisedAndUniquePerMerchant() throws Exception {
        long leaf = categoryId("electronics-accessories");
        JsonNode created = create(OWNER, product("USB cable", leaf, "usb-1", "ACTIVE"));
        assertThat(created.get("status").asText()).isEqualTo("ACTIVE");
        assertThat(created.get("categoryPath").asText()).isEqualTo("Electronics > Accessories");
        assertThat(created.get("variants").get(0).get("sku").asText()).isEqualTo("USB-1");

        mvc.perform(as(post(CATALOG + "/products"), OWNER, product("Other cable", leaf, "USB-1", "DRAFT")))
                .andExpect(status().isConflict());
        // another merchant may use the same SKU
        mvc.perform(as(post(CATALOG + "/products"), SOLO, product("Their cable", leaf, "USB-1", "DRAFT")))
                .andExpect(status().isCreated());
    }

    @Test
    void variantRulesAreEnforced() throws Exception {
        long leaf = categoryId("fashion-men");
        String twoWithoutOptions = """
                {"name":"Shirt","categoryId":%d,"variants":[{"sku":"S-1","price":10},{"sku":"S-2","price":10}]}"""
                .formatted(leaf);
        mvc.perform(as(post(CATALOG + "/products"), OWNER, twoWithoutOptions)).andExpect(status().isConflict());

        String duplicateCombination = """
                {"name":"Shirt","categoryId":%d,"option1Name":"Size","variants":[
                 {"sku":"S-1","option1Value":"M","price":10},{"sku":"S-2","option1Value":"m","price":10}]}"""
                .formatted(leaf);
        mvc.perform(as(post(CATALOG + "/products"), OWNER, duplicateCombination)).andExpect(status().isConflict());

        String missingValue = """
                {"name":"Shirt","categoryId":%d,"option1Name":"Size","variants":[{"sku":"S-3","price":10}]}"""
                .formatted(leaf);
        mvc.perform(as(post(CATALOG + "/products"), OWNER, missingValue)).andExpect(status().isConflict());

        String optionGap = """
                {"name":"Shirt","categoryId":%d,"option2Name":"Color","variants":[{"sku":"S-4","price":10}]}"""
                .formatted(leaf);
        mvc.perform(as(post(CATALOG + "/products"), OWNER, optionGap)).andExpect(status().isConflict());

        String compareBelowPrice = """
                {"name":"Shirt","categoryId":%d,"variants":[{"sku":"S-5","price":10,"compareAtPrice":5}]}"""
                .formatted(leaf);
        mvc.perform(as(post(CATALOG + "/products"), OWNER, compareBelowPrice)).andExpect(status().isConflict());

        String negativePrice = """
                {"name":"Shirt","categoryId":%d,"variants":[{"sku":"S-6","price":-1}]}""".formatted(leaf);
        mvc.perform(as(post(CATALOG + "/products"), OWNER, negativePrice)).andExpect(status().isBadRequest());
    }

    @Test
    void updateKeepsVariantsByIdRemovesMissingOnesAndDetectsStaleVersions() throws Exception {
        long leaf = categoryId("fashion-women");
        String body = """
                {"name":"Dress","categoryId":%d,"status":"DRAFT","option1Name":"Size","variants":[
                 {"sku":"DR-S","option1Value":"S","price":40,"costPrice":15},
                 {"sku":"DR-M","option1Value":"M","price":40,"costPrice":15}]}""".formatted(leaf);
        JsonNode created = create(OWNER, body);
        long id = created.get("id").asLong();
        long version = created.get("version").asLong();
        long keptVariant = created.get("variants").get(0).get("id").asLong();

        String update = """
                {"name":"Dress v2","categoryId":%d,"status":"ACTIVE","option1Name":"Size","version":%d,"variants":[
                 {"id":%d,"sku":"DR-S","option1Value":"S","price":45},
                 {"sku":"DR-L","option1Value":"L","price":45}]}""".formatted(leaf, version, keptVariant);
        String out = mvc.perform(as(put(CATALOG + "/products/" + id), OWNER, update))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode updated = json.readTree(out);
        assertThat(updated.get("name").asText()).isEqualTo("Dress v2");
        assertThat(updated.get("variants")).hasSize(2);
        assertThat(updated.get("variants").get(0).get("id").asLong()).isEqualTo(keptVariant);
        assertThat(updated.get("variants").get(1).get("sku").asText()).isEqualTo("DR-L");
        assertThat(updated.get("version").asLong()).isGreaterThan(version);

        // the old version is now stale
        mvc.perform(as(put(CATALOG + "/products/" + id), OWNER, update)).andExpect(status().isConflict());
        // an unknown variant id is rejected
        String badVariant = update.replace("\"id\":" + keptVariant, "\"id\":999999")
                .replace("\"version\":" + version, "\"version\":" + updated.get("version").asLong());
        mvc.perform(as(put(CATALOG + "/products/" + id), OWNER, badVariant)).andExpect(status().isNotFound());
    }

    @Test
    void onlyDraftsAreDeletedAndArchivedProductsCanBeRestoredToDraft() throws Exception {
        long leaf = categoryId("home-garden-decor");
        long active = create(OWNER, product("Vase", leaf, "VASE-1", "ACTIVE")).get("id").asLong();
        mvc.perform(delete(CATALOG + "/products/" + active).header("X-Mock-User", OWNER))
                .andExpect(status().isConflict());

        mvc.perform(as(patch(CATALOG + "/products/" + active + "/archive"), OWNER, "{\"archived\":true}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ARCHIVED"));
        mvc.perform(as(patch(CATALOG + "/products/" + active + "/archive"), OWNER, "{\"archived\":false}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DRAFT"));
        mvc.perform(delete(CATALOG + "/products/" + active).header("X-Mock-User", OWNER))
                .andExpect(status().isNoContent());
        mvc.perform(get(CATALOG + "/products/" + active).header("X-Mock-User", OWNER))
                .andExpect(status().isNotFound());
    }

    @Test
    void imagesMustBeHttpsAreLimitedAndCanBeReordered() throws Exception {
        long leaf = categoryId("home-garden-decor");
        long id = create(OWNER, product("Lamp", leaf, "LAMP-1", "DRAFT")).get("id").asLong();
        String images = CATALOG + "/products/" + id + "/images";

        mvc.perform(as(post(images), OWNER, "{\"url\":\"http://cdn.test/a.jpg\"}")).andExpect(status().isConflict());
        mvc.perform(as(post(images), OWNER, "{\"url\":\"javascript:alert(1)\"}")).andExpect(status().isConflict());
        mvc.perform(as(post(images), OWNER, "{\"url\":\"https://cdn.test/a.jpg\",\"altText\":\"Front\"}"))
                .andExpect(status().isCreated());
        mvc.perform(as(post(images), OWNER, "{\"url\":\"https://cdn.test/a.jpg\"}")).andExpect(status().isConflict());
        JsonNode two = json.readTree(mvc.perform(as(post(images), OWNER, "{\"url\":\"https://cdn.test/b.jpg\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        long first = two.get("images").get(0).get("id").asLong();
        long second = two.get("images").get(1).get("id").asLong();

        mvc.perform(as(put(images + "/order"), OWNER, "{\"imageIds\":[" + second + "," + first + "]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.images[0].id").value(second));
        mvc.perform(as(put(images + "/order"), OWNER, "{\"imageIds\":[" + first + "]}"))
                .andExpect(status().isConflict());
        mvc.perform(as(post(images), OWNER, "{\"url\":\"https://cdn.test/c.jpg\",\"variantId\":999999}"))
                .andExpect(status().isConflict());

        for (int i = 0; i < 8; i++) {
            mvc.perform(as(post(images), OWNER, "{\"url\":\"https://cdn.test/extra" + i + ".jpg\"}"))
                    .andExpect(status().isCreated());
        }
        mvc.perform(as(post(images), OWNER, "{\"url\":\"https://cdn.test/too-many.jpg\"}"))
                .andExpect(status().isConflict());
        mvc.perform(delete(images + "/" + first).header("X-Mock-User", OWNER))
                .andExpect(status().isOk()).andExpect(jsonPath("$.images.length()").value(9));
    }

    @Test
    void permissionsAndCostVisibilityDependOnTheRole() throws Exception {
        long leaf = categoryId("electronics-computers");
        String body = """
                {"name":"Laptop","categoryId":%d,"variants":[{"sku":"LAP-1","price":999,"costPrice":700}]}"""
                .formatted(leaf);
        JsonNode created = json.readTree(mvc.perform(as(post(CATALOG + "/products"), MANAGER, body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
        long id = created.get("id").asLong();
        assertThat(created.get("variants").get(0).get("costPrice").decimalValue()).isEqualByComparingTo("700");

        // staff may view but never sees the cost price, and may not change anything
        JsonNode asStaff = fetch("/me/catalog/products/" + id, STAFF);
        assertThat(asStaff.get("variants").get(0).get("costPrice").isNull()).isTrue();
        mvc.perform(as(post(CATALOG + "/products"), STAFF, product("Nope", leaf, "NOPE-1", "DRAFT")))
                .andExpect(status().isForbidden());
        mvc.perform(delete(CATALOG + "/products/" + id).header("X-Mock-User", STAFF)).andExpect(status().isForbidden());
        mvc.perform(as(post(CATALOG + "/category-requests"), STAFF, "{\"name\":\"Drones\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void anotherMerchantsProductsAreInvisibleAndSearchFindsNamesBrandsAndSkus() throws Exception {
        long leaf = categoryId("sports-outdoors-fitness");
        String body = """
                {"name":"Yoga mat","brand":"Zenfit","categoryId":%d,"variants":[{"sku":"YOGA-77","price":25}]}"""
                .formatted(leaf);
        long id = create(OWNER, body).get("id").asLong();

        mvc.perform(get(CATALOG + "/products/" + id).header("X-Mock-User", SOLO)).andExpect(status().isNotFound());
        String hijack = body.replace("Yoga", "Hacked").replace("}]}", "}],\"version\":0}");
        mvc.perform(as(put(CATALOG + "/products/" + id), SOLO, hijack)).andExpect(status().isNotFound());
        assertThat(fetch("/me/catalog/products?search=zenfit", SOLO).get("totalElements").asLong()).isZero();

        for (String term : new String[]{"yoga", "ZENFIT", "yoga-77"}) {
            JsonNode page = fetch("/me/catalog/products?search=" + term, OWNER);
            assertThat(page.get("content").toString()).contains("Yoga mat");
        }
        JsonNode summary = fetch("/me/catalog/products?search=yoga&status=DRAFT&categoryId=" + leaf, OWNER)
                .get("content").get(0);
        assertThat(summary.get("variantCount").asInt()).isEqualTo(1);
        assertThat(summary.get("minPrice").decimalValue()).isEqualByComparingTo("25");
    }

    @Test
    void categoryRequestsAreRecordedAndDuplicatesRejected() throws Exception {
        mvc.perform(as(post(CATALOG + "/category-requests"), MANAGER, "{\"name\":\"Drones\",\"note\":\"Hobby drones\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING"));
        mvc.perform(as(post(CATALOG + "/category-requests"), MANAGER, "{\"name\":\"drones\"}"))
                .andExpect(status().isConflict());
        mvc.perform(as(post(CATALOG + "/category-requests"), MANAGER, "{\"name\":\"X\",\"parentId\":999999}"))
                .andExpect(status().isNotFound());
        assertThat(fetch("/me/catalog/category-requests", MANAGER).toString()).contains("Drones");
        assertThat(fetch("/me/catalog/category-requests", OWNER).toString()).contains("Drones");
    }
}
