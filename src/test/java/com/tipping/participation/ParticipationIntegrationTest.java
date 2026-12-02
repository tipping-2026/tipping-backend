package com.tipping.participation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tipping.auth.entity.Account;
import com.tipping.auth.repository.AccountRepository;
import com.tipping.auth.repository.NotificationRepository;
import com.tipping.global.exception.BusinessException;
import com.tipping.groupbuy.dto.GroupBuyCreateRequest;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.participation.dto.JoinResponse;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.participation.repository.FollowUpRecordRepository;
import com.tipping.participation.repository.ParticipationRepository;
import com.tipping.participation.service.ParticipationErrorCode;
import com.tipping.participation.service.ParticipationService;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;

// docker-compose의 MySQL(tipping_test)·Redis(db 1)를 쓴다.
@SpringBootTest
class ParticipationIntegrationTest {

    @Autowired ParticipationService participationService;
    @Autowired ParticipationRepository participationRepository;
    @Autowired FollowUpRecordRepository followUpRecordRepository;
    @Autowired GroupBuyRepository groupBuyRepository;
    @Autowired AccountRepository accountRepository;
    @Autowired NotificationRepository notificationRepository;
    @Autowired StringRedisTemplate redis;

    // 참여는 실제 계정을 가리키므로 테스트용 계정 100개를 만든다. accounts.get(0)이 1번 사용자.
    private List<Account> accounts;

    @BeforeEach
    void clean() {
        // FK 순서: follow_up_record → participation → notification → group_buy → account
        followUpRecordRepository.deleteAll();
        participationRepository.deleteAll();
        notificationRepository.deleteAll();
        groupBuyRepository.deleteAll();
        accountRepository.deleteAll();
        redis.getConnectionFactory().getConnection().serverCommands().flushDb();
        accounts = new ArrayList<>();
        for (int i = 1; i <= 100; i++) {
            accounts.add(accountRepository.save(Account.create("user" + i + "@test.dev", "pw", "사용자" + i)));
        }
    }

    private Long accountId(int userNo) {
        return accounts.get(userNo - 1).getId();
    }

    private GroupBuy saveGroupBuy(int capacity, LocalDateTime openAt) {
        GroupBuyCreateRequest req = new GroupBuyCreateRequest("테스트 공구", "설명", 10000, "GENERAL",
                Math.min(5, capacity), capacity, openAt, openAt.plusDays(7), Map.of());
        return groupBuyRepository.save(GroupBuy.create(req));
    }

    @Test
    @DisplayName("같은 계정이 세 번 눌러도 순번은 하나이고, 참여 행도 하나다 (멱등)")
    void sameAccountJoinsThreeTimes() {
        GroupBuy g = saveGroupBuy(10, LocalDateTime.now().minusMinutes(1));

        JoinResponse first = participationService.join(accountId(1), g.getId());
        JoinResponse second = participationService.join(accountId(1), g.getId());
        JoinResponse third = participationService.join(accountId(1), g.getId());

        assertThat(first.status()).isEqualTo(ParticipationStatus.SEATED);
        assertThat(second.queueNo()).isEqualTo(first.queueNo());
        assertThat(third.queueNo()).isEqualTo(first.queueNo());
        assertThat(participationRepository.count()).isEqualTo(1);
        assertThat(groupBuyRepository.findById(g.getId()).orElseThrow().getRemainingSeats()).isEqualTo(9);
        assertThat(redis.opsForZSet().size("groupbuy:" + g.getId() + ":queue")).isEqualTo(1);
    }

    @Test
    @DisplayName("100명이 동시에 정원 10인 공구에 참여하면 확정은 정확히 10건, 정원 초과 0건 (R1)")
    void hundredConcurrentJoinsWithCapacityTen() throws Exception {
        GroupBuy g = saveGroupBuy(10, LocalDateTime.now().minusMinutes(1));
        int users = 100;
        ExecutorService pool = Executors.newFixedThreadPool(32);
        CountDownLatch start = new CountDownLatch(1);
        ConcurrentLinkedQueue<JoinResponse> results = new ConcurrentLinkedQueue<>();
        List<Future<?>> futures = new ArrayList<>();
        for (int userNo = 1; userNo <= users; userNo++) {
            long id = accountId(userNo);
            futures.add(pool.submit(() -> {
                start.await();
                results.add(participationService.join(id, g.getId()));
                return null;
            }));
        }
        start.countDown();
        for (Future<?> f : futures) {
            f.get();
        }
        pool.shutdown();

        long seated = results.stream().filter(r -> r.status() == ParticipationStatus.SEATED).count();
        long waiting = results.stream().filter(r -> r.status() == ParticipationStatus.WAITING).count();
        assertThat(seated).isEqualTo(10);
        assertThat(waiting).isEqualTo(90);
        assertThat(participationRepository.count()).isEqualTo(10);
        assertThat(groupBuyRepository.findById(g.getId()).orElseThrow().getRemainingSeats()).isZero();
        assertThat(results.stream().map(JoinResponse::queueNo).distinct().count()).isEqualTo(100);
        assertThat(redis.opsForValue().get("groupbuy:" + g.getId() + ":seats")).isEqualTo("0");
    }

    @Test
    @DisplayName("오픈 시각 전 요청은 서버가 거절한다 (NOT_OPEN_YET)")
    void rejectsBeforeOpen() {
        GroupBuy g = saveGroupBuy(10, LocalDateTime.now().plusDays(1));

        assertThatThrownBy(() -> participationService.join(accountId(1), g.getId()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ParticipationErrorCode.NOT_OPEN_YET);
        assertThat(redis.opsForZSet().size("groupbuy:" + g.getId() + ":queue")).isZero();
    }

    @Test
    @DisplayName("정원이 찬 뒤 참여하면 대기 순번을 받고, 내 순번 조회·대기 나가기가 된다")
    void waitingPositionAndLeave() {
        GroupBuy g = saveGroupBuy(1, LocalDateTime.now().minusMinutes(1));
        participationService.join(accountId(1), g.getId());
        JoinResponse waiting = participationService.join(accountId(2), g.getId());

        assertThat(waiting.status()).isEqualTo(ParticipationStatus.WAITING);
        assertThat(waiting.queueNo()).isEqualTo(2);
        assertThat(participationService.getPosition(accountId(2), g.getId()).aheadCount()).isEqualTo(1);

        participationService.leave(accountId(2), g.getId());
        assertThatThrownBy(() -> participationService.getPosition(accountId(2), g.getId()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> participationService.leave(accountId(1), g.getId()))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("공구를 지우면 그 공구의 참여도 함께 없어진다 (Aggregation 생명주기)")
    void deletingGroupBuyRemovesItsParticipations() {
        GroupBuy g = saveGroupBuy(10, LocalDateTime.now().minusMinutes(1));
        GroupBuy other = saveGroupBuy(10, LocalDateTime.now().minusMinutes(1));
        participationService.join(accountId(1), g.getId());
        participationService.join(accountId(2), g.getId());
        participationService.join(accountId(1), other.getId());
        assertThat(participationRepository.count()).isEqualTo(3);

        groupBuyRepository.deleteById(g.getId());

        assertThat(participationRepository.count()).isEqualTo(1);
        assertThat(participationRepository.findByGroupBuyIdAndAccountId(other.getId(), accountId(1))).isPresent();
        assertThat(groupBuyRepository.existsById(other.getId())).isTrue();
    }
}
