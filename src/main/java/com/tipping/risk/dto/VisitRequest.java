package com.tipping.risk.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

// deviceId: 브라우저가 만든 임의 UUID(localStorage). 같은 기기에서 계정이 몇 개 접속하는지 보는 신호다.
public record VisitRequest(@NotBlank @Size(max = 100) String deviceId) {
}
