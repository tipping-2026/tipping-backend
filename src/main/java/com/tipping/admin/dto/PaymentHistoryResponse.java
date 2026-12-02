package com.tipping.admin.dto;

import com.tipping.payment.entity.PaymentResult;
import java.time.LocalDateTime;

// A-06 결제 기록 한 건. at: 작업을 만든 시각, updatedAt: 결과가 마지막으로 바뀐 시각.
// jobType: HOLD(보류) / CAPTURE(확정) / RELEASE(해제), pgMessage: 결제대행사 응답 문구(없으면 failCode)
public record PaymentHistoryResponse(LocalDateTime at, LocalDateTime updatedAt, Long participationId,
                                     String groupBuyName, String accountName, String accountEmail, String jobType,
                                     String methodCode, PaymentResult result, int attempts, String failCode,
                                     String pgMessage) {
}
