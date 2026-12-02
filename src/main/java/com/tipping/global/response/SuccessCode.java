package com.tipping.global.response;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum SuccessCode implements ResponseCode {

    OK(HttpStatus.OK, "S000", "성공"),
    CREATED(HttpStatus.CREATED, "S001", "생성됨");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
