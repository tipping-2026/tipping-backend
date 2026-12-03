package com.tipping.participation.entity;

public enum ParticipationStatus {
    WAITING,
    SEATED,
    PAYMENT_PENDING,
    CONFIRMED,
    FAILED,
    CANCELED,
    LEFT;

    // 끝난 참여(실패·취소·나가기). 이 상태의 참여만 있는 계정은 같은 공구에 다시 줄을 설 수 있다.
    // CONFIRMED는 참여가 이뤄진 상태라 끝난 참여가 아니다(다시 설 수 없다).
    public boolean isEnded() {
        return this == FAILED || this == CANCELED || this == LEFT;
    }
}
