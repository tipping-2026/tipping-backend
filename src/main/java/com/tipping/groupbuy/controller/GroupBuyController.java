package com.tipping.groupbuy.controller;

import com.tipping.global.response.ApiResponse;
import com.tipping.global.response.SuccessCode;
import com.tipping.groupbuy.dto.GroupBuyCreateRequest;
import com.tipping.groupbuy.dto.GroupBuyDetailResponse;
import com.tipping.groupbuy.dto.GroupBuySummaryResponse;
import com.tipping.groupbuy.entity.GroupBuyStatus;
import com.tipping.groupbuy.service.GroupBuyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "2. 공동구매", description = "등록(관리자)·목록·상세 (A-02, U-03, U-04)")
@RestController
@RequiredArgsConstructor
public class GroupBuyController {

    private final GroupBuyService groupBuyService;

    @Operation(summary = "공구 등록 (A-02, 관리자만)", description = "admin@tipping.dev로 로그인한 토큰이 필요하다")
    @PostMapping("/api/admin/group-buys")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<Long> register(@Valid @RequestBody GroupBuyCreateRequest req) {
        return ApiResponse.ok(SuccessCode.CREATED, groupBuyService.register(req));
    }

    @Operation(summary = "공구 목록 (U-03)", description = "status를 비우면 전부. SCHEDULED / OPEN / CLOSING")
    @GetMapping("/api/group-buys")
    public ApiResponse<List<GroupBuySummaryResponse>> getList(@RequestParam(required = false) GroupBuyStatus status) {
        return ApiResponse.ok(SuccessCode.OK, groupBuyService.getList(status));
    }

    @Operation(summary = "공구 상세 (U-04)", description = "서버 시각(serverTime)과 남은 자리를 함께 준다")
    @GetMapping("/api/group-buys/{id}")
    public ApiResponse<GroupBuyDetailResponse> getDetail(@PathVariable Long id) {
        return ApiResponse.ok(SuccessCode.OK, groupBuyService.getDetail(id));
    }
}
