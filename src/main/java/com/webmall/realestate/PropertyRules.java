package com.webmall.realestate;

import com.webmall.shared.exception.BusinessRuleException;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Which specification fields each property group asks for. This is the only place the rule lives: the Merchant Portal
 * form reads it from {@code GET /merchants/me/properties/categories} and the backend enforces it on every save.
 */
final class PropertyRules {
    record Rule(List<String> required, List<String> hidden) {}

    private static final Rule RESIDENTIAL = new Rule(List.of("bedrooms", "bathrooms", "livingArea"), List.of());
    private static final Rule COMMERCIAL = new Rule(List.of("livingArea"), List.of("bedrooms"));
    private static final Rule LAND = new Rule(List.of("landArea"),
            List.of("bedrooms", "bathrooms", "livingArea", "floors", "yearBuilt", "furnished", "conditionState"));
    private static final Map<String, Rule> BY_GROUP = Map.of(
            "property-residential", RESIDENTIAL, "property-commercial", COMMERCIAL, "property-land", LAND);

    private PropertyRules() {}

    static Rule of(String groupSlug) {
        Rule rule = BY_GROUP.get(groupSlug);
        if (rule == null) throw new BusinessRuleException("Choose a property type");
        return rule;
    }

    /** Fields that do not apply to the property type may not be sent at all. */
    static void rejectHidden(Rule rule, Map<String, Object> values) {
        Set<String> misplaced = new TreeSet<>();
        rule.hidden().stream().filter(name -> values.get(name) != null).forEach(misplaced::add);
        if (!misplaced.isEmpty()) throw new BusinessRuleException("Not applicable to this property type: " + misplaced);
    }

    /** A listing may be saved as a draft with gaps, but it cannot be published until the required fields are set. */
    static void requireComplete(Rule rule, Map<String, Object> values) {
        Set<String> missing = new TreeSet<>();
        rule.required().stream().filter(name -> values.get(name) == null).forEach(missing::add);
        if (!missing.isEmpty()) throw new BusinessRuleException("Complete these fields before publishing: " + missing);
    }
}
