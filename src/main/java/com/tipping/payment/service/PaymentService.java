package com.tipping.payment.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tipping.global.exception.BusinessException;
import com.tipping.global.exception.CommonErrorCode;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.service.GroupBuyService;
import com.tipping.itemtype.service.ItemTypeRegistry;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.participation.repository.ParticipationRepository;
import com.tipping.participation.service.ParticipationErrorCode;
import com.tipping.participation.service.ParticipationService;
import com.tipping.payment.client.PgProperties;
import com.tipping.payment.client.PgSignature;
import com.tipping.payment.dto.PaymentHoldRequest;
import com.tipping.payment.dto.PaymentHoldResponse;
import com.tipping.payment.dto.PaymentPhase;
import com.tipping.payment.dto.PaymentResultResponse;
import com.tipping.payment.dto.PgCallbackRequest;
import com.tipping.payment.entity.CaptureJob;
import com.tipping.payment.entity.HoldJob;
import com.tipping.payment.entity.PaymentJob;
import com.tipping.payment.entity.PaymentResult;
import com.tipping.payment.entity.ReleaseJob;
import com.tipping.payment.repository.PaymentJobRepository;
import com.tipping.push.service.NotificationService;
import com.tipping.push.service.StatusEventBus;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

// 결제 흐름 (QA-3). 이 클래스는 PG를 직접 부르지 않는다: 결제창 주소를 만들고(U-09), 콜백·작업 결과를 받아
// 참여 상태를 조건부로 바꾼다. PG 호출은 PaymentJobWorker가 트랜잭션 밖에서 한다.
// 트랜잭션은 TransactionTemplate으로 짧게 잡고, 자리 반납 뒤 Redis 처리는 커밋 뒤에 한다.
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final String FAIL_INJECTED = "INJECTED_FAILURE";

    private final ParticipationRepository participationRepository;
    private final PaymentJobRepository paymentJobRepository;
    private final ParticipationService participationService;
    private final GroupBuyService groupBuyService;
    private final PaymentMethodRegistry paymentMethodRegistry;
    private final ItemTypeRegistry itemTypeRegistry;
    private final PgHealthMonitor pgHealthMonitor;
    private final PgProperties pgProperties;
    private final PgSignature pgSignature;
    private final NotificationService notificationService;
    private final StatusEventBus statusEventBus;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    // U-09 결제하기: 보류 작업 행 + 서명된 결제창 주소. 같은 참여에서 다시 누르면 같은 작업·같은 주소(멱등).
    public PaymentHoldResponse requestHold(Long accountId, Long participationId, PaymentHoldRequest req) {
        return transactionTemplate.execute(tx -> {
            Participation p = findOwned(accountId, participationId);
            if (p.getStatus() == ParticipationStatus.PAYMENT_PENDING || p.getStatus() == ParticipationStatus.CONFIRMED) {
                throw new BusinessException(PaymentErrorCode.ALREADY_PAID);
            }
            if (p.getStatus() != ParticipationStatus.SEATED) {
                throw new BusinessException(PaymentErrorCode.NOT_SEATED);
            }
            LocalDateTime now = LocalDateTime.now();
            if (p.getPayDeadline() != null && !p.getPayDeadline().isAfter(now)) {
                throw new BusinessException(PaymentErrorCode.PAYMENT_EXPIRED);
            }
            if (!pgHealthMonitor.isAvailable()) {
                throw new BusinessException(PaymentErrorCode.PG_UNAVAILABLE);
            }
            List<HoldJob> holds = paymentJobRepository.findHoldJobs(participationId);
            HoldJob job = holds.stream().filter(h -> !h.isFinished()).findFirst().orElse(null);
            if (job == null) {
                paymentMethodRegistry.get(req.methodCode());
                GroupBuy groupBuy = p.getGroupBuy();
                itemTypeRegistry.get(groupBuy.getItemTypeCode()).validateParticipantInput(req.inputValues());
                p.startPayment(req.methodCode(), toJson(req.inputValues()), groupBuy.getPrice());
                job = paymentJobRepository.save(HoldJob.create(p, req.methodCode(), holds.size() + 1));
                p.assignHoldKey(job.getIdempotencyKey());
            }
            return new PaymentHoldResponse(job.getIdempotencyKey(), windowUrl(p, job), p.getPayDeadline());
        });
    }

    // P-01 결제창 결과 (서버 간 콜백). 서명이 유일한 인증이다. 중복·늦은 콜백도 200으로 받는다.
    public void recordHoldResult(byte[] rawBody, String signature) {
        if (!pgSignature.verify(rawBody, signature)) {
            throw new BusinessException(PaymentErrorCode.INVALID_SIGNATURE);
        }
        PgCallbackRequest req;
        try {
            req = objectMapper.readValue(rawBody, PgCallbackRequest.class);
        } catch (java.io.IOException e) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        PaymentJob job = paymentJobRepository.findWithParticipationByIdempotencyKey(String.valueOf(req.idempotencyKey()))
                .orElseThrow(() -> new BusinessException(PaymentErrorCode.UNKNOWN_ORDER));
        Long participationId = job.getParticipation().getId();
        if (!(job instanceof HoldJob) || !participationId.equals(req.participationId())) {
            throw new BusinessException(PaymentErrorCode.UNKNOWN_ORDER);
        }
        PaymentResult result = "SUCCESS".equals(req.result()) ? PaymentResult.SUCCESS : PaymentResult.FAIL;
        transactionTemplate.executeWithoutResult(tx -> paymentJobRepository.findById(job.getId()).orElseThrow()
                .record(result, req.pgTxId(), req.failCode(), req.message(), LocalDateTime.now()));
        applyHoldResult(participationId, result, req.pgTxId());
    }

    // U-10 결제 포기: 자리를 바로 반납한다
    public void giveUp(Long accountId, Long participationId) {
        transactionTemplate.executeWithoutResult(tx -> findOwned(accountId, participationId));
        if (!participationService.releaseSeat(participationId, ParticipationStatus.SEATED, ParticipationStatus.CANCELED)) {
            throw new BusinessException(PaymentErrorCode.NOT_SEATED);
        }
        abandonHold(participationId);
        publishChanged(participationId);
    }

    // 결제 기한(10분) 만료. PaymentExpiryScheduler가 부른다.
    public void expire(Long participationId) {
        if (participationService.releaseSeat(participationId, ParticipationStatus.SEATED, ParticipationStatus.FAILED)) {
            abandonHold(participationId);
            notifyParticipant(participationId, "PARTICIPATION_FAILED", "결제 시간(10분)이 지나 자리가 반납되었습니다");
            publishChanged(participationId);
        }
    }

    // U-13 참여 취소: 마감 전, 결제 보류 상태일 때만. 보류를 풀고(ReleaseJob) 자리를 반납한다.
    public void cancel(Long accountId, Long participationId) {
        Participation p = transactionTemplate.execute(tx -> findOwned(accountId, participationId));
        if (p.getStatus() != ParticipationStatus.PAYMENT_PENDING || !p.getGroupBuy().isOpen(LocalDateTime.now())
                || !participationService.releaseSeat(participationId, ParticipationStatus.PAYMENT_PENDING,
                        ParticipationStatus.CANCELED)) {
            throw new BusinessException(PaymentErrorCode.NOT_CANCELABLE);
        }
        createReleaseIfAbsent(participationId);
        notifyParticipant(participationId, "CANCELED", "참여를 취소했습니다. 결제 보류를 해제합니다");
        publishChanged(participationId);
    }

    // U-11 결제 결과 (폴링)
    public PaymentResultResponse getPaymentResult(Long accountId, Long participationId) {
        Participation p = participationRepository.findWithGroupBuyByIdAndAccountId(participationId, accountId)
                .orElseThrow(() -> new BusinessException(ParticipationErrorCode.PARTICIPATION_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now();
        int capacity = p.getGroupBuy().getCapacity();
        HoldJob hold = paymentJobRepository.findHoldJobs(participationId).stream().findFirst().orElse(null);
        return switch (p.getStatus()) {
            case PAYMENT_PENDING, CONFIRMED -> new PaymentResultResponse(participationId, p.getStatus(), PaymentPhase.HELD,
                    confirmedOrder(p), capacity, "결제가 보류되어 참여가 확정되었습니다", false, now);
            case FAILED -> failed(p, hold, capacity, now);
            case CANCELED, LEFT, WAITING -> new PaymentResultResponse(participationId, p.getStatus(), PaymentPhase.FAILED,
                    null, capacity, "참여가 취소되었습니다", false, now);
            case SEATED -> pending(p, hold, capacity, now);
        };
    }

    // 작업자가 확정·해제·조회 결과를 기록한 뒤 도메인 효과(참여 상태, 후처리, 재시도)를 적용한다.
    public void applyJobResult(Long jobId) {
        PaymentJob job = paymentJobRepository.findWithParticipationById(jobId).orElse(null);
        if (job == null) {
            return;
        }
        Long participationId = job.getParticipation().getId();
        PaymentResult status = job.getStatus();
        if (job instanceof HoldJob) {
            if (status == PaymentResult.SUCCESS || status == PaymentResult.FAIL) {
                applyHoldResult(participationId, status, job.getPgTxId());
            }
        } else if (job instanceof CaptureJob) {
            applyClosingResult(job, status, true);
        } else if (job instanceof ReleaseJob) {
            applyClosingResult(job, status, false);
        }
    }

    // 보류 결과 적용. 조건부 전이라 콜백과 재조회가 겹치거나 중복돼도 결과는 하나다.
    private void applyHoldResult(Long participationId, PaymentResult result, String pgTxId) {
        if (result == PaymentResult.SUCCESS) {
            Integer changed = transactionTemplate.execute(tx -> participationRepository.confirmHold(participationId,
                    ParticipationStatus.SEATED, ParticipationStatus.PAYMENT_PENDING, pgTxId, LocalDateTime.now()));
            if (changed != null && changed == 1) {
                notifyConfirmed(participationId);
                publishChanged(participationId);
                return;
            }
            // 이미 만료·포기·취소됐는데 보류가 성공했다(R3): 돈이 잡힌 채 남지 않게 보류를 푼다
            ParticipationStatus current = participationRepository.findById(participationId)
                    .map(Participation::getStatus).orElse(null);
            if (current != ParticipationStatus.PAYMENT_PENDING && current != ParticipationStatus.CONFIRMED) {
                createReleaseIfAbsent(participationId);
            }
        } else if (participationService.releaseSeat(participationId, ParticipationStatus.SEATED,
                ParticipationStatus.FAILED)) {
            notifyParticipant(participationId, "PARTICIPATION_FAILED", "결제가 실패해 자리가 반납되었습니다");
            publishChanged(participationId);
        }
    }

    // 마감 확정(capture)·환불(release) 결과. 일시 실패는 같은 키로 다시 보낸다.
    private void applyClosingResult(PaymentJob job, PaymentResult status, boolean capture) {
        Long participationId = job.getParticipation().getId();
        if (status == PaymentResult.SUCCESS) {
            if (capture) {
                Integer changed = transactionTemplate.execute(tx -> participationRepository.transition(participationId,
                        EnumSet.of(ParticipationStatus.PAYMENT_PENDING), ParticipationStatus.CONFIRMED,
                        LocalDateTime.now()));
                if (changed != null && changed == 1) {
                    groupBuyService.confirmFollowUp(participationId);
                }
            } else {
                transactionTemplate.executeWithoutResult(tx -> participationRepository.refund(participationId,
                        ParticipationStatus.PAYMENT_PENDING, ParticipationStatus.CANCELED, LocalDateTime.now()));
            }
        } else if (status == PaymentResult.FAIL) {
            if (FAIL_INJECTED.equals(job.getFailCode())) {
                long backoff = Math.min(30, 1L << Math.min(job.getAttempts(), 5));
                transactionTemplate.executeWithoutResult(tx -> paymentJobRepository.findById(job.getId()).orElseThrow()
                        .retryAt(LocalDateTime.now().plusSeconds(backoff)));
            } else if (capture) {
                log.error("매입 실패(재시도 안 함): 참여 {} {}", participationId, job.getPgMessage());
                transactionTemplate.executeWithoutResult(tx -> participationRepository.transition(participationId,
                        EnumSet.of(ParticipationStatus.PAYMENT_PENDING), ParticipationStatus.FAILED, LocalDateTime.now()));
            } else {
                log.error("해제 실패(재시도 안 함): 참여 {} {}", participationId, job.getPgMessage());
            }
        }
        if (status == PaymentResult.SUCCESS || status == PaymentResult.FAIL) {
            publishChanged(participationId);
        }
    }

    // 자리를 돌려준 참여의 진행 중 보류 작업을 닫고, 결제창이 아직 열려 있을 수 있으면 해제 작업을 만든다.
    // (해제가 보류보다 먼저 PG에 닿으면 PG가 늦은 보류를 거절한다 — pg-contract 6.4)
    public void abandonHold(Long participationId) {
        Boolean hadInProgress = transactionTemplate.execute(tx -> {
            boolean any = false;
            for (HoldJob hold : paymentJobRepository.findHoldJobs(participationId)) {
                if (!hold.isFinished()) {
                    hold.record(PaymentResult.FAIL, null, "ABANDONED", "참여가 끝나 결제를 닫았다", LocalDateTime.now());
                    any = true;
                }
            }
            return any;
        });
        if (Boolean.TRUE.equals(hadInProgress)) {
            createReleaseIfAbsent(participationId);
        }
    }

    // 보류를 푸는 작업을 한 건만 만든다 (키가 같아 두 번 만들 수 없다)
    public void createReleaseIfAbsent(Long participationId) {
        try {
            transactionTemplate.executeWithoutResult(tx -> {
                Participation p = participationRepository.findById(participationId).orElseThrow();
                if (p.getHoldKey() == null || paymentJobRepository.existsByIdempotencyKey("P" + participationId + "-RELEASE-1")) {
                    return;
                }
                paymentJobRepository.save(ReleaseJob.create(p, p.getMethodCode()));
            });
        } catch (DataIntegrityViolationException e) {
            // 동시에 다른 곳이 먼저 만들었다
        }
    }

    // 내 참여 상태가 바뀌었다고 SSE로 알린다(화면은 이 신호로 다시 조회한다)
    private void publishChanged(Long participationId) {
        transactionTemplate.executeWithoutResult(tx -> participationRepository.findById(participationId)
                .ifPresent(p -> statusEventBus.participationChanged(p.getAccount().getId(), p.getId(), p.getStatus())));
    }

    private Participation findOwned(Long accountId, Long participationId) {
        return participationRepository.findWithGroupBuyByIdAndAccountId(participationId, accountId)
                .orElseThrow(() -> new BusinessException(ParticipationErrorCode.PARTICIPATION_NOT_FOUND));
    }

    private String windowUrl(Participation p, HoldJob job) {
        String returnUrl = pgProperties.getFrontReturnUrl() + "?participationId=" + p.getId();
        String callbackUrl = pgProperties.getCallbackUrl();
        long expiresAt = p.getPayDeadline().atZone(KST).toEpochSecond();
        String sig = pgSignature.signWindow(p.getId(), job.getAmount(), job.getIdempotencyKey(), job.getMethodCode(),
                returnUrl, callbackUrl, expiresAt);
        return pgProperties.getPublicUrl() + "/pay?participationId=" + p.getId() + "&amount=" + job.getAmount()
                + "&idempotencyKey=" + enc(job.getIdempotencyKey()) + "&methodCode=" + enc(job.getMethodCode())
                + "&returnUrl=" + enc(returnUrl) + "&callbackUrl=" + enc(callbackUrl)
                + "&expiresAt=" + expiresAt + "&sig=" + sig;
    }

    private PaymentResultResponse pending(Participation p, HoldJob hold, int capacity, LocalDateTime now) {
        if (hold == null || hold.getStatus() == PaymentResult.PENDING) {
            return new PaymentResultResponse(p.getId(), p.getStatus(), PaymentPhase.AWAITING_WINDOW, null, capacity,
                    "결제 결과를 기다리는 중입니다", false, now);
        }
        // 응답이 없는 상태가 5초 이어지면(결제창 결과 대기 5초 + 이 5초 = 10초) 지연 안내로 바꾼다 (U-11)
        boolean delayed = hold.getUnknownSince() != null && !hold.getUnknownSince().plusSeconds(5).isAfter(now);
        return new PaymentResultResponse(p.getId(), p.getStatus(),
                delayed ? PaymentPhase.DELAYED : PaymentPhase.CONFIRMING, null, capacity,
                delayed ? "확인이 지연되고 있습니다. 다시 결제하지 마세요" : "결제 확인 중입니다", false, now);
    }

    private PaymentResultResponse failed(Participation p, HoldJob hold, int capacity, LocalDateTime now) {
        boolean holdFailed = hold != null && hold.getStatus() == PaymentResult.FAIL && !"ABANDONED".equals(hold.getFailCode());
        return holdFailed
                ? new PaymentResultResponse(p.getId(), p.getStatus(), PaymentPhase.FAILED, null, capacity,
                        "결제에 실패했습니다. 자리는 반납되었습니다", false, now)
                : new PaymentResultResponse(p.getId(), p.getStatus(), PaymentPhase.EXPIRED, null, capacity,
                        "결제 시간이 지나 자리가 반납되었습니다", false, now);
    }

    private Long confirmedOrder(Participation p) {
        return p.getConfirmedAt() == null ? null
                : participationRepository.countByGroupBuyIdAndStatusInAndConfirmedAtLessThanEqual(p.getGroupBuy().getId(),
                        EnumSet.of(ParticipationStatus.PAYMENT_PENDING, ParticipationStatus.CONFIRMED), p.getConfirmedAt());
    }

    private void notifyConfirmed(Long participationId) {
        Participation p = participationRepository.findWithGroupBuyById(participationId).orElseThrow();
        transactionTemplate.executeWithoutResult(tx -> notificationService.notify(accountIdOf(participationId),
                "PARTICIPATION_CONFIRMED", "참여가 확정되었습니다 (" + p.getGroupBuy().getCapacity() + "명 중 "
                        + confirmedOrder(p) + "번째): " + p.getGroupBuy().getName(), p.getGroupBuy().getId()));
    }

    private void notifyParticipant(Long participationId, String type, String message) {
        transactionTemplate.executeWithoutResult(tx -> notificationService.notify(accountIdOf(participationId), type,
                message, participationRepository.findGroupBuyId(participationId).orElse(null)));
    }

    private Long accountIdOf(Long participationId) {
        return participationRepository.findById(participationId).orElseThrow().getAccount().getId();
    }

    private String toJson(Map<String, String> values) {
        try {
            return JSON.writeValueAsString(values == null ? Map.of() : values);
        } catch (JsonProcessingException e) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
    }

    private static String enc(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
