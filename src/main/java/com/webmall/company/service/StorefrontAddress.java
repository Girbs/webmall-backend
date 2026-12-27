package com.webmall.company.service;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

public final class StorefrontAddress {
    private static final Set<String> RESERVED = Set.of("admin", "api", "support", "help", "login",
            "logout", "register", "account", "checkout", "cart", "search", "settings", "system", "www");

    private StorefrontAddress() {}

    static boolean reserved(String address) {
        return RESERVED.contains(address);
    }

    public static String allocate(String name, Predicate<String> taken) {
        String base = Normalizer.normalize(name, Normalizer.Form.NFKD)
                .toLowerCase(Locale.ROOT).replaceAll("\\p{M}+", "")
                .replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        if (base.isEmpty()) base = "shop";
        for (int i = 1; ; i++) {
            String suffix = i == 1 ? "" : "-" + i;
            String candidate = base.substring(0, Math.min(base.length(), 80 - suffix.length()))
                    .replaceFirst("-$", "") + suffix;
            if (!reserved(candidate) && !taken.test(candidate)) return candidate;
        }
    }
}
