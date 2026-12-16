package com.webmall.catalog.service;

import com.webmall.catalog.domain.Category;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** In-memory view of the (small) global category tree: paths such as "Fashion > Men" and leaf detection. */
final class CategoryTree {

    private final Map<Long, Category> byId = new HashMap<>();
    private final Set<Long> parents = new HashSet<>();

    CategoryTree(List<Category> categories) {
        for (Category c : categories) {
            byId.put(c.getId(), c);
            if (c.getParentId() != null) {
                parents.add(c.getParentId());
            }
        }
    }

    Optional<Category> find(Long id) {
        return Optional.ofNullable(byId.get(id));
    }

    boolean isLeaf(Long id) {
        return !parents.contains(id);
    }

    /** The top-level ancestor of a category (the category itself when it has no parent). Cycle-safe. */
    Optional<Category> root(Long id) {
        Set<Long> seen = new HashSet<>();
        Category current = byId.get(id);
        Category top = current;
        while (current != null && seen.add(current.getId())) {
            top = current;
            current = current.getParentId() == null ? null : byId.get(current.getParentId());
        }
        return Optional.ofNullable(top);
    }

    /** Root-to-leaf names joined with " > ". Guards against cycles so bad data cannot loop forever. */
    String path(Long id) {
        StringBuilder path = new StringBuilder();
        Set<Long> seen = new HashSet<>();
        Category current = byId.get(id);
        while (current != null && seen.add(current.getId())) {
            path.insert(0, path.length() == 0 ? current.getName() : current.getName() + " > ");
            current = current.getParentId() == null ? null : byId.get(current.getParentId());
        }
        return path.toString();
    }
}
