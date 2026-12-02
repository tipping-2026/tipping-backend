package com.tipping.admin.dto;

import com.tipping.participation.entity.ParticipationStatus;
import java.util.Map;

// A-04 참여자 명단 한 건 (자리를 확보한 참여). inputValues: 참여자가 결제 때 입력한 항목(예: 사이즈)
public record ParticipantResponse(Long participationId, String name, ParticipationStatus status, long queueNo,
                                  Map<String, String> inputValues) {
}
