package com.tipping.participation.repository;

import com.tipping.participation.dto.EnqueueResult;
import java.util.List;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

// Redis 대기열 (QA-2 C). 순번 폭주를 DB에서 떼어 낸다.
@Repository
public class WaitingQueueRepository {

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<List> enqueueScript;

    public WaitingQueueRepository(StringRedisTemplate redis) {
        this.redis = redis;
        this.enqueueScript = new DefaultRedisScript<>();
        this.enqueueScript.setLocation(new ClassPathResource("scripts/enqueue.lua"));
        this.enqueueScript.setResultType(List.class);
    }

    // Lua 한 번: 자리 키가 없으면 capacity로 채움 → ZADD NX(계정당 1건) → 순번, 남은 자리 > 0이면 차감
    public EnqueueResult enqueue(Long groupBuyId, Long accountId, int capacity) {
        List<?> r = redis.execute(enqueueScript,
                List.of(queueKey(groupBuyId), seqKey(groupBuyId), seatsKey(groupBuyId)),
                String.valueOf(accountId), String.valueOf(capacity));
        return new EnqueueResult(toLong(r.get(0)), toLong(r.get(1)) == 1, toLong(r.get(2)) == 1);
    }

    // 내 앞에 있는 사람 수(0부터). 줄에 없으면 null
    public Long rank(Long groupBuyId, Long accountId) {
        return redis.opsForZSet().rank(queueKey(groupBuyId), String.valueOf(accountId));
    }

    // 내 순번. 줄에 없으면 null (구현 중 찾은 빈칸 → 다이어그램에 반영)
    public Long findQueueNo(Long groupBuyId, Long accountId) {
        Double score = redis.opsForZSet().score(queueKey(groupBuyId), String.valueOf(accountId));
        return score == null ? null : score.longValue();
    }

    public void remove(Long groupBuyId, Long accountId) {
        redis.opsForZSet().remove(queueKey(groupBuyId), String.valueOf(accountId));
    }

    // DB 확정이 실패했을 때 Redis 자리를 되돌린다 (R1)
    public void restoreSeat(Long groupBuyId) {
        redis.opsForValue().increment(seatsKey(groupBuyId));
    }

    private static String queueKey(Long id) {
        return "groupbuy:" + id + ":queue";
    }

    private static String seqKey(Long id) {
        return "groupbuy:" + id + ":seq";
    }

    private static String seatsKey(Long id) {
        return "groupbuy:" + id + ":seats";
    }

    private static long toLong(Object o) {
        return ((Number) o).longValue();
    }
}
