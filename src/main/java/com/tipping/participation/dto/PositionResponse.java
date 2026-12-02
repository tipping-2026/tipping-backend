package com.tipping.participation.dto;

import com.tipping.participation.entity.ParticipationStatus;

// aheadCount: 대기열에서 내 앞에 있는 사람 수
public record PositionResponse(long queueNo, long aheadCount, ParticipationStatus status) {
}
