package com.tipping.admin.controller;

import com.tipping.admin.dto.AdminGroupBuyResponse;
import com.tipping.admin.dto.AdminStatusResponse;
import com.tipping.admin.dto.ParticipantResponse;
import com.tipping.admin.dto.PaymentHistoryResponse;
import com.tipping.admin.service.AdminService;
import com.tipping.global.response.ApiResponse;
import com.tipping.global.response.SuccessCode;
import com.tipping.groupbuy.entity.GroupBuyStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// /api/admin/** 는 SecurityConfig에서 ADMIN만 들어온다. 공구 등록(POST /api/admin/group-buys)은 GroupBuyController.
@Tag(name = "6. 관리자", description = "공구 관리 목록·현황·참여자 명단·결제 기록 (A-01, A-04~A-06)")
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;

    @Operation(summary = "공구 관리 목록 (A-01)", description = "status를 비우면 전부. SCHEDULED / OPEN / CLOSING / SUCCEEDED / FAILED")
    @GetMapping("/group-buys")
    public ApiResponse<List<AdminGroupBuyResponse>> getGroupBuys(@RequestParam(required = false) GroupBuyStatus status) {
        return ApiResponse.ok(SuccessCode.OK, adminService.getGroupBuys(status));
    }

    @Operation(summary = "공구 현황 (A-04 모집 중, A-05 마감 후 일괄 처리 진행)")
    @GetMapping("/group-buys/{groupBuyId}/status")
    public ApiResponse<AdminStatusResponse> getStatus(@PathVariable Long groupBuyId) {
        return ApiResponse.ok(SuccessCode.OK, adminService.getStatus(groupBuyId));
    }

    @Operation(summary = "참여자 명단 (A-04)")
    @GetMapping("/group-buys/{groupBuyId}/participants")
    public ApiResponse<List<ParticipantResponse>> getParticipants(@PathVariable Long groupBuyId) {
        return ApiResponse.ok(SuccessCode.OK, adminService.getParticipants(groupBuyId));
    }

    @Operation(summary = "결제 기록 조회 (A-06)", description = "keyword: 이름 또는 이메일의 일부(2자 이상)")
    @GetMapping("/payments")
    public ApiResponse<List<PaymentHistoryResponse>> searchPayments(@RequestParam String keyword) {
        return ApiResponse.ok(SuccessCode.OK, adminService.searchPayments(keyword));
    }
}
