package com.tipping.payment.client;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// HMAC-SHA256 서명 (docs/pg-contract.md 3·4.2절). 본문 서명과 결제창 주소 서명이 같은 비밀값을 쓴다.
@Component
@RequiredArgsConstructor
public class PgSignature {

    private final PgProperties properties;

    public String sign(byte[] body) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(properties.getSharedSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(body));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC 계산 실패", e);
        }
    }

    // 상수 시간 비교
    public boolean verify(byte[] body, String signature) {
        if (signature == null) {
            return false;
        }
        return MessageDigest.isEqual(sign(body).getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8));
    }

    // 결제창 주소 서명: 사용자가 amount·callbackUrl을 바꿔 열 수 없게 한다
    public String signWindow(long participationId, long amount, String idempotencyKey, String methodCode,
                             String returnUrl, String callbackUrl, long expiresAtEpochSeconds) {
        String canonical = String.join("\n", String.valueOf(participationId), String.valueOf(amount), idempotencyKey,
                methodCode, returnUrl, callbackUrl, String.valueOf(expiresAtEpochSeconds));
        return sign(canonical.getBytes(StandardCharsets.UTF_8));
    }
}
