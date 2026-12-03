package com.tipping.participation.repository;

import com.tipping.participation.dto.EnqueueResult;
import java.util.Set;

// 대기열 (QA-2). 서비스는 이 인터페이스만 안다. 구현은 tipping.queue 설정으로 고른다:
// redis(기본, C안: Lua 한 번) / db(A안: INSERT IGNORE + 조건부 UPDATE, 비교 측정용).
// 두 구현은 같은 의미를 지킨다: 계정당 줄 항목 1건(끝난 참여의 항목은 removeEnded로 치우고 다시 선다), 순번은 늘어나기만 하고 유일, 정원 초과 0, 반납된 자리는 맨 앞 대기자에게.
public interface WaitingQueueRepository {

    // 줄에 서고 순번을 받는다. 자리가 남았으면 차감해서 seated, 이미 줄에 있으면 기존 순번(alreadyJoined)
    EnqueueResult enqueue(Long groupBuyId, Long accountId, int capacity);

    // 내 앞에 있는 대기자 수(0부터). 자리를 못 받은 대기자가 아니면 null
    Long waitingRank(Long groupBuyId, Long accountId);

    // 자리를 못 받은 대기자 수 (관리자 현황 A-04)
    long waitingCount(Long groupBuyId);

    // 내 순번. 줄에 없으면 null
    Long findQueueNo(Long groupBuyId, Long accountId);

    // 줄에서 나간다(대기 나가기, 참여 확정 실패 보상)
    void remove(Long groupBuyId, Long accountId);

    // 끝난 참여(실패·취소)가 남긴 줄 항목만 지운다: 그 계정의 현재 항목이 queueNo일 때만. 다시 참여하면 새 순번을 받는다.
    // 이미 다른 순번으로 다시 섰으면 아무것도 하지 않는다(동시 요청이 새 줄 항목을 지우지 않게).
    void removeEnded(Long groupBuyId, Long accountId, long queueNo);

    // DB 확정이 실패했을 때 남은 자리를 되돌린다 (R1)
    void restoreSeat(Long groupBuyId);

    // 반납된 자리를 맨 앞 대기자에게 넘긴다(새치기 없음). 받은 사람은 입장 워커가 확정할 때까지 admitted로 남는다.
    // 대기자가 없으면 남은 자리가 1 오르고 null
    Long admitNext(Long groupBuyId);

    // 자리를 받고 DB 확정을 기다리는 사람 하나를 꺼낸다. 없으면 null
    Long popAdmitted(Long groupBuyId);

    // DB 확정이 일시 실패하면 맨 앞에 되돌려 다음 주기에 다시 한다
    void pushBackAdmitted(Long groupBuyId, Long accountId);

    // 자리를 받았는데 DB 확정을 못 한 사람이 있는 공구들
    Set<Long> groupBuysWithAdmitted();
}
