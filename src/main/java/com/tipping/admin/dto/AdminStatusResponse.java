package com.tipping.admin.dto;

import com.tipping.groupbuy.entity.GroupBuyStatus;
import java.time.LocalDateTime;

// A-04 모집 중 현황 + A-05 마감 후 일괄 처리 진행.
// joined: 자리를 확보한 수 / remaining: 남은 자리 / waiting: 대기 인원 / result: 마감 판정(처리 중에도 정해진 값, 시작 전 null)
// closingDone: 확정·환불 완료 / closingLeft: 아직 안 보냄 / closingRetrying: 재시도·결과 모름·진행 중 (마감 전에는 모두 0)
// closingUpdatedAt: 일괄 처리 작업이 마지막으로 바뀐 시각(처리가 끊겼는지 볼 때 쓴다), 없으면 null
public record AdminStatusResponse(Long groupBuyId, GroupBuyStatus groupBuyStatus, int targetCount, int capacity,
                                  int joined, int remaining, long waiting, GroupBuyStatus result,
                                  long closingDone, long closingLeft, long closingRetrying,
                                  LocalDateTime closingUpdatedAt, LocalDateTime serverTime) {
}
