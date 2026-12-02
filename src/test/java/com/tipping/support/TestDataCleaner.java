package com.tipping.support;

import com.tipping.auth.repository.AccountRepository;
import com.tipping.auth.repository.NotificationRepository;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.participation.repository.FollowUpRecordRepository;
import com.tipping.participation.repository.ParticipationRepository;
import com.tipping.payment.repository.PaymentJobRepository;
import org.springframework.data.redis.core.StringRedisTemplate;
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
    private final StringRedisTemplate redis;

    public TestDataCleaner(PaymentJobRepository paymentJobRepository, FollowUpRecordRepository followUpRecordRepository,
                           ParticipationRepository participationRepository, NotificationRepository notificationRepository,
                           GroupBuyRepository groupBuyRepository, AccountRepository accountRepository,
                           StringRedisTemplate redis) {
        this.paymentJobRepository = paymentJobRepository;
        this.followUpRecordRepository = followUpRecordRepository;
        this.participationRepository = participationRepository;
        this.notificationRepository = notificationRepository;
        this.groupBuyRepository = groupBuyRepository;
        this.accountRepository = accountRepository;
        this.redis = redis;
    }

    public void clean() {
        paymentJobRepository.deleteAll();
        followUpRecordRepository.deleteAll();
        participationRepository.deleteAll();
        notificationRepository.deleteAll();
        groupBuyRepository.deleteAll();
        accountRepository.deleteAll();
        redis.getConnectionFactory().getConnection().serverCommands().flushDb();
    }
}
