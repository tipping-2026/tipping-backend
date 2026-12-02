package com.tipping.payment.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

// External GT: 가짜 결제대행사 서버 호출. 연결·읽기 제한 시간 2초, 서명 헤더(docs/pg-contract.md 3·6절).
// 응답이 없거나 깨졌으면 예외 대신 httpStatus 0인 응답을 돌려준다 → 호출하는 쪽이 "결과 모름"으로 판정한다.
// 트랜잭션 안에서 부르지 않는다.
@Slf4j
@Component
public class PgClient {

    private final PgProperties properties;
    private final PgSignature signature;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public PgClient(PgProperties properties, PgSignature signature, ObjectMapper objectMapper) {
        this.properties = properties;
        this.signature = signature;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getTimeoutMillis()))
                .build();
    }

    public PgResponse send(String path, Object body) {
        try {
            byte[] raw = objectMapper.writeValueAsBytes(body);
            HttpRequest request = HttpRequest.newBuilder(URI.create(properties.getInternalUrl() + path))
                    .timeout(Duration.ofMillis(properties.getTimeoutMillis()))
                    .header("Content-Type", "application/json")
                    .header("X-Signature", signature.sign(raw))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(raw))
                    .build();
            HttpResponse<byte[]> response = httpClient.send(request, HttpResponse.BodyHandlers.ofByteArray());
            return parse(response);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return PgResponse.noResponse();
        } catch (IOException | RuntimeException e) {
            log.warn("PG 호출 실패(결과 모름으로 본다): {} {}", path, e.toString());
            return PgResponse.noResponse();
        }
    }

    // 헬스 체크 (서명 불필요). 2초 안에 200이면 정상
    public boolean isHealthy() {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(properties.getInternalUrl() + "/pg/health"))
                    .timeout(Duration.ofMillis(properties.getTimeoutMillis()))
                    .GET().build();
            return httpClient.send(request, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private PgResponse parse(HttpResponse<byte[]> response) {
        try {
            JsonNode node = objectMapper.readTree(response.body());
            return PgResponse.from(response.statusCode(), node == null ? objectMapper.createObjectNode() : node);
        } catch (IOException e) {
            // 본문이 JSON이 아니다: 상태 코드만 남긴다
            return new PgResponse(response.statusCode(), null, null, null, null, null, null);
        }
    }
}
