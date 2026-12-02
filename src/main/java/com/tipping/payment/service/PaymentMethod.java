package com.tipping.payment.service;

import com.tipping.payment.entity.PaymentJob;
import com.tipping.payment.entity.PaymentResult;

// 결제 수단 (QA-1 변경 지점). 새 수단은 BasePaymentMethod의 자식 클래스 하나로 추가한다.
public interface PaymentMethod {

    String code();

    // 화면에 보이는 이름 (GET /api/payment-methods)
    String name();

    PaymentResult execute(PaymentJob job);

    PaymentResult requery(PaymentJob job);
}
