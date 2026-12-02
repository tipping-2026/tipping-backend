package com.tipping.payment.service;

import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.participation.repository.ParticipationRepository;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 결제 기한(10분) 만료: 매초 SEATED이고 기한이 지난 참여의 자리를 반납한다 (U-09).
// PG 장애 중에는 기한이 멈춰 있으므로 건너뛴다(복구 때 PgHealthMonitor가 멈춘 시간만큼 기한을 민다).
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentExpiryScheduler {

    private static final int BATCH = 200;

    private final ParticipationRepository participationRepository;
    private final PaymentService paymentService;
    private final PgHealthMonitor pgHealthMonitor;

    @Scheduled(fixedDelayString = "${tipping.payment.expiry-interval-ms:1000}")
    public void expireDue() {
        if (!pgHealthMonitor.isAvailable()) {
            return;
        }
        for (Participation p : participationRepository.findByStatusAndPayDeadlineBefore(ParticipationStatus.SEATED,
                LocalDateTime.now(), PageRequest.of(0, BATCH))) {
            try {
                paymentService.expire(p.getId());
            } catch (RuntimeException e) {
                log.error("결제 만료 처리 실패(다음 주기에 다시): 참여 {}", p.getId(), e);
            }
        }
    }
}
