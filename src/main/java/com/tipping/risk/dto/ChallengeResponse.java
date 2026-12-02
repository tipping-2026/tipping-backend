package com.tipping.risk.dto;

// 확인 문제 위젯(CAPTCHA)에 쓸 값. siteKey는 공개 키다.
public record ChallengeResponse(String challengeId, String siteKey) {
}
