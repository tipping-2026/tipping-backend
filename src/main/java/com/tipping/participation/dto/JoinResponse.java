package com.tipping.participation.dto;

import com.tipping.participation.entity.ParticipationStatus;

// estimatedWaitSeconds: 자리를 받았으면 0, 대기면 -1(아직 모름. 입장 워커를 구현할 때 채움, G6)
public record JoinResponse(long queueNo, ParticipationStatus status, long estimatedWaitSeconds) {
}
