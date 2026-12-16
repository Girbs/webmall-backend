package com.webmall.catalog.api;

/** A category of the global tree. {@code leaf} categories (no children) are the ones a product may use. */
public record CategoryView(Long id, Long parentId, String name, String slug, int sortOrder, boolean active,
                           boolean leaf) {
}
