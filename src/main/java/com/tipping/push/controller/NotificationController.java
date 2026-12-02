package com.tipping.push.controller;

import com.tipping.global.response.ApiResponse;
import com.tipping.global.response.SuccessCode;
import com.tipping.push.dto.NotificationResponse;
import com.tipping.push.service.NotificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "5. 알림함", description = "U-14")
@RestController
@RequestMapping("/api/me/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;

    @Operation(summary = "알림 목록 (U-14)", description = "최신순. limit 기본 30, 최대 100")
    @GetMapping
    public ApiResponse<List<NotificationResponse>> getInbox(@RequestParam(required = false) Integer limit,
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        return ApiResponse.ok(SuccessCode.OK, notificationService.getInbox(accountId, limit));
    }

    @Operation(summary = "읽지 않은 알림 수 (종 아이콘)")
    @GetMapping("/unread-count")
    public ApiResponse<Map<String, Long>> getUnreadCount(@Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        return ApiResponse.ok(SuccessCode.OK, Map.of("count", notificationService.getUnreadCount(accountId)));
    }

    @Operation(summary = "알림 읽음", description = "내 알림이 아니면 N001")
    @PostMapping("/{id}/read")
    public ApiResponse<Void> markRead(@PathVariable Long id,
            @Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        notificationService.markRead(accountId, id);
        return ApiResponse.ok(SuccessCode.OK, null);
    }

    @Operation(summary = "모두 읽음")
    @PostMapping("/read-all")
    public ApiResponse<Void> markAllRead(@Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        notificationService.markAllRead(accountId);
        return ApiResponse.ok(SuccessCode.OK, null);
    }
}
