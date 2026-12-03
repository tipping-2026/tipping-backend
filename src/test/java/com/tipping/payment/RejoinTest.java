package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.tipping.auth.entity.Account;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.participation.dto.JoinResponse;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

// 끝난 참여(실패·취소) 뒤 다시 참여하기: 진행 중이면 멱등, 끝났으면 맨 뒤에 새로 선다.
// 대기열 구현(Redis·DB)마다 같은 결과여야 해서 RejoinDbQueueTest가 이 클래스를 DB 대기열로도 돈다.
class RejoinTest extends PaymentTestBase {

    private long rows(Account a, GroupBuy g) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM participation WHERE group_buy_id = ? AND account_id = ?",
                Long.class, g.getId(), a.getId());
        return n == null ? 0 : n;
    }

    @Test
    @DisplayName("결제 실패(FAILED) 뒤 다시 참여하면 옛 상태가 아니라 새 순번으로 맨 뒤에 선다. 앞 대기자는 그대로 앞이다")
    void rejoinAfterFailedGoesToBack() {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Account b = account();
        Account c = account();
        Participation first = join(a, g);
        long firstQueueNo = first.getQueueNo();
        participationService.join(b.getId(), g.getId());
        callback(requestHold(a, first).orderId(), first.getId(), "FAIL");
        assertThat(statusOf(first)).isEqualTo(ParticipationStatus.FAILED);
        assertThat(statusOf(b, g)).isEqualTo(ParticipationStatus.SEATED);   // 자리는 맨 앞 대기자 b에게
        participationService.join(c.getId(), g.getId());                    // c도 대기

        JoinResponse again = participationService.join(a.getId(), g.getId());

        assertThat(again.status()).isEqualTo(ParticipationStatus.WAITING);
        assertThat(again.queueNo()).isGreaterThan(firstQueueNo);
        assertThat(participationService.getPosition(a.getId(), g.getId()).aheadCount()).isEqualTo(1);   // c 뒤
        assertThat(participationService.getPosition(c.getId(), g.getId()).aheadCount()).isZero();
        assertThat(statusOf(first)).isEqualTo(ParticipationStatus.FAILED);   // 옛 참여는 기록으로 남는다
        assertThat(participationService.getPosition(a.getId(), g.getId()).status()).isEqualTo(ParticipationStatus.WAITING);
        assertThat(remainingSeats(g)).isZero();
    }

    @Test
    @DisplayName("포기(CANCELED) 뒤 자리가 비어 있으면 다시 참여해 새 참여로 SEATED가 된다. 옛 참여와 결제 작업 기록은 남는다")
    void rejoinAfterGiveUpGetsNewSeatedParticipation() {
        GroupBuy g = groupBuy(2, 1);
        Account a = account();
        Participation first = join(a, g);
        requestHold(a, first);
        paymentService.giveUp(a.getId(), first.getId());
        assertThat(remainingSeats(g)).isEqualTo(2);
        int jobsBefore = jobCount("HOLD");

        JoinResponse again = participationService.join(a.getId(), g.getId());

        assertThat(again.status()).isEqualTo(ParticipationStatus.SEATED);
        assertThat(again.queueNo()).isGreaterThan(first.getQueueNo());
        Participation second = participationRepository.findByGroupBuyIdAndAccountId(g.getId(), a.getId()).orElseThrow();
        assertThat(second.getId()).isNotEqualTo(first.getId());
        assertThat(second.getStatus()).isEqualTo(ParticipationStatus.SEATED);
        assertThat(rows(a, g)).isEqualTo(2);
        assertThat(statusOf(first)).isEqualTo(ParticipationStatus.CANCELED);
        assertThat(jobCount("HOLD")).isEqualTo(jobsBefore);   // 옛 결제 작업은 그대로
        assertThat(paymentJobRepository.findHoldJobs(first.getId())).hasSize(1);
        assertThat(remainingSeats(g)).isEqualTo(1);
        assertThat(redis.opsForValue().get("groupbuy:" + g.getId() + ":seats")).isIn("1", null);

        // 새 참여로 결제까지 간다: 옛 참여의 해제 키와 겹치지 않는다
        callback(requestHold(a, second).orderId(), second.getId(), "SUCCESS");
        assertThat(statusOf(second)).isEqualTo(ParticipationStatus.PAYMENT_PENDING);
    }

    @Test
    @DisplayName("진행 중인 참여(대기·자리 확보·결제 보류)에서 다시 눌러도 같은 순번·같은 상태이고 행은 늘지 않는다 (멱등)")
    void rejoinWhileInProgressIsIdempotent() {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Account b = account();
        Participation p = join(a, g);
        JoinResponse waiting = participationService.join(b.getId(), g.getId());

        JoinResponse seatedAgain = participationService.join(a.getId(), g.getId());
        assertThat(seatedAgain.status()).isEqualTo(ParticipationStatus.SEATED);
        assertThat(seatedAgain.queueNo()).isEqualTo(p.getQueueNo());

        JoinResponse waitingAgain = participationService.join(b.getId(), g.getId());
        assertThat(waitingAgain.status()).isEqualTo(ParticipationStatus.WAITING);
        assertThat(waitingAgain.queueNo()).isEqualTo(waiting.queueNo());

        callback(requestHold(a, p).orderId(), p.getId(), "SUCCESS");
        JoinResponse heldAgain = participationService.join(a.getId(), g.getId());
        assertThat(heldAgain.status()).isEqualTo(ParticipationStatus.PAYMENT_PENDING);
        assertThat(heldAgain.queueNo()).isEqualTo(p.getQueueNo());
        assertThat(rows(a, g)).isEqualTo(1);
    }

    @Test
    @DisplayName("다시 선 사람은 앞 대기자 다음에 자리를 받는다: 정원 초과 0, 새치기 없음 (R1)")
    void rejoinedWaiterIsPromotedInOrder() {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Account b = account();
        Account c = account();
        Participation first = join(a, g);
        participationService.join(b.getId(), g.getId());
        paymentService.giveUp(a.getId(), first.getId());   // b가 자리를 받는다
        participationService.join(c.getId(), g.getId());   // c 대기
        participationService.join(a.getId(), g.getId());   // a 다시 대기(c 뒤)
        Participation bp = participationRepository.findByGroupBuyIdAndAccountId(g.getId(), b.getId()).orElseThrow();

        paymentService.giveUp(b.getId(), bp.getId());

        assertThat(statusOf(c, g)).isEqualTo(ParticipationStatus.SEATED);
        assertThat(participationService.getPosition(a.getId(), g.getId()).aheadCount()).isZero();
        assertThat(participationService.getPosition(a.getId(), g.getId()).status()).isEqualTo(ParticipationStatus.WAITING);
        assertThat(remainingSeats(g)).isZero();

        Participation cp = participationRepository.findByGroupBuyIdAndAccountId(g.getId(), c.getId()).orElseThrow();
        paymentService.giveUp(c.getId(), cp.getId());
        Participation second = participationRepository.findByGroupBuyIdAndAccountId(g.getId(), a.getId()).orElseThrow();
        assertThat(second.getId()).isNotEqualTo(first.getId());
        assertThat(second.getStatus()).isEqualTo(ParticipationStatus.SEATED);
        assertThat(remainingSeats(g)).isZero();
    }

    @Test
    @DisplayName("끝난 참여 뒤 다시 선 대기자는 대기 나가기를 할 수 있고, 나간 뒤 또 서면 새 순번이다")
    void rejoinedWaiterCanLeave() {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Account b = account();
        Participation first = join(a, g);
        participationService.join(b.getId(), g.getId());
        paymentService.giveUp(a.getId(), first.getId());
        JoinResponse waiting = participationService.join(a.getId(), g.getId());
        assertThat(waiting.status()).isEqualTo(ParticipationStatus.WAITING);

        participationService.leave(a.getId(), g.getId());

        JoinResponse third = participationService.join(a.getId(), g.getId());
        assertThat(third.status()).isEqualTo(ParticipationStatus.WAITING);
        assertThat(third.queueNo()).isGreaterThan(waiting.queueNo());
    }

    @RepeatedTest(8)
    @DisplayName("끝난 참여 뒤 같은 계정이 동시에 여러 번 눌러도 새 줄 항목은 하나이고 모두 같은 순번을 받는다")
    void concurrentRejoinCreatesOneEntry() throws Exception {
        GroupBuy g = groupBuy(5, 1);
        Account a = account();
        Participation first = join(a, g);
        paymentService.giveUp(a.getId(), first.getId());

        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<JoinResponse>> futures = new ArrayList<>();
        for (int i = 0; i < 16; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return participationService.join(a.getId(), g.getId());
            }));
        }
        start.countDown();
        List<JoinResponse> results = new ArrayList<>();
        for (Future<JoinResponse> f : futures) {
            results.add(f.get());
        }
        pool.shutdown();

        assertThat(results.stream().map(JoinResponse::queueNo).distinct().count()).isEqualTo(1);
        assertThat(results.get(0).queueNo()).isGreaterThan(first.getQueueNo());
        assertThat(rows(a, g)).isEqualTo(2);   // 옛 참여 + 새 참여 하나
        assertThat(remainingSeats(g)).isEqualTo(4);
    }
}
