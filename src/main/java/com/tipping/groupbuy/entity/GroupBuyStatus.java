package com.tipping.groupbuy.entity;

// 모집 예정 → 모집 중 → 마감 처리 중 → 종료(성사 / 무산)
public enum GroupBuyStatus {
    SCHEDULED,
    OPEN,
    CLOSING,
    SUCCEEDED,
    FAILED
}
