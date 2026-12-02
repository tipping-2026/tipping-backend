package com.tipping.groupbuy.dto;

import com.tipping.itemtype.dto.InputField;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

// serverTime: 각자 PC 시계가 아니라 서버 시각으로 카운트다운한다 (U-04)
public record GroupBuyDetailResponse(GroupBuySummaryResponse summary, String description,
                                     Map<String, String> itemValues, List<InputField> inputFields,
                                     int remainingSeats, LocalDateTime serverTime) {
}
