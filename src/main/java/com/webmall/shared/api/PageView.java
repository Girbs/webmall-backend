package com.webmall.shared.api;

import java.util.List;

/** A page of results (zero-based page index). */
public record PageView<T>(List<T> content, int page, int size, long totalElements, int totalPages) {
}
