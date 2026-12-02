package com.tipping.groupbuy.controller;

import com.tipping.global.response.ApiResponse;
import com.tipping.global.response.SuccessCode;
import com.tipping.groupbuy.service.OpenAlertService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "2-1. 오픈 알림 신청", description = "U-05")
@RestController
@RequestMapping("/api/group-buys/{groupBuyId}/open-alerts")
@RequiredArgsConstructor
public class OpenAlertController {

    private final OpenAlertService openAlertService;

    @Operation(summary = "오픈 알림 신청 (U-05)", description = "오픈 전 공구만. 다시 눌러도 같다(멱등). 이미 오픈이면 G005")
    @PostMapping
    public ApiResponse<Void> subscribe(@PathVariable Long groupBuyId,
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        openAlertService.subscribe(accountId, groupBuyId);
        return ApiResponse.ok(SuccessCode.OK, null);
    }

    @Operation(summary = "오픈 알림 신청 취소 (멱등)")
    @DeleteMapping
    public ApiResponse<Void> unsubscribe(@PathVariable Long groupBuyId,
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        openAlertService.unsubscribe(accountId, groupBuyId);
        return ApiResponse.ok(SuccessCode.OK, null);
    }

    @Operation(summary = "내 신청 여부")
    @GetMapping("/me")
    public ApiResponse<Map<String, Boolean>> isSubscribed(@PathVariable Long groupBuyId,
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        return ApiResponse.ok(SuccessCode.OK, Map.of("subscribed", openAlertService.isSubscribed(accountId, groupBuyId)));
    }
}
