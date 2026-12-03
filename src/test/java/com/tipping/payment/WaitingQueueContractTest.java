package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.tipping.auth.entity.Account;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.participation.dto.EnqueueResult;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.participation.repository.WaitingQueueRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.LongStream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

// 대기열 계약 테스트 (QA-2). 같은 시나리오를 Redis 구현(기본)과 DB 구현(A안, WaitingQueueContractDbTest)에 모두 돌린다:
// 정원 초과 0, 순번 유일, 새치기 없는 승격.
class WaitingQueueContractTest extends PaymentTestBase {

    @Autowired WaitingQueueRepository queue;

    @Test
    @DisplayName("동시 100명·정원 10: 자리 받은 사람 정확히 10, 순번 100개 모두 다름, 자리 초과 0 (R1)")
    void hundredConcurrentEnqueuesWithCapacityTen() throws Exception {
        long gb = 900_000L + System.nanoTime() % 1000;
        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<EnqueueResult>> futures = new ArrayList<>();
        for (long account = 1; account <= 100; account++) {
            long id = account;
            futures.add(pool.submit(() -> {
                start.await();
                return queue.enqueue(gb, id, 10);
            }));
        }
        start.countDown();
        List<EnqueueResult> results = new ArrayList<>();
        for (Future<EnqueueResult> f : futures) {
            results.add(f.get());
        }
        pool.shutdown();

        assertThat(results.stream().filter(EnqueueResult::seated).count()).isEqualTo(10);
        assertThat(results.stream().map(EnqueueResult::queueNo).distinct().count()).isEqualTo(100);
        assertThat(results).noneMatch(EnqueueResult::alreadyJoined);
        long waiting = 0;
        for (long account = 1; account <= 100; account++) {
            if (queue.waitingRank(gb, account) != null) {
                waiting++;
            }
        }
        assertThat(waiting).isEqualTo(90);
        // 자리는 다 찼다: 새로 와도 못 받는다
        assertThat(queue.enqueue(gb, 101L, 10).seated()).isFalse();
    }

    @Test
    @DisplayName("같은 계정은 다시 눌러도 같은 순번, 대기 순위는 앞사람이 나가면 앞당겨지고 나간 뒤 다시 설 수 있다")
    void idempotentEnqueueRankAndRemove() {
        long gb = 910_000L + System.nanoTime() % 1000;
        EnqueueResult first = queue.enqueue(gb, 1L, 1);
        EnqueueResult second = queue.enqueue(gb, 2L, 1);
        EnqueueResult third = queue.enqueue(gb, 3L, 1);
        assertThat(first.seated()).isTrue();
        assertThat(second.seated()).isFalse();
        assertThat(third.queueNo()).isGreaterThan(second.queueNo());
        assertThat(second.queueNo()).isGreaterThan(first.queueNo());

        EnqueueResult again = queue.enqueue(gb, 3L, 1);
        assertThat(again.alreadyJoined()).isTrue();
        assertThat(again.queueNo()).isEqualTo(third.queueNo());
        assertThat(queue.waitingRank(gb, 1L)).isNull();   // 자리를 받은 사람은 대기자가 아니다
        assertThat(queue.waitingRank(gb, 2L)).isZero();
        assertThat(queue.waitingRank(gb, 3L)).isEqualTo(1L);

        queue.remove(gb, 2L);
        assertThat(queue.findQueueNo(gb, 2L)).isNull();
        assertThat(queue.waitingRank(gb, 3L)).isZero();
        assertThat(queue.enqueue(gb, 2L, 1).alreadyJoined()).isFalse();
    }

    @Test
    @DisplayName("끝난 참여의 줄 항목은 removeEnded로 치우면 새 순번으로 다시 서고, 순번이 다르면 지우지 않는다 (재참여)")
    void removeEndedLetsAccountEnqueueAgainAtBack() {
        long gb = 915_000L + System.nanoTime() % 1000;
        EnqueueResult first = queue.enqueue(gb, 1L, 1);   // 자리
        queue.enqueue(gb, 2L, 1);                         // 대기
        assertThat(first.seated()).isTrue();

        queue.removeEnded(gb, 1L, first.queueNo() + 99);   // 순번이 다르면 아무것도 안 한다
        assertThat(queue.enqueue(gb, 1L, 1).alreadyJoined()).isTrue();

        queue.removeEnded(gb, 1L, first.queueNo());
        assertThat(queue.findQueueNo(gb, 1L)).isNull();
        EnqueueResult again = queue.enqueue(gb, 1L, 1);
        assertThat(again.alreadyJoined()).isFalse();
        assertThat(again.queueNo()).isGreaterThan(first.queueNo());
        assertThat(again.seated()).isFalse();   // 자리는 그대로 없다(반납은 admitNext가 한다)
        assertThat(queue.waitingRank(gb, 1L)).isEqualTo(1L);   // 맨 뒤

        // 다시 선 항목은 옛 순번으로는 지워지지 않는다
        queue.removeEnded(gb, 1L, first.queueNo());
        assertThat(queue.findQueueNo(gb, 1L)).isEqualTo(again.queueNo());
        // 줄에 없는 계정에 불러도 아무 일 없다
        queue.removeEnded(gb, 77L, 5L);
        assertThat(queue.findQueueNo(gb, 77L)).isNull();
    }

