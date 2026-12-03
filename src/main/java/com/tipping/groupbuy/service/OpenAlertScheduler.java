package com.tipping.groupbuy.service;

import com.tipping.groupbuy.entity.OpenAlertSubscription;
import com.tipping.groupbuy.repository.OpenAlertSubscriptionRepository;
import com.tipping.push.service.NotificationService;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

// 오픈 알림 발송 (U-05): 신청한 공구가 오픈 1분 전(OPEN_SOON)과 오픈 순간(OPEN)에 Account.notify로 알림 행을 남긴다.
// 신청 한 건마다 한 번씩만 보낸다(soonNotifiedAt·openNotifiedAt). 서버가 꺼져 있었으면 켜진 뒤 오픈 알림만 보낸다.
@Slf4j
@Component
@RequiredArgsConstructor
public class OpenAlertScheduler {

    private static final int BATCH = 500;

    private final OpenAlertSubscriptionRepository subscriptionRepository;
    private final NotificationService notificationService;
    private final TransactionTemplate transactionTemplate;

    @Scheduled(fixedDelayString = "${tipping.open-alert.interval-ms:1000}")
    public void notifyDue() {
        try {
            while (notifyBatch(true) == BATCH) {
                // 대량 신청이면 한 번에 BATCH개씩 계속 보낸다
            }
            while (notifyBatch(false) == BATCH) {
                // 위와 같다
            }
        } catch (RuntimeException e) {
            log.error("오픈 알림 발송 실패(다음 주기에 다시)", e);
        }
    }

    // open=true: 오픈 순간 알림, false: 오픈 1분 전 알림. 보낸 수를 돌려준다.
    private int notifyBatch(boolean open) {
        Integer sent = transactionTemplate.execute(tx -> {
            LocalDateTime now = LocalDateTime.now();
            List<OpenAlertSubscription> due = open
                    ? subscriptionRepository.findOpenDue(now, PageRequest.of(0, BATCH))
                    : subscriptionRepository.findSoonDue(now, now.plusMinutes(1), PageRequest.of(0, BATCH));
            for (OpenAlertSubscription s : due) {
                String name = s.getGroupBuy().getName();
                if (open) {
                    notificationService.notify(s.getAccount().getId(), "OPEN", "신청한 공동구매가 열렸습니다: " + name,
                            s.getGroupBuy().getId());
                    s.markOpenNotified(now);
                } else {
                    notificationService.notify(s.getAccount().getId(), "OPEN_SOON", "1분 뒤 공동구매가 열립니다: " + name,
                            s.getGroupBuy().getId());
                    s.markSoonNotified(now);
                }
            }
            return due.size();
        });
        return sent == null ? 0 : sent;
    }
}
