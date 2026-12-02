package com.tipping.push.service;

import com.tipping.auth.repository.AccountRepository;
import com.tipping.auth.repository.NotificationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 알림 만들기: 계정을 읽어 account.notify(...) → 저장. 알림 행은 상태를 바꾸는 트랜잭션 안에서 쓴다.
// (알림함 조회·읽음 처리는 B6에서 이 클래스에 더한다)
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final AccountRepository accountRepository;
    private final NotificationRepository notificationRepository;

    @Transactional
    public void notify(Long accountId, String type, String message) {
        notificationRepository.save(accountRepository.getReferenceById(accountId).notify(type, message));
    }
}
