package com.tipping.participation.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tipping.auth.repository.AccountRepository;
import com.tipping.global.exception.BusinessException;
import com.tipping.global.exception.CommonErrorCode;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.groupbuy.service.GroupBuyErrorCode;
import com.tipping.participation.dto.EnqueueResult;
import com.tipping.participation.dto.JoinResponse;
import com.tipping.participation.dto.ParticipationDetailResponse;
import com.tipping.participation.dto.PositionResponse;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.participation.repository.ParticipationRepository;
import com.tipping.participation.repository.WaitingQueueRepository;
import com.tipping.payment.service.PaymentMethodRegistry;
import com.tipping.payment.service.PgHealthMonitor;
import com.tipping.push.service.StatusEventBus;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

// 참여하기 흐름 (QA-2 C Redis 대기열 + DB 자리)
// 1. JoinPolicy.check → 2. Redis Lua 한 번(계정당 1건·순번·자리 차감)
// 3. 자리를 받았으면 decreaseSeat + groupBuy.join으로 만든 Participation 저장(한 트랜잭션) → 4. 실패하면 Redis 자리를 되돌림(R1)
// 끝난 참여(실패·취소)는 행과 결제 작업 기록을 남기고, 같은 공구에 다시 참여하면 맨 뒤에 새 순번으로 서서 새 참여 행을 만든다.
// 자리 반납(포기·만료·결제 실패·취소)은 releaseSeat 하나로 모인다: DB 자리 +1 → 맨 앞 대기자에게 자리 넘김(admitNext) → 입장 워커.
@Slf4j
@Service
@RequiredArgsConstructor
public class ParticipationService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final long WINDOW_SECONDS = 600;

    private final JoinPolicy joinPolicy;
    private final WaitingQueueRepository waitingQueueRepository;
    private final ParticipationRepository participationRepository;
    private final GroupBuyRepository groupBuyRepository;
    private final AccountRepository accountRepository;
    private final AdmissionWorker admissionWorker;
    private final PaymentMethodRegistry paymentMethodRegistry;
    private final PgHealthMonitor pgHealthMonitor;
    private final StatusEventBus statusEventBus;
    private final TransactionTemplate transactionTemplate;

    public JoinResponse join(Long accountId, Long groupBuyId) {
        GroupBuy groupBuy = groupBuyRepository.findById(groupBuyId)
                .orElseThrow(() -> new BusinessException(GroupBuyErrorCode.GROUPBUY_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now();
        joinPolicy.check(accountId, groupBuy, now);

        EnqueueResult result = enqueue(accountId, groupBuy, null);

        if (result.alreadyJoined()) {
            ParticipationStatus status = queueEntryStatus(groupBuyId, accountId, result.queueNo());
            if (!status.isEnded()) {
                return new JoinResponse(result.queueNo(), status, status == ParticipationStatus.WAITING ? -1 : 0);
            }

            // 동시 재참여가 있으면 그 요청이 받은 새 순번을 그대로 쓴다.
            result = enqueue(accountId, groupBuy, result.queueNo());
            if (result.alreadyJoined()) {
                status = queueEntryStatus(groupBuyId, accountId, result.queueNo());
                return new JoinResponse(result.queueNo(), status, status == ParticipationStatus.WAITING ? -1 : 0);
            }
        }
        if (!result.seated()) {
            return new JoinResponse(result.queueNo(), ParticipationStatus.WAITING, -1);
        }

        long queueNo = result.queueNo();
        try {
            transactionTemplate.executeWithoutResult(tx -> {
                if (groupBuyRepository.decreaseSeat(groupBuyId) == 0) {
                    throw new BusinessException(CommonErrorCode.INTERNAL_ERROR);
                }
                // 참여는 공구가 만든다. 계정은 참조만 얻고(조회 없음), 공구의 참여 목록은 읽지 않는다.
                Participation participation = groupBuy.join(accountRepository.getReferenceById(accountId), queueNo);
                participation.seat(now);
                participationRepository.save(participation);
            });
        } catch (RuntimeException e) {
            waitingQueueRepository.restoreSeat(groupBuyId);
            waitingQueueRepository.remove(groupBuyId, accountId);
            throw e;
        }
        return new JoinResponse(queueNo, ParticipationStatus.SEATED, 0);
    }

    private EnqueueResult enqueue(Long accountId, GroupBuy groupBuy, Long endedQueueNo) {
        Long groupBuyId = groupBuy.getId();
        try {
            if (endedQueueNo != null) {
                waitingQueueRepository.removeEnded(groupBuyId, accountId, endedQueueNo);
            }
            return waitingQueueRepository.enqueue(groupBuyId, accountId, groupBuy.getCapacity());
        } catch (DataAccessException e) {
            BusinessException unavailable = new BusinessException(ParticipationErrorCode.QUEUE_UNAVAILABLE);
            unavailable.initCause(e);
            throw unavailable;
        }
    }

    private ParticipationStatus queueEntryStatus(Long groupBuyId, Long accountId, long queueNo) {
        return participationRepository.findQueueEntryStatus(groupBuyId, accountId, queueNo)
                .orElse(ParticipationStatus.WAITING);
    }

    public PositionResponse getPosition(Long accountId, Long groupBuyId) {
        Long queueNo = waitingQueueRepository.findQueueNo(groupBuyId, accountId);
        if (queueNo == null) {
            throw new BusinessException(ParticipationErrorCode.NOT_IN_QUEUE);
        }
        GroupBuy groupBuy = groupBuyRepository.findById(groupBuyId)
                .orElseThrow(() -> new BusinessException(GroupBuyErrorCode.GROUPBUY_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now();
        // 지금 줄 항목(순번)의 참여. 끝난 참여가 있어도 다시 줄을 섰으면 그 새 항목을 본다.
        Optional<Participation> participation = participationRepository
                .findByGroupBuyIdAndAccountIdAndQueueNo(groupBuyId, accountId, queueNo);
        if (participation.isPresent()) {
            Participation p = participation.get();
            boolean seated = p.getStatus() == ParticipationStatus.SEATED;
            return new PositionResponse(p.getId(), queueNo, 0, p.getStatus(), 0,
                    seated ? p.getPayDeadline() : null, seated && !pgHealthMonitor.isAvailable(),
                    groupBuy.statusAt(now), groupBuy.getRemainingSeats(), now);
        }
        // 행이 아직 없다: 대기 중이거나, 자리를 받았고 입장 워커가 확정하는 중(앞 대기자가 없다)
        Long ahead = waitingQueueRepository.waitingRank(groupBuyId, accountId);
        long aheadCount = ahead == null ? 0 : ahead;
        return new PositionResponse(null, queueNo, aheadCount, ParticipationStatus.WAITING,
                estimateWaitSeconds(groupBuyId, aheadCount, now), null, false,
                groupBuy.statusAt(now), groupBuy.getRemainingSeats(), now);
    }

    // 예상 대기 시간: 최근 10분 동안 이 공구에서 승격(대기하다 자리를 받음)된 속도로 (내 앞 대기자 + 나) / 속도.
    // 승격 기록이 없으면 모른다(-1).
    private long estimateWaitSeconds(Long groupBuyId, long aheadCount, LocalDateTime now) {
        long promoted = participationRepository.countByGroupBuyIdAndPromotedAtAfter(groupBuyId, now.minusSeconds(WINDOW_SECONDS));
        if (promoted == 0) {
            return -1;
        }
        return (long) Math.ceil((aheadCount + 1) * (double) WINDOW_SECONDS / promoted);
    }

    // 대기 나가기 (U-08): 대기 중일 때만. 자리를 확보했으면 결제 포기(U-10)를 써야 한다.
    public void leave(Long accountId, Long groupBuyId) {
        Long queueNo = waitingQueueRepository.findQueueNo(groupBuyId, accountId);
        // 줄 항목에 해당하는 참여가 있으면 자리를 확보한 것이다. 줄 항목이 없을 때는 끝나지 않은 참여가 있는 경우만 막는다.
        boolean seated = queueNo == null
                ? participationRepository.findByGroupBuyIdAndAccountId(groupBuyId, accountId)
                        .map(p -> !p.getStatus().isEnded()).orElse(false)
                : participationRepository.findByGroupBuyIdAndAccountIdAndQueueNo(groupBuyId, accountId, queueNo).isPresent();
        if (seated) {
            throw new BusinessException(ParticipationErrorCode.ALREADY_JOINED);
        }
        if (queueNo == null) {
            throw new BusinessException(ParticipationErrorCode.NOT_IN_QUEUE);
        }
        waitingQueueRepository.remove(groupBuyId, accountId);
    }

    // 자리 반납: 포기·만료·결제 실패·취소가 모두 이 메서드로 온다 (R1).
    // 1) 참여 상태를 조건부로 바꾸고(이미 바뀌었으면 아무것도 안 함) DB 자리를 +1 → 2) 같은 트랜잭션이 끝난 뒤
    // Redis 자리는 카운터가 아니라 맨 앞 대기자에게 넘기고(admitNext) → 3) 입장 워커가 그 사람의 참여를 확정한다.
    // 반환: 이번 호출이 반납했으면 true
    public boolean releaseSeat(Long participationId, Collection<ParticipationStatus> from, ParticipationStatus to) {
        Long groupBuyId = transactionTemplate.execute(tx -> {
            Optional<Long> gb = participationRepository.findGroupBuyId(participationId);
            if (gb.isEmpty() || participationRepository.transition(participationId, from, to, LocalDateTime.now()) == 0) {
                return null;
            }
            groupBuyRepository.increaseSeat(gb.get());
            return gb.get();
        });
        if (groupBuyId == null) {
            return false;
        }
        try {
            waitingQueueRepository.admitNext(groupBuyId);
            admissionWorker.admitPending(groupBuyId);
            statusEventBus.groupBuyChanged(groupBuyId);
        } catch (DataAccessException e) {
            // DB는 이미 반납됐다. Redis가 돌아온 뒤 대사(SeatReconciler, 구현 전)가 맞춘다.
            log.error("자리 반납 뒤 Redis 처리 실패: 공구 {}, 참여 {}", groupBuyId, participationId, e);
        }
        return true;
    }

    public boolean releaseSeat(Long participationId, ParticipationStatus from, ParticipationStatus to) {
        return releaseSeat(participationId, EnumSet.of(from), to);
    }

    public List<ParticipationDetailResponse> getMyParticipations(Long accountId) {
        LocalDateTime now = LocalDateTime.now();
        return participationRepository.findByAccountIdOrderByIdDesc(accountId).stream()
                .map(p -> toDetail(p, now)).toList();
    }

    public ParticipationDetailResponse getParticipation(Long accountId, Long participationId) {
        Participation p = participationRepository.findWithGroupBuyByIdAndAccountId(participationId, accountId)
                .orElseThrow(() -> new BusinessException(ParticipationErrorCode.PARTICIPATION_NOT_FOUND));
        return toDetail(p, LocalDateTime.now());
    }

    private ParticipationDetailResponse toDetail(Participation p, LocalDateTime now) {
        GroupBuy g = p.getGroupBuy();
        Long order = p.getConfirmedAt() == null ? null
                : participationRepository.countByGroupBuyIdAndStatusInAndConfirmedAtLessThanEqual(g.getId(),
                        EnumSet.of(ParticipationStatus.PAYMENT_PENDING, ParticipationStatus.CONFIRMED), p.getConfirmedAt());
        boolean canCancel = p.getStatus() == ParticipationStatus.PAYMENT_PENDING && g.isOpen(now);
        return new ParticipationDetailResponse(p.getId(), g.getId(), g.getName(), g.statusAt(now), g.getCloseAt(), p.getStatus(),
                p.isRefunded(), p.getQueueNo(), order, g.getCapacity(), p.getAmount(), p.getMethodCode(),
                p.getMethodCode() == null ? null : paymentMethodRegistry.get(p.getMethodCode()).name(),
                readValues(p.getInputValues()), p.getStatus() == ParticipationStatus.SEATED ? p.getPayDeadline() : null,
                canCancel, p.getUpdatedAt());
    }

    private Map<String, String> readValues(String json) {
        try {
            return json == null ? Map.of() : JSON.readValue(json, new TypeReference<>() { });
        } catch (Exception e) {
            return Map.of();
        }
    }
}
