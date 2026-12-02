package com.tipping.payment.dto;

import jakarta.validation.constraints.NotBlank;
import java.util.Map;

// methodCode: GET /api/payment-methods의 코드 / inputValues: 물품 종류의 참여자 입력 항목(inputBy PARTICIPANT) 값
public record PaymentHoldRequest(@NotBlank String methodCode, Map<String, String> inputValues) {
}
