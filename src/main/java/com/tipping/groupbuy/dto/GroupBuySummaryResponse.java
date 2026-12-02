package com.tipping.groupbuy.dto;

import com.tipping.groupbuy.entity.GroupBuyStatus;
import java.time.LocalDateTime;

public record GroupBuySummaryResponse(Long id, String name, long price, int joinedCount, int targetCount,
                                      int capacity, LocalDateTime openAt, GroupBuyStatus status,
                                      String itemTypeCode, String itemTypeName, LocalDateTime closeAt) {
}
