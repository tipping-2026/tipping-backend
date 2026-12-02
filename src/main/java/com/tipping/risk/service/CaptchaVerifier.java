package com.tipping.risk.service;

// 외부 확인 문제(CAPTCHA) 서비스 (QA-4). 구현은 tipping.captcha.provider로 고른다:
// dev(기본, 외부 호출 없음) / turnstile(Cloudflare Turnstile, 시험은 공개 테스트 키).
public interface CaptchaVerifier {

    boolean verify(String challengeId, String answer);
}
