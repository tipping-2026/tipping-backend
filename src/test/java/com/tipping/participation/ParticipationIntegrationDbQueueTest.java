package com.tipping.participation;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;

// 같은 통합 테스트(동시 100명·정원 10, 멱등, 대기 순번·나가기)를 DB 대기열(A안, tipping.queue=db)로도 돈다 (QA-2 비교).
@TestPropertySource(properties = "tipping.queue=db")
class ParticipationIntegrationDbQueueTest extends ParticipationIntegrationTest {

    @Autowired JdbcTemplate jdbc;

    @Override
    protected long queueEntries(Long groupBuyId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM waiting_queue WHERE group_buy_id = ?", Long.class, groupBuyId);
        return n == null ? 0 : n;
    }

    @Override
    protected String queueSeats(Long groupBuyId) {
        return String.valueOf(jdbc.queryForObject("SELECT seats FROM queue_seat WHERE group_buy_id = ?", Integer.class, groupBuyId));
    }
}
