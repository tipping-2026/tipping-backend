package com.tipping.global.exception;

import com.tipping.global.response.ResponseCode;

// 도메인마다 enum으로 구현한다 (CommonErrorCode, AuthErrorCode, GroupBuyErrorCode, ParticipationErrorCode).
public interface ErrorCode extends ResponseCode {
}
