package com.tipping.payment.dto;

// 결제 결과 화면(U-11)이 보여 줄 단계
public enum PaymentPhase {
    AWAITING_WINDOW,
    CONFIRMING,
    DELAYED,
    HELD,
    FAILED,
    EXPIRED
}
