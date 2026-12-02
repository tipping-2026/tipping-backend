package com.tipping.participation.service;

import com.tipping.auth.repository.AccountRepository;
import com.tipping.global.exception.BusinessException;
import com.tipping.global.exception.CommonErrorCode;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.groupbuy.service.GroupBuyErrorCode;
import com.tipping.participation.dto.EnqueueResult;
import com.tipping.participation.dto.JoinResponse;
import com.tipping.participation.dto.PositionResponse;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.participation.repository.ParticipationRepository;
import com.tipping.participation.repository.WaitingQueueRepository;
import java.time.LocalDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

// 참여하기 흐름 (QA-2 C Redis 대기열 + DB 자리)
// 1. JoinPolicy.check → 2. Redis Lua 한 번(계정당 1건·순번·자리 차감)
// 3. 자리를 받았으면 decreaseSeat + groupBuy.join으로 만든 Participation 저장(한 트랜잭션) → 4. 실패하면 Redis 자리를 되돌림(R1)
@Service
@RequiredArgsConstructor
public class ParticipationService {

    private final JoinPolicy joinPolicy;
    private final WaitingQueueRepository waitingQueueRepository;
    private final ParticipationRepository participationRepository;
    private final GroupBuyRepository groupBuyRepository;
    private final AccountRepository accountRepository;
    private final TransactionTemplate transactionTemplate;

    public JoinResponse join(Long accountId, Long groupBuyId) {
        GroupBuy groupBuy = groupBuyRepository.findById(groupBuyId)
                .orElseThrow(() -> new BusinessException(GroupBuyErrorCode.GROUPBUY_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now();
        joinPolicy.check(accountId, groupBuy, now);

        EnqueueResult result;
        try {
            result = waitingQueueRepository.enqueue(groupBuyId, accountId, groupBuy.getCapacity());
        } catch (DataAccessException e) {
            throw new BusinessException(ParticipationErrorCode.QUEUE_UNAVAILABLE);
        }

        // 다시 눌러도 기존 순번을 그대로 돌려준다 (멱등)
        if (result.alreadyJoined()) {
            ParticipationStatus status = participationRepository.findByGroupBuyIdAndAccountId(groupBuyId, accountId)
                    .map(Participation::getStatus).orElse(ParticipationStatus.WAITING);
            return new JoinResponse(result.queueNo(), status, status == ParticipationStatus.WAITING ? -1 : 0);
        }
        if (!result.seated()) {
            return new JoinResponse(result.queueNo(), ParticipationStatus.WAITING, -1);
        }

        try {
            transactionTemplate.executeWithoutResult(tx -> {
                if (groupBuyRepository.decreaseSeat(groupBuyId) == 0) {
                    throw new BusinessException(CommonErrorCode.INTERNAL_ERROR);
                }
                // 참여는 공구가 만든다. 계정은 참조만 얻고(조회 없음), 공구의 참여 목록은 읽지 않는다.
                Participation participation = groupBuy.join(accountRepository.getReferenceById(accountId), result.queueNo());
                participation.seat(now);
                participationRepository.save(participation);
            });
        } catch (RuntimeException e) {
            waitingQueueRepository.restoreSeat(groupBuyId);
            waitingQueueRepository.remove(groupBuyId, accountId);
            throw e;
        }
        return new JoinResponse(result.queueNo(), ParticipationStatus.SEATED, 0);
    }

    public PositionResponse getPosition(Long accountId, Long groupBuyId) {
        Long queueNo = waitingQueueRepository.findQueueNo(groupBuyId, accountId);
        Long rank = waitingQueueRepository.rank(groupBuyId, accountId);
        if (queueNo == null || rank == null) {
            throw new BusinessException(ParticipationErrorCode.NOT_IN_QUEUE);
        }
        ParticipationStatus status = participationRepository.findByGroupBuyIdAndAccountId(groupBuyId, accountId)
                .map(Participation::getStatus).orElse(ParticipationStatus.WAITING);
        return new PositionResponse(queueNo, rank, status);
    }

    // 대기 나가기 (U-08): 대기 중일 때만. 자리를 확보했으면 결제 포기(U-10)를 써야 한다.
    public void leave(Long accountId, Long groupBuyId) {
        Optional<Participation> seated = participationRepository.findByGroupBuyIdAndAccountId(groupBuyId, accountId);
        if (seated.isPresent()) {
            throw new BusinessException(ParticipationErrorCode.ALREADY_JOINED);
        }
        if (waitingQueueRepository.findQueueNo(groupBuyId, accountId) == null) {
            throw new BusinessException(ParticipationErrorCode.NOT_IN_QUEUE);
        }
        waitingQueueRepository.remove(groupBuyId, accountId);
    }
}
