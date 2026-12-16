package com.webmall.catalog.api;

public record ImageView(Long id, Long variantId, String url, String altText, int position) {
}
