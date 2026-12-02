package com.tipping.push.service;

import com.tipping.push.dto.StatusEvent;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

// SSE 연결 보관소 (QA-5). 계정마다 연결 여러 개(탭)를 가질 수 있다. 보내다 실패한 연결은 바로 지운다.
@Slf4j
@Component
public class SseEmitterRegistry {

    private final Map<Long, List<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public SseEmitter add(Long accountId) {
        SseEmitter emitter = new SseEmitter(0L);   // 시간 제한 없음: 끊기면 프론트가 다시 연결하고 폴링으로 돌아간다
        List<SseEmitter> mine = emitters.computeIfAbsent(accountId, k -> new CopyOnWriteArrayList<>());
        mine.add(emitter);
        Runnable remove = () -> remove(accountId, emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        return emitter;
    }

    public void sendTo(Long accountId, StatusEvent event) {
        List<SseEmitter> mine = emitters.get(accountId);
        if (mine != null) {
            mine.forEach(e -> send(accountId, e, event.type(), event));
        }
    }

    public void broadcast(StatusEvent event) {
        emitters.forEach((accountId, mine) -> mine.forEach(e -> send(accountId, e, event.type(), event)));
    }

    // 연결 직후 현재 상태 스냅샷 (재연결 대비)
    public void sendSnapshot(Long accountId, SseEmitter emitter, Object snapshot) {
        send(accountId, emitter, "snapshot", snapshot);
    }

    // 15초마다: 중간 장비가 연결을 끊지 않게 한다. 프론트는 무시한다.
    @Scheduled(fixedDelayString = "${tipping.sse.heartbeat-ms:15000}")
    public void heartbeat() {
        emitters.forEach((accountId, mine) -> mine.forEach(e -> send(accountId, e, "heartbeat", "ping")));
    }

    public int connectionCount() {
        return emitters.values().stream().mapToInt(List::size).sum();
    }

    private void send(Long accountId, SseEmitter emitter, String name, Object data) {
        try {
            emitter.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | RuntimeException e) {
            remove(accountId, emitter);
        }
    }

    private void remove(Long accountId, SseEmitter emitter) {
        List<SseEmitter> mine = emitters.get(accountId);
        if (mine != null) {
            mine.remove(emitter);
            if (mine.isEmpty()) {
                emitters.remove(accountId, mine);
            }
        }
    }
}
