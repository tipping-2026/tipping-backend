package com.tipping.payment.service;

import com.tipping.participation.repository.ParticipationRepository;
import com.tipping.payment.client.PgClient;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

// 결제대행사 장애 판정과 복구 인지 (헬스 체크 10초, U-09).
// 장애 중에는 [결제하기]를 막고 결제 10분 제한을 멈춘다. 만료는 멈춘 시간을 뺀 기한이다:
// 복구될 때 SEATED 참여의 결제 기한을 장애로 멈춘 시간만큼 뒤로 민다.
@Slf4j
@Component
@RequiredArgsConstructor
public class PgHealthMonitor {

    private final PgClient pgClient;
    private final ParticipationRepository participationRepository;
    private final TransactionTemplate transactionTemplate;

    private volatile boolean available = true;
    private volatile LocalDateTime unavailableSince;

    public boolean isAvailable() {
        return available;
    }

    @Scheduled(fixedDelayString = "${tipping.pg.health-interval-ms:10000}")
    public void check() {
        if (pgClient.isHealthy()) {
            markRecovered();
        } else {
            markFailure();
        }
    }

    public synchronized void markFailure() {
        markFailure(LocalDateTime.now());
    }

    public synchronized void markFailure(LocalDateTime at) {
        if (available) {
            available = false;
            unavailableSince = at;
            log.warn("결제대행사 장애로 판정: 결제 진입을 막고 결제 기한을 멈춘다");
        }
    }

    public synchronized void markRecovered() {
        markRecovered(LocalDateTime.now());
    }

    public synchronized void markRecovered(LocalDateTime at) {
        if (!available) {
            LocalDateTime since = unavailableSince;
            Integer extended = transactionTemplate.execute(tx -> participationRepository.extendPayDeadlines(since, at));
            available = true;
            unavailableSince = null;
            log.info("결제대행사 복구: 결제 기한 {}건을 멈춘 시간만큼 뒤로 밀었다", extended);
        }
    }
}
