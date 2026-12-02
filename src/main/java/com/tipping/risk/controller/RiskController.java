package com.tipping.risk.controller;

import com.tipping.global.response.ApiResponse;
import com.tipping.global.response.SuccessCode;
import com.tipping.risk.dto.ChallengeAnswerRequest;
import com.tipping.risk.dto.ChallengeResponse;
import com.tipping.risk.dto.RiskStatusResponse;
import com.tipping.risk.dto.VisitRequest;
import com.tipping.risk.service.RiskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "3-2. 확인 문제 (QA-4)", description = "U-15")
@RestController
@RequestMapping("/api/group-buys/{groupBuyId}/risk")
@RequiredArgsConstructor
public class RiskController {

    private final RiskService riskService;

    @Operation(summary = "공구 상세 접속 신호", description = "상세 화면이 열릴 때 한 번. deviceId는 브라우저가 만든 임의 UUID")
    @PostMapping("/visits")
    public ApiResponse<Void> recordVisit(@PathVariable Long groupBuyId, @Valid @RequestBody VisitRequest req,
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        riskService.recordVisit(accountId, groupBuyId, req.deviceId());
        return ApiResponse.ok(SuccessCode.OK, null);
    }

    @Operation(summary = "내 위험 상태 (NORMAL / SUSPECT / VERIFIED)")
    @GetMapping("/status")
    public ApiResponse<RiskStatusResponse> getStatus(@PathVariable Long groupBuyId,
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        return ApiResponse.ok(SuccessCode.OK, riskService.getStatus(accountId, groupBuyId));
    }

    @Operation(summary = "확인 문제 받기", description = "의심 계정에게 오픈 전에만. 아니면 R002")
    @GetMapping("/challenge")
    public ApiResponse<ChallengeResponse> getChallenge(@PathVariable Long groupBuyId,
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        return ApiResponse.ok(SuccessCode.OK, riskService.issueChallenge(accountId, groupBuyId));
    }

    @Operation(summary = "확인 문제 답 내기", description = "맞으면 VERIFIED, 틀리면 R001(오픈 전까지 다시 풀 수 있다)")
    @PostMapping("/challenge")
    public ApiResponse<RiskStatusResponse> submitChallenge(@PathVariable Long groupBuyId,
            @Valid @RequestBody ChallengeAnswerRequest req, @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        return ApiResponse.ok(SuccessCode.OK, riskService.verifyChallenge(accountId, groupBuyId, req));
    }
}
