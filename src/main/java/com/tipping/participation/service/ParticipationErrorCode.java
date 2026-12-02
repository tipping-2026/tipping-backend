package com.tipping.participation.service;

import com.tipping.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ParticipationErrorCode implements ErrorCode {

    NOT_OPEN_YET(HttpStatus.CONFLICT, "P001", "모집 중인 공동구매가 아닙니다 (오픈 전 또는 마감)"),
    ALREADY_JOINED(HttpStatus.CONFLICT, "P002", "이미 자리를 확보한 참여입니다"),
    CHECK_REQUIRED(HttpStatus.FORBIDDEN, "P003", "확인 문제를 먼저 풀어야 참여할 수 있습니다"),
    QUEUE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "P004", "참여가 잠시 중단되었습니다. 잠시 뒤 다시 시도해 주세요"),
    NOT_IN_QUEUE(HttpStatus.NOT_FOUND, "P005", "이 공동구매의 대기열에 없습니다"),
    PARTICIPATION_NOT_FOUND(HttpStatus.NOT_FOUND, "P006", "참여를 찾을 수 없습니다");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
