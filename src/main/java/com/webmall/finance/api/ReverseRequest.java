package com.webmall.finance.api;

import jakarta.validation.constraints.Size;

public record ReverseRequest(@Size(max = 300) String reason) {
}
