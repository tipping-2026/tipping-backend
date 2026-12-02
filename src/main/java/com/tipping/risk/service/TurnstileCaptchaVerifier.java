package com.tipping.risk.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

// 실제 확인 문제 서비스(Cloudflare Turnstile) 검증기. answer는 위젯이 준 토큰이고 서버가 secret으로 검증 주소에 보낸다.
// 시험은 Cloudflare가 공개한 테스트 키(항상 통과하는 secret)를 쓴다. 외부 호출이 실패하면 통과시키지 않는다(닫힌 쪽으로).
@Slf4j
@Component
@ConditionalOnProperty(name = "tipping.captcha.provider", havingValue = "turnstile")
public class TurnstileCaptchaVerifier implements CaptchaVerifier {

    private final String secret;
    private final String verifyUrl;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    public TurnstileCaptchaVerifier(@Value("${tipping.captcha.secret}") String secret,
                                    @Value("${tipping.captcha.verify-url}") String verifyUrl, ObjectMapper objectMapper) {
        this.secret = secret;
        this.verifyUrl = verifyUrl;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean verify(String challengeId, String answer) {
        String form = "secret=" + URLEncoder.encode(secret, StandardCharsets.UTF_8)
                + "&response=" + URLEncoder.encode(answer, StandardCharsets.UTF_8);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(verifyUrl))
                    .timeout(Duration.ofSeconds(3))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form))
                    .build();
            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                return false;
            }
            JsonNode body = objectMapper.readTree(response.body());
            return body.path("success").asBoolean(false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException | RuntimeException e) {
            log.warn("확인 문제 검증 호출 실패(오답으로 본다): {}", e.toString());
            return false;
        }
    }
}
