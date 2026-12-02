package com.tipping.payment.entity;

// 결제 작업 한 건의 상태. PENDING: 아직 안 보냄 / SENT: 보내는 중(호출 전 기록) / UNKNOWN: 결과 모름 / SUCCESS·FAIL: 확정
public enum PaymentResult {
    PENDING,
    SENT,
    SUCCESS,
    FAIL,
    UNKNOWN
}
