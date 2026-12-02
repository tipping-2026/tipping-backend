package com.tipping.risk.entity;

// NORMAL -> SUSPECT(오픈 1분 전 판정) -> VERIFIED(확인 문제를 풂)
public enum RiskStatus {
    NORMAL,
    SUSPECT,
    VERIFIED
}
