package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.tipping.auth.entity.Account;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.participation.entity.Participation;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

// U-07 예상 대기 시간: 최근 10분 승격 속도 기반, 승격 기록이 없으면 -1
class EstimatedWaitTest extends PaymentTestBase {

    @Test
    @DisplayName("승격 기록이 없으면 -1, 승격이 생기면 (내 앞 대기자 + 나) / 최근 10분 승격 속도")
    void estimateFromRecentPromotions() {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Account b = account();
        Account c = account();
        Account d = account();
        Participation pa = join(a, g);
        join(b, g);
        join(c, g);
        join(d, g);
        assertThat(participationService.getPosition(b.getId(), g.getId()).estimatedWaitSeconds()).isEqualTo(-1);

        paymentService.giveUp(a.getId(), pa.getId());   // b가 승격된다 (최근 10분 승격 1건)

        // c는 맨 앞 대기자(앞 0명): (0 + 1) * 600 / 1 = 600초, d는 앞 1명: 1200초
        assertThat(participationService.getPosition(c.getId(), g.getId()).estimatedWaitSeconds()).isEqualTo(600);
        assertThat(participationService.getPosition(d.getId(), g.getId()).estimatedWaitSeconds()).isEqualTo(1200);

        // 승격이 10분보다 오래전이면 기록으로 치지 않는다
        jdbc.update("UPDATE participation SET promoted_at = ?", LocalDateTime.now().minusMinutes(11));
        assertThat(participationService.getPosition(c.getId(), g.getId()).estimatedWaitSeconds()).isEqualTo(-1);
    }
}
