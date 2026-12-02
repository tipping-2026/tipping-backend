package com.tipping.payment.dto;

import java.time.LocalDateTime;

// orderId는 이번 보류의 멱등 키(idempotencyKey)와 같다. 프론트는 paymentWindowUrl로 브라우저를 이동시킨다.
public record PaymentHoldResponse(String orderId, String paymentWindowUrl, LocalDateTime payDeadline) {
}
