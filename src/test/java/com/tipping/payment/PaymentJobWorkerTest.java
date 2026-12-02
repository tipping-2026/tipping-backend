package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.tipping.auth.entity.Account;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.payment.entity.CaptureJob;
import com.tipping.payment.service.PaymentJobWorker;
import java.time.LocalDateTime;
import java.util.List;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

// 작업자: 확정·해제 실행, 결과 모름 재조회(같은 멱등 키), 일시 실패 재시도, 콜백이 안 온 보류 재조회
class PaymentJobWorkerTest extends PaymentTestBase {

    @Autowired PaymentJobWorker worker;

    // 보류가 성공한 참여 하나와 그 참여의 확정 작업 (마감 성사를 흉내 낸다)
    private Participation heldWithCaptureJob(GroupBuy g, Account a) {
        Participation p = join(a, g);
        callback(requestHold(a, p).orderId(), p.getId(), "SUCCESS");
        paymentJobRepository.save(CaptureJob.create(participationRepository.findById(p.getId()).orElseThrow(), "CARD"));
        return p;
    }

    @Test
    @DisplayName("확정 작업을 집어 PG에 보내고 성공하면 참여가 CONFIRMED가 된다")
    void captureSucceeds() {
        GroupBuy g = groupBuy(3, 1);
        Participation p = heldWithCaptureJob(g, account());

        worker.pollAndRun();

        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.CONFIRMED);
        assertThat(jobStatus("P" + p.getId() + "-CAPTURE-1")).isEqualTo("SUCCESS");
        List<RecordedRequest> sent = PG.requestsTo("/pg/captures");
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).getBody().readUtf8()).contains("\"idempotencyKey\":\"P" + p.getId() + "-CAPTURE-1\"")
                .contains("\"holdIdempotencyKey\":\"P" + p.getId() + "-HOLD-1\"");
        assertThat(sent.get(0).getHeader("X-Signature")).isNotBlank();
    }

    @Test
    @DisplayName("응답이 없으면 UNKNOWN으로 기록하고, 재조회는 같은 멱등 키로 하며 결과를 받아 정리한다 (R2)")
    void unknownResultIsRequeriedWithSameKey() {
        GroupBuy g = groupBuy(3, 1);
        Participation p = heldWithCaptureJob(g, account());
        String key = "P" + p.getId() + "-CAPTURE-1";
        PG.program("/pg/captures", FakePg.disconnect());
        PG.program("/pg/inquire", FakePg.json(200, "{\"result\":\"SUCCESS\",\"status\":\"CAPTURED\",\"pgTxId\":\"PGTX-CAP\"}"));

        worker.pollAndRun();
        assertThat(jobStatus(key)).isEqualTo("UNKNOWN");
        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.PAYMENT_PENDING);

        jdbc.update("UPDATE payment_job SET checked_at = ? WHERE idempotency_key = ?", LocalDateTime.now().minusSeconds(10), key);
        worker.requeryUnknown();

        assertThat(jobStatus(key)).isEqualTo("SUCCESS");
        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.CONFIRMED);
        assertThat(PG.requestsTo("/pg/captures")).hasSize(1);   // 다시 확정을 보내지 않고 조회만 했다
        assertThat(PG.requestsTo("/pg/inquire").get(0).getBody().readUtf8()).contains(key);
    }

    @Test
    @DisplayName("PG가 모른다(NONE)고 하면 확정 작업을 다시 보낸다. 요청 키는 같다")
    void inquireNoneResendsSameKey() {
        GroupBuy g = groupBuy(3, 1);
        Participation p = heldWithCaptureJob(g, account());
        String key = "P" + p.getId() + "-CAPTURE-1";
        PG.program("/pg/captures", FakePg.disconnect());   // 첫 호출: 처리 전에 끊김

        worker.pollAndRun();
        jdbc.update("UPDATE payment_job SET checked_at = ? WHERE idempotency_key = ?", LocalDateTime.now().minusSeconds(10), key);
        worker.requeryUnknown();   // 기본 조회 응답: NONE → PENDING으로 되돌림
        assertThat(jobStatus(key)).isEqualTo("PENDING");
        worker.pollAndRun();       // 기본 확정 응답: 성공

        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.CONFIRMED);
        List<RecordedRequest> sent = PG.requestsTo("/pg/captures");
        assertThat(sent).hasSize(2);
        assertThat(sent.get(0).getBody().readUtf8()).isEqualTo(sent.get(1).getBody().readUtf8());
    }

    @Test
    @DisplayName("요청 실패(INJECTED_FAILURE)는 같은 키로 백오프 뒤 다시 보낸다")
    void injectedFailureIsRetried() {
        GroupBuy g = groupBuy(3, 1);
        Participation p = heldWithCaptureJob(g, account());
        String key = "P" + p.getId() + "-CAPTURE-1";
        PG.program("/pg/captures", FakePg.json(200, "{\"result\":\"FAIL\",\"status\":\"NONE\",\"failCode\":\"INJECTED_FAILURE\"}"));

        worker.pollAndRun();
        assertThat(jobStatus(key)).isEqualTo("PENDING");
        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.PAYMENT_PENDING);
        worker.pollAndRun();   // 백오프 시간이 안 지났으므로 아직 안 집는다
        assertThat(PG.requestsTo("/pg/captures")).hasSize(1);

        jdbc.update("UPDATE payment_job SET next_run_at = ? WHERE idempotency_key = ?", LocalDateTime.now().minusSeconds(1), key);
        worker.pollAndRun();

        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.CONFIRMED);
        List<RecordedRequest> sent = PG.requestsTo("/pg/captures");
        assertThat(sent).hasSize(2);
        assertThat(sent.get(1).getBody().readUtf8()).contains("\"idempotencyKey\":\"" + key + "\"");
    }

    @Test
    @DisplayName("콜백이 5초 안에 안 오면 작업자가 같은 키로 재조회해 보류 결과를 받는다 (U-11 10초)")
    void lostCallbackIsRecoveredByInquiry() {
        GroupBuy g = groupBuy(3, 1);
        Account a = account();
        Participation p = join(a, g);
        String key = requestHold(a, p).orderId();
        PG.program("/pg/inquire", FakePg.json(200, "{\"idempotencyKey\":\"" + key
                + "\",\"result\":\"SUCCESS\",\"status\":\"HELD\",\"pgTxId\":\"PGTX-9\"}"));

        worker.requeryUnknown();   // 만든 지 5초가 안 됐다: 조회하지 않는다
        assertThat(PG.requestsTo("/pg/inquire")).isEmpty();

        jdbc.update("UPDATE payment_job SET created_at = ? WHERE idempotency_key = ?", LocalDateTime.now().minusSeconds(6), key);
        worker.requeryUnknown();

        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.PAYMENT_PENDING);
        assertThat(jobStatus(key)).isEqualTo("SUCCESS");
        assertThat(PG.requestsTo("/pg/inquire").get(0).getBody().readUtf8()).contains(key);
    }

    @Test
    @DisplayName("보류 조회가 NONE이면(사용자가 아직 결제창에 있음) 기다리고, 결과 모름이 이어지면 U-11이 확인 지연을 알린다")
    void holdInquiryNoneKeepsWaitingAndUnknownBecomesDelayed() {
        GroupBuy g = groupBuy(3, 1);
        Account a = account();
        Participation p = join(a, g);
        String key = requestHold(a, p).orderId();
        jdbc.update("UPDATE payment_job SET created_at = ? WHERE idempotency_key = ?", LocalDateTime.now().minusSeconds(6), key);

        worker.requeryUnknown();   // 기본 조회 응답: NONE
        assertThat(jobStatus(key)).isEqualTo("PENDING");
        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.SEATED);
        assertThat(paymentService.getPaymentResult(a.getId(), p.getId()).phase().name()).isEqualTo("AWAITING_WINDOW");

        jdbc.update("UPDATE payment_job SET checked_at = ? WHERE idempotency_key = ?", LocalDateTime.now().minusSeconds(6), key);
        PG.program("/pg/inquire", FakePg.disconnect());
        worker.requeryUnknown();   // PG 무응답 → 결과 모름
        assertThat(jobStatus(key)).isEqualTo("UNKNOWN");
        assertThat(paymentService.getPaymentResult(a.getId(), p.getId()).phase().name()).isEqualTo("CONFIRMING");

        jdbc.update("UPDATE payment_job SET unknown_since = ? WHERE idempotency_key = ?", LocalDateTime.now().minusSeconds(6), key);
        assertThat(paymentService.getPaymentResult(a.getId(), p.getId()).phase().name()).isEqualTo("DELAYED");
        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.SEATED);   // 결과 모름의 자리는 복구 때까지 잡아 둔다
    }
}
