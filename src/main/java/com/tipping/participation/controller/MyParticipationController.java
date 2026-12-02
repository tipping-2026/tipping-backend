package com.tipping.participation.controller;

import com.tipping.global.response.ApiResponse;
import com.tipping.global.response.SuccessCode;
import com.tipping.participation.dto.ParticipationDetailResponse;
import com.tipping.participation.service.ParticipationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "3-1. 내 참여 내역", description = "U-12")
@RestController
@RequiredArgsConstructor
public class MyParticipationController {

    private final ParticipationService participationService;

    @Operation(summary = "내 참여 내역 (U-12)")
    @GetMapping("/api/me/participations")
    public ApiResponse<List<ParticipationDetailResponse>> getMine(
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        return ApiResponse.ok(SuccessCode.OK, participationService.getMyParticipations(accountId));
    }

    @Operation(summary = "참여 한 건 (U-12)", description = "내 참여가 아니면 P006")
    @GetMapping("/api/participations/{participationId}")
    public ApiResponse<ParticipationDetailResponse> getOne(@PathVariable Long participationId,
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        return ApiResponse.ok(SuccessCode.OK, participationService.getParticipation(accountId, participationId));
    }
}
