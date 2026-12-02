package com.tipping.participation.controller;

import com.tipping.global.response.ApiResponse;
import com.tipping.global.response.SuccessCode;
import com.tipping.participation.dto.JoinResponse;
import com.tipping.participation.dto.PositionResponse;
import com.tipping.participation.service.ParticipationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "3. 참여 (핵심 기능, QA-2)", description = "참여하기 → 순번, 내 순번, 대기 나가기 (U-06, U-07, U-08)")
@RestController
@RequestMapping("/api/group-buys/{groupBuyId}/participations")
@RequiredArgsConstructor
public class ParticipationController {

    private final ParticipationService participationService;

    @Operation(summary = "참여하기 (U-06)", description = "Redis 대기열에서 순번을 받는다. 자리가 남았으면 SEATED, 정원이 찼으면 WAITING. 다시 눌러도 같은 순번")
    @PostMapping
    public ApiResponse<JoinResponse> join(@PathVariable Long groupBuyId,
                                         @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        return ApiResponse.ok(SuccessCode.OK, participationService.join(accountId, groupBuyId));
    }

    @Operation(summary = "내 순번 조회 (U-07)")
    @GetMapping("/me")
    public ApiResponse<PositionResponse> getMyPosition(@PathVariable Long groupBuyId,
                                                      @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        return ApiResponse.ok(SuccessCode.OK, participationService.getPosition(accountId, groupBuyId));
    }

    @Operation(summary = "대기 나가기 (U-08)", description = "대기 중(WAITING)일 때만")
    @DeleteMapping("/me")
    public ApiResponse<Void> leave(@PathVariable Long groupBuyId,
                                   @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        participationService.leave(accountId, groupBuyId);
        return ApiResponse.ok(SuccessCode.OK, null);
    }
}
