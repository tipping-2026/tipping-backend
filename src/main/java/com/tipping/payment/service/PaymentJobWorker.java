package com.tipping.payment.service;

import com.tipping.payment.entity.PaymentJob;
import com.tipping.payment.repository.PaymentJobRepository;
import java.time.LocalDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

// 결제 작업자 (QA-3). 스케줄 메서드 둘이 각자 스레드에서 돈다(scheduling 풀 2개 이상).
// 흐름: 짧은 트랜잭션에서 SKIP LOCKED로 작업을 집고 → 트랜잭션 밖에서 PG 호출(합계 초당 20건) → 결과를 기록하고 도메인에 적용.
// - pollAndRun: 확정·해제 작업 실행 (마감 일괄 처리)
// - requeryUnknown: 결과 모름 먼저 재조회, 작업자가 죽어 SENT에 남은 것, 콜백이 5초 안에 안 온 보류 재조회
@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentJobWorker {

    private static final int BATCH = 20;

    private final PaymentJobRepository paymentJobRepository;
    private final PaymentMethodRegistry paymentMethodRegistry;
    private final PaymentService paymentService;
    private final PgRateLimiter pgRateLimiter;
    private final TransactionTemplate transactionTemplate;

    @Scheduled(fixedDelayString = "${tipping.payment.worker-interval-ms:500}")
    public void pollAndRun() {
        List<Long> ids = transactionTemplate.execute(tx -> {
            LocalDateTime now = LocalDateTime.now();
            return paymentJobRepository.lockNextPending(now, BATCH).stream().map(job -> {
                job.markSent(now);
                return job.getId();
            }).toList();
        });
        process(ids, false);
    }

    @Scheduled(fixedDelayString = "${tipping.payment.worker-interval-ms:500}")
    public void requeryUnknown() {
        List<Long> ids = transactionTemplate.execute(tx -> {
            LocalDateTime now = LocalDateTime.now();
            return paymentJobRepository.lockNeedingRequery(now.minusSeconds(2), now.minusSeconds(30),
                    now.minusSeconds(5), now.minusSeconds(5), BATCH).stream().map(job -> {
                job.markChecked(now);
                return job.getId();
            }).toList();
        });
        process(ids, true);
    }

    private void process(List<Long> ids, boolean requery) {
        for (Long id : ids) {
            try {
                pgRateLimiter.acquire();
                PaymentJob job = paymentJobRepository.findWithParticipationById(id).orElse(null);
                if (job == null) {
                    continue;
                }
                PaymentMethod method = paymentMethodRegistry.get(job.getMethodCode());
                if (requery) {
                    method.requery(job);
                } else {
                    method.execute(job);
                }
                paymentService.applyJobResult(id);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                log.error("결제 작업 처리 실패(다음 주기에 다시): 작업 {}", id, e);
            }
        }
    }
}
