package com.tipping.push.service;

import com.tipping.auth.entity.Notification;
import com.tipping.auth.repository.AccountRepository;
import com.tipping.auth.repository.NotificationRepository;
import com.tipping.global.exception.BusinessException;
import com.tipping.push.dto.NotificationResponse;
import com.tipping.push.dto.StatusEvent;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 알림 (U-14). 만들기: 계정을 읽어 account.notify(...) → 저장 → SSE 이벤트(커밋 뒤). 알림 행은 상태를 바꾸는 트랜잭션 안에서 쓴다.
// 알림함: 목록·읽지 않은 수·읽음·모두 읽음.
@Service
@RequiredArgsConstructor
public class NotificationService {

    private static final int DEFAULT_LIMIT = 30;
    private static final int MAX_LIMIT = 100;

    private final AccountRepository accountRepository;
    private final NotificationRepository notificationRepository;
    private final StatusEventBus statusEventBus;

    @Transactional
    public void notify(Long accountId, String type, String message) {
        Notification saved = notificationRepository.save(accountRepository.getReferenceById(accountId).notify(type, message));
        statusEventBus.publish(new StatusEvent("notification", null, accountId,
                Map.of("id", saved.getId(), "type", type, "message", message)));
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> getInbox(Long accountId, Integer limit) {
        int size = limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(limit, MAX_LIMIT));
        return notificationRepository.findByAccountIdOrderByIdDesc(accountId, PageRequest.of(0, size)).stream()
                .map(NotificationResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public long getUnreadCount(Long accountId) {
        return notificationRepository.countByAccountIdAndReadAtIsNull(accountId);
    }

    @Transactional
    public void markRead(Long accountId, Long id) {
        notificationRepository.findByIdAndAccountId(id, accountId)
                .orElseThrow(() -> new BusinessException(NotificationErrorCode.NOTIFICATION_NOT_FOUND))
                .markRead(LocalDateTime.now());
    }

    @Transactional
    public void markAllRead(Long accountId) {
        notificationRepository.markAllRead(accountId, LocalDateTime.now());
    }
}
