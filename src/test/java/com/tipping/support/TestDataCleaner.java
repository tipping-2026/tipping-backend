package com.tipping.support;

import com.tipping.auth.repository.AccountRepository;
import com.tipping.auth.repository.NotificationRepository;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.participation.repository.FollowUpRecordRepository;
import com.tipping.participation.repository.ParticipationRepository;
import com.tipping.payment.repository.PaymentJobRepository;
import com.tipping.risk.repository.RiskGradeRepository;
import com.tipping.risk.repository.RiskSignalRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

// 테스트 데이터를 FK 순서대로 지운다: payment_job → follow_up_record → participation → notification → group_buy → account.
// 테이블이 늘면 이 한 곳만 고친다.
@Component
public class TestDataCleaner {

    private final PaymentJobRepository paymentJobRepository;
    private final FollowUpRecordRepository followUpRecordRepository;
    private final ParticipationRepository participationRepository;
    private final NotificationRepository notificationRepository;
    private final GroupBuyRepository groupBuyRepository;
    private final AccountRepository accountRepository;
    private final RiskGradeRepository riskGradeRepository;
    private final RiskSignalRepository riskSignalRepository;
    private final StringRedisTemplate redis;
    private final JdbcTemplate jdbc;

    public TestDataCleaner(PaymentJobRepository paymentJobRepository, FollowUpRecordRepository followUpRecordRepository,
                           ParticipationRepository participationRepository, NotificationRepository notificationRepository,
                           GroupBuyRepository groupBuyRepository, AccountRepository accountRepository,
                           RiskGradeRepository riskGradeRepository, RiskSignalRepository riskSignalRepository,
                           StringRedisTemplate redis, JdbcTemplate jdbc) {
        this.paymentJobRepository = paymentJobRepository;
        this.followUpRecordRepository = followUpRecordRepository;
        this.participationRepository = participationRepository;
        this.notificationRepository = notificationRepository;
        this.groupBuyRepository = groupBuyRepository;
        this.accountRepository = accountRepository;
        this.riskGradeRepository = riskGradeRepository;
        this.riskSignalRepository = riskSignalRepository;
        this.redis = redis;
        this.jdbc = jdbc;
    }

    public void clean() {
        riskGradeRepository.deleteAll();
        riskSignalRepository.deleteAll();
        paymentJobRepository.deleteAll();
        followUpRecordRepository.deleteAll();
        participationRepository.deleteAll();
        notificationRepository.deleteAll();
        groupBuyRepository.deleteAll();
        accountRepository.deleteAll();
        redis.getConnectionFactory().getConnection().serverCommands().flushDb();
        // DB 대기열 구현(tipping.queue=db)의 테이블. 다른 구현에서는 테이블이 없을 수 있다.
        for (String table : new String[] {"waiting_queue", "queue_seat"}) {
            try {
                jdbc.update("DELETE FROM " + table);
            } catch (DataAccessException e) {
                // 테이블이 없다
            }
        }
    }
}
