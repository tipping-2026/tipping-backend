package com.tipping.groupbuy.dto;

import com.tipping.groupbuy.entity.GroupBuyStatus;
import java.time.LocalDateTime;

// serverTime: 목록·상세 어디서 받아도 같은 서버 시각이다(카운트다운 기준, U-04). 상세의 serverTime과 같은 값이다.
public record GroupBuySummaryResponse(Long id, String name, long price, int joinedCount, int targetCount,
                                      int capacity, LocalDateTime openAt, GroupBuyStatus status,
                                      String itemTypeCode, String itemTypeName, LocalDateTime closeAt,
                                      LocalDateTime serverTime) {
}
