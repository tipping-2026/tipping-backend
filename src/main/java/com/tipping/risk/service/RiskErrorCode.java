package com.tipping.risk.service;

import com.tipping.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum RiskErrorCode implements ErrorCode {

    CHALLENGE_FAILED(HttpStatus.BAD_REQUEST, "R001", "확인 문제의 답이 맞지 않습니다. 다시 풀어 주세요"),
    CHALLENGE_NOT_OPEN(HttpStatus.CONFLICT, "R002", "확인 문제를 풀 수 없는 상태입니다 (확인이 필요 없거나 이미 오픈되었습니다)");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
