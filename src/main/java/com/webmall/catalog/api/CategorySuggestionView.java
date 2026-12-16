package com.webmall.catalog.api;

import com.webmall.catalog.domain.SuggestionStatus;

import java.time.Instant;

public record CategorySuggestionView(Long id, Long parentId, String name, String note, SuggestionStatus status,
                                     Instant createdAt) {
}
