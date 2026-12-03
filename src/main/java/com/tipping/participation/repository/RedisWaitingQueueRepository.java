package com.tipping.participation.repository;

import com.tipping.participation.dto.EnqueueResult;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

// Redis 대기열 (QA-2 C). 순번 폭주를 DB에서 떼어 낸다. 기본 구현(tipping.queue=redis).
// 키: queue(줄에 선 모두, 점수=순번) / waiting(자리를 못 받은 대기자) / seats(남은 자리) /
//     admitted(반납된 자리를 받아 DB 확정을 기다리는 사람) / admit-pending(admitted가 있는 공구 집합)
@Repository
@ConditionalOnProperty(name = "tipping.queue", havingValue = "redis", matchIfMissing = true)
public class RedisWaitingQueueRepository implements WaitingQueueRepository {

    private static final String PENDING_SET = "groupbuy:admit-pending";

    private final StringRedisTemplate redis;
    private final DefaultRedisScript<List> enqueueScript;
    private final DefaultRedisScript<Long> admitNextScript;
    private final DefaultRedisScript<Long> popAdmittedScript;
    private final DefaultRedisScript<Long> removeEndedScript;

    public RedisWaitingQueueRepository(StringRedisTemplate redis) {
        this.redis = redis;
        this.enqueueScript = new DefaultRedisScript<>();
        this.enqueueScript.setLocation(new ClassPathResource("scripts/enqueue.lua"));
        this.enqueueScript.setResultType(List.class);
        this.admitNextScript = new DefaultRedisScript<>();
        this.admitNextScript.setLocation(new ClassPathResource("scripts/admitNext.lua"));
        this.admitNextScript.setResultType(Long.class);
        this.popAdmittedScript = new DefaultRedisScript<>();
        this.popAdmittedScript.setLocation(new ClassPathResource("scripts/popAdmitted.lua"));
        this.popAdmittedScript.setResultType(Long.class);
        this.removeEndedScript = new DefaultRedisScript<>();
        this.removeEndedScript.setLocation(new ClassPathResource("scripts/removeEnded.lua"));
        this.removeEndedScript.setResultType(Long.class);
    }

    // Lua 한 번: 자리 키가 없으면 capacity로 채움 → ZADD NX(계정당 1건) → 순번, 남은 자리 > 0이면 차감
    // 자리를 못 받으면 대기자 줄(waiting)에도 넣는다
    @Override
    public EnqueueResult enqueue(Long groupBuyId, Long accountId, int capacity) {
        List<?> r = redis.execute(enqueueScript,
                List.of(queueKey(groupBuyId), seqKey(groupBuyId), seatsKey(groupBuyId), waitingKey(groupBuyId)),
                String.valueOf(accountId), String.valueOf(capacity));
        return new EnqueueResult(toLong(r.get(0)), toLong(r.get(1)) == 1, toLong(r.get(2)) == 1);
    }

    // 내 앞에 있는 대기자 수(0부터). 대기자 줄에 없으면 null
    @Override
    public Long waitingRank(Long groupBuyId, Long accountId) {
        return redis.opsForZSet().rank(waitingKey(groupBuyId), String.valueOf(accountId));
    }

    // 내 순번. 줄에 없으면 null (구현 중 찾은 빈칸 → 다이어그램에 반영)
    @Override
    public long waitingCount(Long groupBuyId) {
        Long size = redis.opsForZSet().size(waitingKey(groupBuyId));
        return size == null ? 0 : size;
    }

    @Override
    public Long findQueueNo(Long groupBuyId, Long accountId) {
        Double score = redis.opsForZSet().score(queueKey(groupBuyId), String.valueOf(accountId));
        return score == null ? null : score.longValue();
    }

    @Override
    public void remove(Long groupBuyId, Long accountId) {
        redis.opsForZSet().remove(queueKey(groupBuyId), String.valueOf(accountId));
        redis.opsForZSet().remove(waitingKey(groupBuyId), String.valueOf(accountId));
    }

    // 끝난 참여가 남긴 줄 항목만 지운다(Lua 한 번: 현재 순번이 queueNo일 때만)
    @Override
    public void removeEnded(Long groupBuyId, Long accountId, long queueNo) {
        redis.execute(removeEndedScript, List.of(queueKey(groupBuyId), waitingKey(groupBuyId)),
                String.valueOf(accountId), String.valueOf(queueNo));
    }

    // DB 확정이 실패했을 때 Redis 자리를 되돌린다 (R1)
    @Override
    public void restoreSeat(Long groupBuyId) {
        redis.opsForValue().increment(seatsKey(groupBuyId));
    }

    // 반납된 자리를 맨 앞 대기자에게 넘긴다. 받은 사람은 admitted 목록에 들어가고 입장 워커가 DB 확정을 한다.
    // 대기자가 없으면 남은 자리가 1 오르고 null을 돌려준다.
    @Override
    public Long admitNext(Long groupBuyId) {
        return redis.execute(admitNextScript,
                List.of(waitingKey(groupBuyId), seatsKey(groupBuyId), admittedKey(groupBuyId), PENDING_SET),
                String.valueOf(groupBuyId));
    }

    // 자리를 받고 DB 확정을 기다리는 사람 하나. 없으면 null
    @Override
    public Long popAdmitted(Long groupBuyId) {
        return redis.execute(popAdmittedScript, List.of(admittedKey(groupBuyId), PENDING_SET),
                String.valueOf(groupBuyId));
    }

    // DB 확정이 일시 실패하면 맨 앞에 되돌려 다음 주기에 다시 한다
    @Override
    public void pushBackAdmitted(Long groupBuyId, Long accountId) {
        redis.opsForList().leftPush(admittedKey(groupBuyId), String.valueOf(accountId));
        redis.opsForSet().add(PENDING_SET, String.valueOf(groupBuyId));
    }

    // 자리를 받았는데 DB 확정을 못 하게 된 사람이 있는 공구들
    @Override
    public Set<Long> groupBuysWithAdmitted() {
        Set<String> ids = redis.opsForSet().members(PENDING_SET);
        return ids == null ? Set.of() : ids.stream().map(Long::valueOf).collect(Collectors.toSet());
    }

    private static String queueKey(Long id) {
        return "groupbuy:" + id + ":queue";
    }

    private static String waitingKey(Long id) {
        return "groupbuy:" + id + ":waiting";
    }

    private static String admittedKey(Long id) {
        return "groupbuy:" + id + ":admitted";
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
