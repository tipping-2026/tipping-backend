package com.tipping.admin.dto;

import com.tipping.groupbuy.entity.GroupBuyStatus;
import java.time.LocalDateTime;

// A-01 공구 관리 목록의 한 건. result: 진행 중이면 null, 끝났으면 SUCCEEDED / FAILED
public record AdminGroupBuyResponse(Long id, String name, long price, int joinedCount, int targetCount, int capacity,
                                    LocalDateTime openAt, LocalDateTime closeAt, GroupBuyStatus status,
                                    String itemTypeCode, String itemTypeName, GroupBuyStatus result) {
}
