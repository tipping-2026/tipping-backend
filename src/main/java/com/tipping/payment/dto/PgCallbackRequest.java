package com.tipping.payment.dto;

// 결제대행사의 서버 간 콜백 본문 (docs/pg-contract.md 5.1절). result: SUCCESS | FAIL
public record PgCallbackRequest(String idempotencyKey, Long participationId, Long amount, String methodCode,
                                String result, String pgTxId, String failCode, String message, String occurredAt) {
}
