package com.tipping.payment.dto;

import com.tipping.participation.entity.ParticipationStatus;
import java.time.LocalDateTime;

// U-11 결제 결과 (폴링). confirmedOrder·capacity는 HELD일 때 "50명 중 37번째"를 만드는 값.
// retryable: 실패하면 자리를 반납하므로 항상 false (다시 하려면 새로 참여한다)
public record PaymentResultResponse(Long participationId, ParticipationStatus status, PaymentPhase phase,
                                    Long confirmedOrder, int capacity, String message, boolean retryable,
                                    LocalDateTime serverTime) {
}
