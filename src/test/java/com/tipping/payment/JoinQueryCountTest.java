package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.tipping.auth.entity.Account;
import com.tipping.groupbuy.entity.GroupBuy;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.test.context.TestPropertySource;

// 참여하기 한 번에 나가는 DB 쿼리 수 (QA-2 성능의 전제: 요청당 DB 접근은 적다). 늘어나면 이 테스트가 알려 준다.
@TestPropertySource(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
class JoinQueryCountTest extends PaymentTestBase {

    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired Environment environment;

    private Statistics statistics() {
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        return stats;
    }

    private long statementsDuring(Runnable action) {
        Statistics stats = statistics();
        long before = stats.getPrepareStatementCount();
        action.run();
        return stats.getPrepareStatementCount() - before;
    }

    @Test
    @DisplayName("open-in-view는 꺼져 있다 (요청 내내 DB 커넥션을 붙잡지 않는다)")
    void openInViewIsOff() {
        assertThat(environment.getProperty("spring.jpa.open-in-view", Boolean.class, true)).isFalse();
    }

    @Test
    @DisplayName("참여 한 번의 DB 쿼리 수: 자리 받음 4 (공구 조회, 위험 등급 조회, 자리 차감, 참여 저장), 자리 못 받음 2, 다시 누름 4")
    void queryCountPerJoin() {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Account b = account();

        long seated = statementsDuring(() -> participationService.join(a.getId(), g.getId()));
        long waiting = statementsDuring(() -> participationService.join(b.getId(), g.getId()));
        long again = statementsDuring(() -> participationService.join(a.getId(), g.getId()));

        System.out.println("QUERY-COUNT seated=" + seated + " waiting=" + waiting + " pressedAgain=" + again);
        assertThat(seated).isEqualTo(4);
        assertThat(waiting).isEqualTo(2);
        assertThat(again).isLessThanOrEqualTo(4);   // 공구 조회 + 위험 등급 조회 + 참여 조회(+ 역방향 OneToOne 후처리 기록 조회 1회)
    }
}
