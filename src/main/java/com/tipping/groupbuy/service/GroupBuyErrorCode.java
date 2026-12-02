package com.tipping.groupbuy.service;

import com.tipping.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum GroupBuyErrorCode implements ErrorCode {

    GROUPBUY_NOT_FOUND(HttpStatus.NOT_FOUND, "G001", "공동구매를 찾을 수 없습니다"),
    INVALID_PERIOD(HttpStatus.BAD_REQUEST, "G002", "오픈 시각은 마감 시각보다 앞서야 합니다"),
    TARGET_OVER_CAPACITY(HttpStatus.BAD_REQUEST, "G003", "목표 인원은 정원보다 클 수 없습니다"),
    INVALID_PRICE(HttpStatus.BAD_REQUEST, "G004", "가격은 0보다 커야 합니다"),
    OPEN_ALERT_NOT_ALLOWED(HttpStatus.CONFLICT, "G005", "이미 오픈된 공동구매는 오픈 알림을 신청할 수 없습니다");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
