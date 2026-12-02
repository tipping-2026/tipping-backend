package com.tipping.push.service;

import com.tipping.push.dto.StatusEvent;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

// 같은 서버 안 전달 (ApplicationEventPublisher). 상태를 바꾸는 쪽은 이 버스에 알리기만 하고 SSE를 모른다.
// 리스너는 트랜잭션이 커밋된 뒤에 받는다(StatusEventListener). 서버가 여러 대일 때 다른 서버의 변화를 읽는
// ChangeDetector는 구현하지 않았다(앱 서버 1대 전제. 폴링이 기본이라 SSE가 없어도 화면은 맞는다).
@Component
@RequiredArgsConstructor
public class StatusEventBus {

    private final ApplicationEventPublisher publisher;

    public void publish(StatusEvent event) {
        publisher.publishEvent(event);
    }

    // 내 참여 상태가 바뀌었다(화면이 다시 조회하라는 신호)
    public void participationChanged(Long accountId, Long participationId, Object status) {
        publish(new StatusEvent("participation", null, accountId,
                Map.of("participationId", participationId, "status", String.valueOf(status))));
    }

    // 공구의 남은 자리·상태가 바뀌었다(연결된 모두에게)
    public void groupBuyChanged(Long groupBuyId) {
        publish(new StatusEvent("groupbuy", groupBuyId, null, Map.of("groupBuyId", groupBuyId)));
    }
}
