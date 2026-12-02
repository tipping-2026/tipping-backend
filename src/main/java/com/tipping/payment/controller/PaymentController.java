package com.tipping.payment.controller;

import com.tipping.global.response.ApiResponse;
import com.tipping.global.response.SuccessCode;
import com.tipping.payment.dto.PaymentHoldRequest;
import com.tipping.payment.dto.PaymentHoldResponse;
import com.tipping.payment.dto.PaymentMethodResponse;
import com.tipping.payment.dto.PaymentResultResponse;
import com.tipping.payment.service.PaymentMethodRegistry;
import com.tipping.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "4. 결제 (QA-3)", description = "결제하기·결제 결과·포기·취소와 결제대행사 콜백 (U-09~U-11, U-13, P-01)")
@RestController
@RequiredArgsConstructor
public class PaymentController {

    private final PaymentService paymentService;
    private final PaymentMethodRegistry paymentMethodRegistry;

    @Operation(summary = "결제 수단 목록 (QA-1)", description = "레지스트리가 가진 구현체 그대로. 프론트가 하드코딩하지 않는다")
    @GetMapping("/api/payment-methods")
    public ApiResponse<List<PaymentMethodResponse>> getPaymentMethods() {
        return ApiResponse.ok(SuccessCode.OK, paymentMethodRegistry.all().stream()
                .map(m -> new PaymentMethodResponse(m.code(), m.name())).toList());
    }

    @Operation(summary = "결제하기 (U-09)", description = "보류 작업을 만들고 서명된 결제창 주소를 돌려준다. 브라우저를 그 주소로 이동시킨다")
    @PostMapping("/api/participations/{participationId}/payment")
    public ApiResponse<PaymentHoldResponse> requestHold(@PathVariable Long participationId,
            @Valid @RequestBody PaymentHoldRequest req, @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        return ApiResponse.ok(SuccessCode.OK, paymentService.requestHold(accountId, participationId, req));
    }

    @Operation(summary = "결제창 결과 콜백 (P-01, 서버 간)", description = "JWT 없이 X-Signature(HMAC-SHA256)로만 인증한다. docs/pg-contract.md 5.1")
    @PostMapping("/api/pg/callback")
    public ApiResponse<Void> callback(@RequestBody byte[] rawBody,
            @RequestHeader(value = "X-Signature", required = false) String signature) {
        paymentService.recordHoldResult(rawBody, signature);
        return ApiResponse.ok(SuccessCode.OK, null);
    }

    @Operation(summary = "결제 포기 (U-10)", description = "자리를 바로 반납한다")
    @PostMapping("/api/participations/{participationId}/give-up")
    public ApiResponse<Void> giveUp(@PathVariable Long participationId,
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        paymentService.giveUp(accountId, participationId);
        return ApiResponse.ok(SuccessCode.OK, null);
    }

    @Operation(summary = "결제 결과 (U-11, 폴링)")
    @GetMapping("/api/participations/{participationId}/payment-result")
    public ApiResponse<PaymentResultResponse> getPaymentResult(@PathVariable Long participationId,
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        return ApiResponse.ok(SuccessCode.OK, paymentService.getPaymentResult(accountId, participationId));
    }

    @Operation(summary = "참여 취소 (U-13)", description = "마감 전, 결제 보류 상태일 때만")
    @PostMapping("/api/participations/{participationId}/cancel")
    public ApiResponse<Void> cancel(@PathVariable Long participationId,
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        paymentService.cancel(accountId, participationId);
        return ApiResponse.ok(SuccessCode.OK, null);
    }
}
