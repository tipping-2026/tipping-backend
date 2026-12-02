package com.tipping.auth.controller;

import com.tipping.auth.dto.MeResponse;
import com.tipping.auth.entity.Account;
import com.tipping.auth.repository.AccountRepository;
import com.tipping.global.exception.BusinessException;
import com.tipping.global.exception.CommonErrorCode;
import com.tipping.global.response.ApiResponse;
import com.tipping.global.response.SuccessCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "1-1. 내 정보", description = "새로고침 뒤 내 정보 (U-02)")
@RestController
@RequiredArgsConstructor
public class AccountController {

    private final AccountRepository accountRepository;

    @Operation(summary = "내 정보 (U-02)")
    @GetMapping("/api/me")
    public ApiResponse<MeResponse> getMe(@Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        Account account = accountRepository.findById(accountId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
        return ApiResponse.ok(SuccessCode.OK, new MeResponse(account.getId(), account.getEmail(), account.getName(), account.getRole()));
    }
}
