package com.tipping.push.service;

import com.tipping.push.dto.StatusEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

// 상태 변화를 커밋 뒤에 SSE 연결로 내보낸다. 트랜잭션 밖에서 발행하면 바로 받는다(fallbackExecution).
@Component
@RequiredArgsConstructor
public class StatusEventListener {

    private final SseEmitterRegistry registry;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onStatusEvent(StatusEvent event) {
        if (event.accountId() != null) {
            registry.sendTo(event.accountId(), event);
        } else {
            registry.broadcast(event);
        }
    }
}
