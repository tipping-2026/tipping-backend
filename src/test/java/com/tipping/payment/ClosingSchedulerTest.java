package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.tipping.auth.entity.Account;
import com.tipping.auth.repository.NotificationRepository;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.entity.GroupBuyStatus;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.participation.repository.FollowUpRecordRepository;
import com.tipping.payment.service.ClosingScheduler;
import com.tipping.payment.service.PaymentJobWorker;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

// 마감 일괄 처리: closeAt 지난 공구 → 성사면 확정 작업, 무산이면 해제 작업 → 작업이 끝나면 공구 종료
class ClosingSchedulerTest extends PaymentTestBase {

    @Autowired ClosingScheduler closingScheduler;
    @Autowired PaymentJobWorker worker;
    @Autowired NotificationRepository notificationRepository;
    @Autowired FollowUpRecordRepository followUpRecordRepository;

    private Participation held(Account a, GroupBuy g) {
        Participation p = join(a, g);
        callback(requestHold(a, p).orderId(), p.getId(), "SUCCESS");
        return p;
    }

    private void closeNow(GroupBuy g) {
        jdbc.update("UPDATE group_buy SET close_at = ? WHERE id = ?", LocalDateTime.now().minusSeconds(1), g.getId());
    }

    private GroupBuyStatus groupBuyStatus(GroupBuy g) {
        return groupBuyRepository.findById(g.getId()).orElseThrow().statusAt(LocalDateTime.now());
    }

    @Test
    @DisplayName("목표 이상이면 성사: 참여마다 확정 작업 → 작업이 끝나면 CONFIRMED, 공구 SUCCEEDED, 후처리 기록과 알림")
    void successfulClosing() {
        GroupBuy g = groupBuy(5, 2);
        Participation p1 = held(account(), g);
        Participation p2 = held(account(), g);
        Participation seated = join(account(), g);   // 마감 때 아직 결제 중
        assertThat(groupBuyStatus(g)).isEqualTo(GroupBuyStatus.OPEN);
        closeNow(g);

        closingScheduler.closeDue();

        assertThat(jobCount("CAPTURE")).isEqualTo(2);
        assertThat(jobCount("RELEASE")).isZero();
        assertThat(groupBuyStatus(g)).isEqualTo(GroupBuyStatus.CLOSING);   // 확정 작업이 남아 있다
        assertThat(statusOf(seated)).isEqualTo(ParticipationStatus.FAILED);   // 결제 중이던 참여는 접힌다

        worker.pollAndRun();
        assertThat(statusOf(p1)).isEqualTo(ParticipationStatus.CONFIRMED);
        assertThat(statusOf(p2)).isEqualTo(ParticipationStatus.CONFIRMED);
        assertThat(followUpRecordRepository.count()).isEqualTo(2);   // 물품 종류별 후처리가 한 번씩

        closingScheduler.closeDue();
        assertThat(groupBuyStatus(g)).isEqualTo(GroupBuyStatus.SUCCEEDED);
        assertThat(notificationRepository.findAll()).extracting("type").contains("GROUPBUY_SUCCEEDED");
        closingScheduler.closeDue();   // 다시 돌려도 새 작업이 생기지 않는다
        assertThat(jobCount("CAPTURE")).isEqualTo(2);
    }

    @Test
    @DisplayName("목표 미달이면 무산: 참여마다 해제 작업 → CANCELED + 환불 표시, 공구 FAILED")
    void failedClosing() {
        GroupBuy g = groupBuy(5, 3);
        Participation p1 = held(account(), g);
        Participation p2 = held(account(), g);
        closeNow(g);

        closingScheduler.closeDue();
        assertThat(jobCount("RELEASE")).isEqualTo(2);
        assertThat(jobCount("CAPTURE")).isZero();

        worker.pollAndRun();
        assertThat(statusOf(p1)).isEqualTo(ParticipationStatus.CANCELED);
        assertThat(participationRepository.findById(p1.getId()).orElseThrow().isRefunded()).isTrue();
        assertThat(statusOf(p2)).isEqualTo(ParticipationStatus.CANCELED);
        assertThat(PG.requestsTo("/pg/releases")).hasSize(2);

        closingScheduler.closeDue();
        assertThat(groupBuyStatus(g)).isEqualTo(GroupBuyStatus.FAILED);
        assertThat(notificationRepository.findAll()).extracting("type").contains("GROUPBUY_FAILED");
    }

    @Test
    @DisplayName("마감 시각 전에는 처리하지 않는다. 참여자가 없으면 바로 무산으로 끝난다")
    void notDueAndEmptyClosing() {
        GroupBuy open = groupBuy(5, 2);
        closingScheduler.closeDue();
        assertThat(groupBuyStatus(open)).isEqualTo(GroupBuyStatus.OPEN);

        GroupBuy empty = groupBuy(5, 2);
        closeNow(empty);
        closingScheduler.closeDue();
        assertThat(groupBuyStatus(empty)).isEqualTo(GroupBuyStatus.FAILED);
    }

    @Test
    @DisplayName("확정이 끊겨도(응답 없음) 작업 행이 남아 이어서 처리되고, 끝나야 공구가 종료된다 (QA-3)")
    void closingResumesAfterPgFailure() {
        GroupBuy g = groupBuy(5, 1);
        Participation p = held(account(), g);
        closeNow(g);
        PG.program("/pg/captures", FakePg.disconnect());

        closingScheduler.closeDue();
        worker.pollAndRun();
        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.PAYMENT_PENDING);
        closingScheduler.closeDue();
        assertThat(groupBuyStatus(g)).isEqualTo(GroupBuyStatus.CLOSING);   // 아직 종료하지 않는다

        String key = "P" + p.getId() + "-CAPTURE-1";
        PG.program("/pg/inquire", FakePg.json(200, "{\"result\":\"SUCCESS\",\"status\":\"CAPTURED\"}"));
        jdbc.update("UPDATE payment_job SET checked_at = ? WHERE idempotency_key = ?", LocalDateTime.now().minusSeconds(10), key);
        worker.requeryUnknown();
        closingScheduler.closeDue();

        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.CONFIRMED);
        assertThat(groupBuyStatus(g)).isEqualTo(GroupBuyStatus.SUCCEEDED);
    }
}
