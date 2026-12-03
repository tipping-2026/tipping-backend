package com.tipping.participation.dto;

import com.tipping.groupbuy.entity.GroupBuyStatus;
import com.tipping.participation.entity.ParticipationStatus;
import java.time.LocalDateTime;
import java.util.Map;

// 내 참여 내역 한 건 (U-12). canCancel은 서버가 판정한다(마감 전 + 결제 보류 상태).
// closeAt: 공구 마감 시각
// confirmedOrder: 결제 보류가 성공했을 때만 "N명 중 K번째"의 K
public record ParticipationDetailResponse(Long participationId, Long groupBuyId, String groupBuyName,
                                          GroupBuyStatus groupBuyStatus, LocalDateTime closeAt, ParticipationStatus status, boolean refunded,
                                          long queueNo, Long confirmedOrder, int capacity, Long amount,
                                          String methodCode, String methodName, Map<String, String> inputValues,
                                          LocalDateTime payDeadline, boolean canCancel, LocalDateTime updatedAt) {
}
