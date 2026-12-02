package com.tipping.participation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tipping.global.exception.BusinessException;
import com.tipping.groupbuy.dto.GroupBuyCreateRequest;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.participation.dto.JoinResponse;
import com.tipping.participation.entity.ParticipationStatus;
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
    @Autowired GroupBuyRepository groupBuyRepository;
    @Autowired StringRedisTemplate redis;

    @BeforeEach
    void clean() {
        participationRepository.deleteAll();
        groupBuyRepository.deleteAll();
        redis.getConnectionFactory().getConnection().serverCommands().flushDb();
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

        JoinResponse first = participationService.join(1L, g.getId());
        JoinResponse second = participationService.join(1L, g.getId());
        JoinResponse third = participationService.join(1L, g.getId());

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
        for (long accountId = 1; accountId <= users; accountId++) {
            long id = accountId;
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

        assertThatThrownBy(() -> participationService.join(1L, g.getId()))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode())
                .isEqualTo(ParticipationErrorCode.NOT_OPEN_YET);
        assertThat(redis.opsForZSet().size("groupbuy:" + g.getId() + ":queue")).isZero();
    }

    @Test
    @DisplayName("정원이 찬 뒤 참여하면 대기 순번을 받고, 내 순번 조회·대기 나가기가 된다")
    void waitingPositionAndLeave() {
        GroupBuy g = saveGroupBuy(1, LocalDateTime.now().minusMinutes(1));
        participationService.join(1L, g.getId());
        JoinResponse waiting = participationService.join(2L, g.getId());

        assertThat(waiting.status()).isEqualTo(ParticipationStatus.WAITING);
        assertThat(waiting.queueNo()).isEqualTo(2);
        assertThat(participationService.getPosition(2L, g.getId()).aheadCount()).isEqualTo(1);

        participationService.leave(2L, g.getId());
        assertThatThrownBy(() -> participationService.getPosition(2L, g.getId()))
                .isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> participationService.leave(1L, g.getId()))
                .isInstanceOf(BusinessException.class);
    }
}
