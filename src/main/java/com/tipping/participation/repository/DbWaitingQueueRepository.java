package com.tipping.participation.repository;

import com.tipping.participation.dto.EnqueueResult;
import jakarta.annotation.PostConstruct;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

// DB 대기열 (QA-2 A안, 비교 측정용: tipping.queue=db). 04-2의 "진짜 A": 테이블 두 개와 조건부 UPDATE만 쓴다.
//   waiting_queue(id AUTO_INCREMENT = 순번, group_buy_id, account_id, status, UNIQUE(공구, 계정), INDEX(공구, id))
//   queue_seat(group_buy_id PK, seats)
// enqueue = INSERT IGNORE(중복이면 기존 행) → seats를 잠금 없이 읽고 > 0이면 UPDATE seats = seats - 1 WHERE seats > 0.
// group_buy 행을 SELECT FOR UPDATE로 잠그지 않는다. 문장마다 자동 커밋이라 seats 행 잠금은 UPDATE 한 문장 동안만 잡힌다.
// FK 없음. 상태: WAITING(자리 못 받음) / ADMITTED(반납된 자리를 받고 DB 확정 대기) / SEATED(자리 확보).
// 테이블이 없으면 시작할 때 만든다(JPA 엔티티가 아니다).
@Repository
@ConditionalOnProperty(name = "tipping.queue", havingValue = "db")
@RequiredArgsConstructor
public class DbWaitingQueueRepository implements WaitingQueueRepository {

    private static final int MAX_LOCK_ATTEMPTS = 4;

    private final JdbcTemplate jdbc;

