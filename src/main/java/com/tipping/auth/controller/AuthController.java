package com.tipping.auth.controller;

import com.tipping.auth.dto.LoginRequest;
import com.tipping.auth.dto.SignupRequest;
import com.tipping.auth.dto.TokenResponse;
import com.tipping.auth.service.AuthService;
import com.tipping.global.response.ApiResponse;
import com.tipping.global.response.SuccessCode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "1. 인증", description = "회원가입·로그인 (U-01, U-02)")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @Operation(summary = "회원가입 (U-01)")
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Void> signup(@Valid @RequestBody SignupRequest req) {
        authService.signup(req);
        return ApiResponse.ok(SuccessCode.CREATED, null);
    }

    @Operation(summary = "로그인 (U-02)", description = "응답의 accessToken을 Swagger 오른쪽 위 Authorize에 넣는다")
    @PostMapping("/login")
    public ApiResponse<TokenResponse> login(@Valid @RequestBody LoginRequest req) {
        return ApiResponse.ok(SuccessCode.OK, authService.login(req));
    }
}
