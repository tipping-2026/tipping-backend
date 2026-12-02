package com.tipping.groupbuy.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.Map;

public record GroupBuyCreateRequest(
        @Schema(example = "학과 맨투맨 공동구매") @NotBlank String name,
        @Schema(example = "학과 로고 맨투맨. 목표 20명") String description,
        @Schema(example = "29000") long price,
        @Schema(example = "GENERAL") @NotBlank String itemTypeCode,
        @Schema(example = "20") int targetCount,
        @Schema(example = "40") int capacity,
        @Schema(example = "2026-11-19T09:00:00") @NotNull LocalDateTime openAt,
        @Schema(example = "2026-12-19T23:59:00") @NotNull LocalDateTime closeAt,
        Map<String, String> itemValues) {
}
