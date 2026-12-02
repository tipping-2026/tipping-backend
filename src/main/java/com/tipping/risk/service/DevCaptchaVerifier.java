package com.tipping.risk.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

// 개발·시험용: 외부 호출 없이 답이 "pass"면 통과, 그 밖은 오답. 배포(진짜 확인 문제)는 CAPTCHA_PROVIDER=turnstile.
@Component
@ConditionalOnProperty(name = "tipping.captcha.provider", havingValue = "dev", matchIfMissing = true)
public class DevCaptchaVerifier implements CaptchaVerifier {

    @Override
    public boolean verify(String challengeId, String answer) {
        return "pass".equals(answer);
    }
}
