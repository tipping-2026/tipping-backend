package com.tipping.push.controller;

import com.tipping.push.service.SnapshotService;
import com.tipping.push.service.SseEmitterRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Tag(name = "5-1. 실시간 알림 SSE (선택 개선)", description = "폴링이 기본이고 SSE는 그 위의 개선이다")
@RestController
@RequiredArgsConstructor
public class SseController {

    private final SseEmitterRegistry registry;
    private final SnapshotService snapshotService;

    @Operation(summary = "SSE 연결", description = "EventSource는 헤더를 못 붙여 토큰을 쿼리 token으로 받는다(이 경로만). 연결하면 snapshot 이벤트를 먼저 보낸다")
    @GetMapping(value = "/api/sse/subscribe", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter subscribe(@Parameter(hidden = true) @AuthenticationPrincipal Long accountId) {
        SseEmitter emitter = registry.add(accountId);
        registry.sendSnapshot(accountId, emitter, snapshotService.snapshot(accountId));
        return emitter;
    }
}