    @Test
    @DisplayName("반납된 자리는 맨 앞 대기자에게 넘어가고, 그 뒤에 온 사람은 새치기하지 못한다. 대기자가 없으면 자리가 늘어난다")
    void admitNextGivesSeatToFrontWaiterThenOpensSeat() {
        long gb = 920_000L + System.nanoTime() % 1000;
        queue.enqueue(gb, 1L, 1);   // 자리
        queue.enqueue(gb, 2L, 1);   // 대기 1
        queue.enqueue(gb, 3L, 1);   // 대기 2

        assertThat(queue.admitNext(gb)).isEqualTo(2L);
        assertThat(queue.groupBuysWithAdmitted()).contains(gb);
        assertThat(queue.enqueue(gb, 4L, 1).seated()).isFalse();   // 자리는 이미 2번에게 갔다
        assertThat(queue.waitingRank(gb, 3L)).isZero();
        assertThat(queue.waitingRank(gb, 4L)).isEqualTo(1L);

        assertThat(queue.popAdmitted(gb)).isEqualTo(2L);
        assertThat(queue.popAdmitted(gb)).isNull();
        assertThat(queue.groupBuysWithAdmitted()).doesNotContain(gb);

        // 확정이 일시 실패하면 되돌려 다시 한다
        queue.pushBackAdmitted(gb, 2L);
        assertThat(queue.groupBuysWithAdmitted()).contains(gb);
        assertThat(queue.popAdmitted(gb)).isEqualTo(2L);

        // 대기자를 모두 소진하면 다음 반납은 자리를 늘린다
        assertThat(queue.admitNext(gb)).isEqualTo(3L);
        assertThat(queue.admitNext(gb)).isEqualTo(4L);
        assertThat(queue.admitNext(gb)).isNull();
        assertThat(queue.enqueue(gb, 5L, 1).seated()).isTrue();
        assertThat(queue.enqueue(gb, 6L, 1).seated()).isFalse();

        // DB 확정 실패 보상: 되돌린 자리를 다음 사람이 가져간다
        queue.restoreSeat(gb);
        assertThat(queue.enqueue(gb, 7L, 1).seated()).isTrue();
    }

    @Test
    @DisplayName("동시에 자리를 반납해도 대기자가 한 명씩, 중복 없이 승격된다")
    void concurrentAdmitsAreUnique() throws Exception {
        long gb = 930_000L + System.nanoTime() % 1000;
        queue.enqueue(gb, 1L, 1);
        for (long account = 2; account <= 21; account++) {
            queue.enqueue(gb, account, 1);
        }
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Long>> futures = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return queue.admitNext(gb);
            }));
        }
        start.countDown();
        List<Long> admitted = new ArrayList<>();
        for (Future<Long> f : futures) {
            admitted.add(f.get());
        }
        pool.shutdown();

        assertThat(admitted).doesNotContainNull().doesNotHaveDuplicates();
        assertThat(admitted).containsExactlyInAnyOrderElementsOf(LongStream.rangeClosed(2, 21).boxed().toList());
        int popped = 0;
        while (queue.popAdmitted(gb) != null) {
            popped++;
        }
        assertThat(popped).isEqualTo(20);
    }

    @Test
    @DisplayName("서비스 수준: 포기하면 맨 앞 대기자가 SEATED, 뒤에 온 사람은 대기, 정원 초과 0")
    void serviceLevelPromotionWithoutJumping() {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Account b = account();
        Account c = account();
        Account d = account();
        Participation p = join(a, g);
        join(b, g);
        join(c, g);

        paymentService.giveUp(a.getId(), p.getId());

        assertThat(statusOf(b, g)).isEqualTo(ParticipationStatus.SEATED);
        assertThat(statusOf(c, g)).isNull();
        participationService.join(d.getId(), g.getId());
        assertThat(statusOf(d, g)).isNull();
        assertThat(participationService.getPosition(d.getId(), g.getId()).aheadCount()).isEqualTo(1);
        assertThat(remainingSeats(g)).isZero();
    }
}
