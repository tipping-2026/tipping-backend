package com.tipping.participation.dto;

import com.tipping.groupbuy.entity.GroupBuyStatus;
import com.tipping.participation.entity.ParticipationStatus;
import java.time.LocalDateTime;

// 내 순번 조회 (U-07, 폴링). 새로고침해도 순번·자리·남은 시간을 복원한다.
// participationId: 대기(WAITING)면 null (DB 행이 아직 없다) / aheadCount: 내 앞에 있는 대기자 수
// estimatedWaitSeconds: 대기일 때 예상 초, 아직 모르면 -1 / payDeadline: SEATED일 때 결제 기한 / payPaused: PG 장애로 10분이 멈춘 중
public record PositionResponse(Long participationId, long queueNo, long aheadCount, ParticipationStatus status,
                               long estimatedWaitSeconds, LocalDateTime payDeadline, boolean payPaused,
                               GroupBuyStatus groupBuyStatus, int remainingSeats, LocalDateTime serverTime) {
}
