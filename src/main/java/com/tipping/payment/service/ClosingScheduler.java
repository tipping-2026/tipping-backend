package com.tipping.payment.service;

import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.entity.GroupBuyStatus;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.participation.repository.ParticipationRepository;
import com.tipping.payment.entity.CaptureJob;
import com.tipping.payment.entity.PaymentResult;
import com.tipping.payment.entity.ReleaseJob;
import com.tipping.payment.repository.PaymentJobRepository;
import com.tipping.push.service.NotificationService;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

// 마감 일괄 처리 (QA-3). 몇 초마다 마감 시각(closeAt, 관리자 입력)이 지난 공구를 처리한다.
// 1) 시작: 목표 이상이면 성사 → 참여마다 CaptureJob, 미달이면 무산 → ReleaseJob. 아직 결제 중(SEATED)인 참여는 접는다.
// 2) 종료: 확정·환불 작업이 모두 끝나면 공구 상태를 SUCCEEDED / FAILED로 바꾸고 알림을 남긴다.
// 실제 PG 호출은 PaymentJobWorker가 한다(끊겨도 작업 행이 남아 이어서 처리된다).
@Slf4j
@Component
@RequiredArgsConstructor
public class ClosingScheduler {

    private static final EnumSet<PaymentResult> UNFINISHED =
            EnumSet.of(PaymentResult.PENDING, PaymentResult.SENT, PaymentResult.UNKNOWN);

    private final GroupBuyRepository groupBuyRepository;
    private final ParticipationRepository participationRepository;
    private final PaymentJobRepository paymentJobRepository;
    private final PaymentService paymentService;
    private final NotificationService notificationService;
    private final TransactionTemplate transactionTemplate;

    @Scheduled(fixedDelayString = "${tipping.payment.closing-interval-ms:3000}")
    public void closeDue() {
        for (Long id : groupBuyRepository.findIdsDueForClosing(LocalDateTime.now())) {
            try {
                startClosing(id);
            } catch (RuntimeException e) {
                log.error("마감 시작 실패(다음 주기에 다시): 공구 {}", id, e);
            }
        }
        for (Long id : groupBuyRepository.findIdsClosingInProgress()) {
            try {
                finishClosing(id);
            } catch (RuntimeException e) {
                log.error("마감 종료 확인 실패(다음 주기에 다시): 공구 {}", id, e);
            }
        }
    }

    public void startClosing(Long groupBuyId) {
        List<Long> foldedIds = transactionTemplate.execute(tx -> {
            GroupBuy groupBuy = groupBuyRepository.findByIdForUpdate(groupBuyId).orElseThrow();
            if (groupBuy.getClosingResult() != null) {
                return null;
            }
            List<Participation> held = participationRepository.findByGroupBuyIdAndStatus(groupBuyId,
                    ParticipationStatus.PAYMENT_PENDING);
            boolean succeeded = held.size() >= groupBuy.getTargetCount();
            groupBuy.startClosing(succeeded);
            for (Participation p : held) {
                paymentJobRepository.save(succeeded ? CaptureJob.create(p, p.getMethodCode())
                        : ReleaseJob.create(p, p.getMethodCode()));
            }
            // 결제 중이던 참여는 마감과 함께 접는다 (자리를 돌려주지 않는다: 모집이 끝났다)
            List<Long> folded = participationRepository.findByGroupBuyIdAndStatus(groupBuyId, ParticipationStatus.SEATED)
                    .stream().map(Participation::getId).toList();
            for (Long id : folded) {
                participationRepository.transition(id, EnumSet.of(ParticipationStatus.SEATED),
                        ParticipationStatus.FAILED, LocalDateTime.now());
            }
            return folded;
        });
        if (foldedIds != null) {
            foldedIds.forEach(paymentService::abandonHold);
        }
    }

    public void finishClosing(Long groupBuyId) {
        transactionTemplate.executeWithoutResult(tx -> {
            if (paymentJobRepository.countClosingJobs(groupBuyId, UNFINISHED) > 0) {
                return;
            }
            GroupBuy groupBuy = groupBuyRepository.findByIdForUpdate(groupBuyId).orElseThrow();
            if (groupBuy.getClosedAt() != null) {
                return;
            }
            groupBuy.finishClosing(LocalDateTime.now());
            boolean succeeded = groupBuy.getClosingResult() == GroupBuyStatus.SUCCEEDED;
            List<Participation> targets = participationRepository.findByGroupBuyIdAndStatus(groupBuyId,
                    succeeded ? ParticipationStatus.CONFIRMED : ParticipationStatus.CANCELED);
            for (Participation p : targets) {
                if (succeeded || p.isRefunded()) {
                    notificationService.notify(p.getAccount().getId(), succeeded ? "GROUPBUY_SUCCEEDED" : "GROUPBUY_FAILED",
                            succeeded ? "공동구매가 성사되어 결제가 확정되었습니다: " + groupBuy.getName()
                                    : "목표 인원에 못 미쳐 공동구매가 무산되었습니다. 결제 보류를 해제했습니다: " + groupBuy.getName(),
                            groupBuyId);
                }
            }
        });
    }
}
