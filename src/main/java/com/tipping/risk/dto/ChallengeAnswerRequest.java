package com.tipping.risk.dto;

import jakarta.validation.constraints.NotBlank;

// answer: 위젯이 준 토큰 (개발용 검증기는 "pass"만 맞다)
public record ChallengeAnswerRequest(@NotBlank String challengeId, @NotBlank String answer) {
}