    @PostConstruct
    void createTables() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS waiting_queue ("
                + "id BIGINT NOT NULL AUTO_INCREMENT, group_buy_id BIGINT NOT NULL, account_id BIGINT NOT NULL, "
                + "status VARCHAR(10) NOT NULL, PRIMARY KEY (id), "
                + "UNIQUE KEY uk_waiting_queue_group_account (group_buy_id, account_id), "
                + "KEY idx_waiting_queue_group_id (group_buy_id, id), "
                + "KEY idx_waiting_queue_group_status_id (group_buy_id, status, id)) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS queue_seat ("
                + "group_buy_id BIGINT NOT NULL, seats INT NOT NULL, PRIMARY KEY (group_buy_id)) ENGINE=InnoDB");
    }

    @Override
    public EnqueueResult enqueue(Long groupBuyId, Long accountId, int capacity) {
        KeyHolder keys = new GeneratedKeyHolder();
        int inserted = retryOnLockConflict(() -> jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT IGNORE INTO waiting_queue (group_buy_id, account_id, status) VALUES (?, ?, 'WAITING')",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, groupBuyId);
            ps.setLong(2, accountId);
            return ps;
        }, keys));
        if (inserted == 0) {
            Long existing = findQueueNo(groupBuyId, accountId);
            if (existing == null) {
                return enqueue(groupBuyId, accountId, capacity);   // 읽는 사이 나갔다: 처음부터
            }
            return new EnqueueResult(existing, false, true);
        }
        long queueNo = keys.getKey().longValue();

        Integer seats = readSeats(groupBuyId);
        if (seats == null) {
            jdbc.update("INSERT IGNORE INTO queue_seat (group_buy_id, seats) VALUES (?, ?)", groupBuyId, capacity);
            seats = readSeats(groupBuyId);
        }
        boolean seated = false;
        if (seats != null && seats > 0
                && jdbc.update("UPDATE queue_seat SET seats = seats - 1 WHERE group_buy_id = ? AND seats > 0", groupBuyId) == 1) {
            retryOnLockConflict(() -> jdbc.update("UPDATE waiting_queue SET status = 'SEATED' WHERE id = ?", queueNo));
            seated = true;
        }
        return new EnqueueResult(queueNo, seated, false);
    }

    @Override
    public Long waitingRank(Long groupBuyId, Long accountId) {
        List<Long> mine = jdbc.queryForList("SELECT id FROM waiting_queue WHERE group_buy_id = ? AND account_id = ? "
                + "AND status = 'WAITING'", Long.class, groupBuyId, accountId);
        if (mine.isEmpty()) {
            return null;
        }
        return jdbc.queryForObject("SELECT COUNT(*) FROM waiting_queue WHERE group_buy_id = ? AND status = 'WAITING' "
                + "AND id < ?", Long.class, groupBuyId, mine.get(0));
    }

    @Override
    public long waitingCount(Long groupBuyId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM waiting_queue WHERE group_buy_id = ? AND status = 'WAITING'",
                Long.class, groupBuyId);
        return n == null ? 0 : n;
    }

    @Override
    public Long findQueueNo(Long groupBuyId, Long accountId) {
        List<Long> ids = jdbc.queryForList("SELECT id FROM waiting_queue WHERE group_buy_id = ? AND account_id = ?",
                Long.class, groupBuyId, accountId);
        return ids.isEmpty() ? null : ids.get(0);
    }

    @Override
    public void remove(Long groupBuyId, Long accountId) {
        jdbc.update("DELETE FROM waiting_queue WHERE group_buy_id = ? AND account_id = ?", groupBuyId, accountId);
    }

    // 순번(id)이 같을 때만 지운다. 행을 지우고 다시 넣으면 AUTO_INCREMENT라 새 순번이 나온다.
    @Override
    public void removeEnded(Long groupBuyId, Long accountId, long queueNo) {
        retryOnLockConflict(() -> jdbc.update("DELETE FROM waiting_queue WHERE id = ? AND group_buy_id = ? AND account_id = ?",
                queueNo, groupBuyId, accountId));
    }

    @Override
    public void restoreSeat(Long groupBuyId) {
        jdbc.update("UPDATE queue_seat SET seats = seats + 1 WHERE group_buy_id = ?", groupBuyId);
    }

    // 맨 앞 대기자 하나를 ADMITTED로 바꿔 자리를 넘긴다. 대기자가 없으면 남은 자리를 올린다.
    // Redis의 Lua 한 번과 달리 원자적이지 않아서, 올린 뒤에 대기자가 새로 생겼는지 다시 보고 있으면 자리를 도로 집어 넘긴다.
    @Override
    public Long admitNext(Long groupBuyId) {
        while (true) {
            Long taken = takeFirstWaiting(groupBuyId);
            if (taken != null) {
                return taken;
            }
            jdbc.update("UPDATE queue_seat SET seats = seats + 1 WHERE group_buy_id = ?", groupBuyId);
            Integer waiting = jdbc.queryForObject("SELECT COUNT(*) FROM (SELECT 1 FROM waiting_queue WHERE group_buy_id = ? "
                    + "AND status = 'WAITING' LIMIT 1) w", Integer.class, groupBuyId);
            if (waiting == null || waiting == 0
                    || jdbc.update("UPDATE queue_seat SET seats = seats - 1 WHERE group_buy_id = ? AND seats > 0", groupBuyId) == 0) {
                return null;
            }
        }
    }

    @Override
    public Long popAdmitted(Long groupBuyId) {
        while (true) {
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT id, account_id FROM waiting_queue WHERE group_buy_id = ? "
                    + "AND status = 'ADMITTED' ORDER BY id LIMIT 1", groupBuyId);
            if (rows.isEmpty()) {
                return null;
            }
            Map<String, Object> row = rows.get(0);
            if (jdbc.update("UPDATE waiting_queue SET status = 'SEATED' WHERE id = ? AND status = 'ADMITTED'", row.get("id")) == 1) {
                return ((Number) row.get("account_id")).longValue();
            }
        }
    }

    @Override
    public void pushBackAdmitted(Long groupBuyId, Long accountId) {
        jdbc.update("UPDATE waiting_queue SET status = 'ADMITTED' WHERE group_buy_id = ? AND account_id = ?",
                groupBuyId, accountId);
    }

    @Override
    public Set<Long> groupBuysWithAdmitted() {
        return new HashSet<>(jdbc.queryForList("SELECT DISTINCT group_buy_id FROM waiting_queue WHERE status = 'ADMITTED'",
                Long.class));
    }

    private Long takeFirstWaiting(Long groupBuyId) {
        while (true) {
            List<Map<String, Object>> rows = jdbc.queryForList("SELECT id, account_id FROM waiting_queue WHERE group_buy_id = ? "
                    + "AND status = 'WAITING' ORDER BY id LIMIT 1", groupBuyId);
            if (rows.isEmpty()) {
                return null;
            }
            Map<String, Object> row = rows.get(0);
            if (jdbc.update("UPDATE waiting_queue SET status = 'ADMITTED' WHERE id = ? AND status = 'WAITING'", row.get("id")) == 1) {
                return ((Number) row.get("account_id")).longValue();
            }
        }
    }

    // 같은 계정의 INSERT IGNORE가 이전 순번 삭제나 새 행 상태 갱신과 겹치면 InnoDB가 한 문장을 롤백할 수 있다.
    // 롤백된 자동 커밋 문장만 다시 실행한다. 자리 차감은 이 재시도에 포함하지 않는다.
    private int retryOnLockConflict(Supplier<Integer> statement) {
        for (int attempt = 1; ; attempt++) {
            try {
                return statement.get();
            } catch (PessimisticLockingFailureException e) {
                if (attempt == MAX_LOCK_ATTEMPTS) {
                    throw e;
                }
            }
        }
    }

    private Integer readSeats(Long groupBuyId) {
        List<Integer> seats = jdbc.queryForList("SELECT seats FROM queue_seat WHERE group_buy_id = ?", Integer.class, groupBuyId);
        return seats.isEmpty() ? null : seats.get(0);
    }
}
