package com.tipping.participation.service;

import com.tipping.auth.repository.AccountRepository;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.repository.ParticipationRepository;
import com.tipping.participation.repository.WaitingQueueRepository;
import com.tipping.push.service.NotificationService;
import com.tipping.push.service.StatusEventBus;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

// 입장 워커 (U-07): 반납된 자리를 받은 대기자(admitted 목록)에게 DB 확정을 해 준다.
// 반납 직후 바로 한 번 돌고(ParticipationService.releaseSeat), 놓친 것은 1초마다 다시 돈다 (재시작·일시 오류 복구).
// 자리는 Redis admitNext.lua가 이미 맨 앞 대기자에게 넘겼으므로 새로 줄 선 사람이 새치기할 수 없다.
@Slf4j
@Component
@RequiredArgsConstructor
public class AdmissionWorker {

    private final WaitingQueueRepository waitingQueueRepository;
    private final GroupBuyRepository groupBuyRepository;
    private final ParticipationRepository participationRepository;
    private final AccountRepository accountRepository;
    private final NotificationService notificationService;
    private final StatusEventBus statusEventBus;
    private final TransactionTemplate transactionTemplate;

    @Scheduled(fixedDelayString = "${tipping.admission.interval-ms:1000}")
    public void admitPending() {
        try {
            for (Long groupBuyId : waitingQueueRepository.groupBuysWithAdmitted()) {
                admitPending(groupBuyId);
            }
        } catch (DataAccessException e) {
            log.warn("입장 워커: Redis 접근 실패, 다음 주기에 다시 한다", e);
        }
    }

    // 공구 하나의 자리 받은 사람들을 DB에 확정한다. 모집이 끝난 공구는 건드리지 않는다.
    public void admitPending(Long groupBuyId) {
        while (groupBuyRepository.findById(groupBuyId).map(g -> g.isOpen(LocalDateTime.now())).orElse(false)) {
            Long accountId = waitingQueueRepository.popAdmitted(groupBuyId);
            if (accountId == null) {
                return;
            }
            try {
                seat(groupBuyId, accountId);
            } catch (DataIntegrityViolationException e) {
                // 이미 참여 행이 있는 사람이다. 자리는 다음 대기자에게 넘긴다.
                log.warn("입장 워커: 이미 참여가 있는 계정 {} (공구 {})", accountId, groupBuyId, e);
                waitingQueueRepository.admitNext(groupBuyId);
            } catch (RuntimeException e) {
                log.warn("입장 워커: 자리 확정 실패, 다음 주기에 다시 한다 (공구 {}, 계정 {})", groupBuyId, accountId, e);
                waitingQueueRepository.pushBackAdmitted(groupBuyId, accountId);
                return;
            }
        }
    }

    private void seat(Long groupBuyId, Long accountId) {
        Long queueNo = waitingQueueRepository.findQueueNo(groupBuyId, accountId);
        if (queueNo == null) {
            // 자리를 받은 뒤 줄에서 사라졌다(대기 나가기와 겹침). 자리를 다음 사람에게 넘긴다.
            waitingQueueRepository.admitNext(groupBuyId);
            return;
        }
        transactionTemplate.executeWithoutResult(tx -> {
            if (groupBuyRepository.decreaseSeat(groupBuyId) == 0) {
                throw new IllegalStateException("DB에 남은 자리가 없다: 공구 " + groupBuyId);
            }
            GroupBuy groupBuy = groupBuyRepository.findById(groupBuyId).orElseThrow();
            Participation participation = groupBuy.join(accountRepository.getReferenceById(accountId), queueNo);
            LocalDateTime now = LocalDateTime.now();
            participation.seat(now);
            participation.markPromoted(now);
            participationRepository.save(participation);
            statusEventBus.participationChanged(accountId, participation.getId(), participation.getStatus());
            notificationService.notify(accountId, "SEATED",
                    "차례가 되어 자리를 확보했습니다. 10분 안에 결제해 주세요: " + groupBuy.getName(), groupBuyId);
        });
    }
}
