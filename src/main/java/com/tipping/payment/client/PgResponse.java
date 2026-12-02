package com.tipping.payment.client;

import com.fasterxml.jackson.databind.JsonNode;

// 결제대행사 응답 (docs/pg-contract.md 6.1절). httpStatus 0은 응답이 없는 것(타임아웃·연결 끊김)이다.
public record PgResponse(int httpStatus, String result, String status, String idempotencyKey, String pgTxId,
                         String failCode, String message) {

    public static PgResponse noResponse() {
        return new PgResponse(0, null, null, null, null, null, null);
    }

    public static PgResponse from(int httpStatus, JsonNode body) {
        return new PgResponse(httpStatus, text(body, "result"), text(body, "status"), text(body, "idempotencyKey"),
                text(body, "pgTxId"), text(body, "failCode"), text(body, "message"));
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }
}
