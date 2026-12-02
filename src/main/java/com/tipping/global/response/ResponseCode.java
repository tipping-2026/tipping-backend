package com.tipping.global.response;

import org.springframework.http.HttpStatus;

public interface ResponseCode {

    HttpStatus getStatus();

    String getCode();

    String getMessage();
}
