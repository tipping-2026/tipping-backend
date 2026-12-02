package com.tipping.payment.service;

import com.tipping.global.exception.ErrorCode;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum PaymentErrorCode implements ErrorCode {

    PG_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Y001", "결제가 잠시 중단되었습니다. 결제 제한 시간도 멈춥니다"),
    PAYMENT_EXPIRED(HttpStatus.CONFLICT, "Y002", "결제 기한(10분)이 지났습니다"),
    NOT_SEATED(HttpStatus.CONFLICT, "Y003", "자리를 확보한 참여가 아닙니다"),
    ALREADY_PAID(HttpStatus.CONFLICT, "Y004", "이미 결제가 진행 중이거나 보류되었습니다"),
    NOT_CANCELABLE(HttpStatus.CONFLICT, "Y005", "취소할 수 없는 상태입니다 (마감 후이거나 결제 보류 상태가 아닙니다)"),
    INVALID_SIGNATURE(HttpStatus.UNAUTHORIZED, "Y006", "서명이 올바르지 않습니다"),
    UNKNOWN_ORDER(HttpStatus.NOT_FOUND, "Y007", "알 수 없는 결제 요청입니다");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
