package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tipping.auth.entity.Account;
import com.tipping.auth.entity.Role;
import com.tipping.global.exception.BusinessException;
import com.tipping.global.security.JwtProvider;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.payment.dto.PaymentHoldResponse;
import com.tipping.payment.service.PaymentErrorCode;
import com.tipping.payment.service.PaymentExpiryScheduler;
import java.time.LocalDateTime;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

// 결제 요청 → 서명된 창 주소 → 콜백 → 조건부 전이, 반납과 새치기 없는 승격, 만료, PG 장애
class PaymentFlowTest extends PaymentTestBase {

    @Autowired PaymentExpiryScheduler expiryScheduler;
    @Autowired JwtProvider jwtProvider;

    @Test
    @DisplayName("결제 요청 → 콜백 SUCCESS → PAYMENT_PENDING. 같은 콜백을 또 받아도 결과는 하나다 (멱등)")
    void requestHoldThenCallback() {
        GroupBuy g = groupBuy(5, 2);
        Account a = account();
        Participation p = join(a, g);
        assertThat(p.getStatus()).isEqualTo(ParticipationStatus.SEATED);

        PaymentHoldResponse res = requestHold(a, p);
        assertThat(res.orderId()).isEqualTo("P" + p.getId() + "-HOLD-1");
        assertThat(res.paymentWindowUrl()).startsWith(PG.url() + "/pay?participationId=" + p.getId() + "&amount=10000");

        callback(res.orderId(), p.getId(), "SUCCESS");
        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.PAYMENT_PENDING);
        callback(res.orderId(), p.getId(), "SUCCESS");
        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.PAYMENT_PENDING);
        assertThat(jobCount("RELEASE")).isZero();
        assertThat(jobStatus(res.orderId())).isEqualTo("SUCCESS");
        assertThat(paymentService.getPaymentResult(a.getId(), p.getId()).phase().name()).isEqualTo("HELD");
    }

    @Test
    @DisplayName("같은 참여에서 결제하기를 두 번 눌러도 보류 작업은 하나, 키와 주소가 같다 (R2)")
    void requestHoldTwiceIsIdempotent() {
        GroupBuy g = groupBuy(5, 2);
        Account a = account();
        Participation p = join(a, g);

        PaymentHoldResponse first = requestHold(a, p);
        PaymentHoldResponse second = requestHold(a, p);

        assertThat(second.orderId()).isEqualTo(first.orderId());
        assertThat(second.paymentWindowUrl()).isEqualTo(first.paymentWindowUrl());
        assertThat(jobCount("HOLD")).isEqualTo(1);
    }

    @Test
    @DisplayName("결제창 주소의 서명이 계약대로다 (pg-contract 4.2절 시험값)")
    void windowUrlSignatureMatchesContract() {
        // secret test-shared-secret 의 문서 시험값
        assertThat(pgSignature.signWindow(7, 39000, "P7-HOLD-1", "CARD",
                "http://localhost:5173/payments/return?participationId=7", "http://localhost:8080/api/pg/callback", 1796227200L))
                .isEqualTo("2ee7b34380afe5a19c3811a69ff5620264fcfd9ce939226681b84fe963914715");
        assertThat(pgSignature.sign("{\"idempotencyKey\":\"P7-HOLD-1\",\"participationId\":7,\"amount\":39000,\"result\":\"SUCCESS\"}"
                .getBytes()))
                .isEqualTo("28fe570fa27bd0c0a7087754a98ec1db021a551a7c716b0f1ece3c4a1fcea701");
    }

    @Test
    @DisplayName("콜백: JWT 없이 서명만으로 들어오고(permitAll), 서명이 틀리면 401")
    void callbackNeedsSignatureNotJwt() throws Exception {
        GroupBuy g = groupBuy(5, 2);
        Account a = account();
        Participation p = join(a, g);
        String key = requestHold(a, p).orderId();
        byte[] raw = callbackBody(key, p.getId(), "SUCCESS");

        mvc.perform(post("/api/pg/callback").contentType(MediaType.APPLICATION_JSON).header("X-Signature", "bad").content(raw))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("Y006"));
        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.SEATED);

        mvc.perform(post("/api/pg/callback").contentType(MediaType.APPLICATION_JSON)
                        .header("X-Signature", pgSignature.sign(raw)).content(raw))
                .andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.PAYMENT_PENDING);
    }

    @Test
    @DisplayName("HTTP로 결제하기 → 결제 결과(폴링) → 내 참여 내역 (U-09·U-11·U-12)")
    void httpFlow() throws Exception {
        GroupBuy g = groupBuy(5, 2);
        Account a = account();
        Participation p = join(a, g);
        String bearer = "Bearer " + jwtProvider.createAccessToken(a.getId(), Role.USER);

        mvc.perform(post("/api/participations/" + p.getId() + "/payment").header("Authorization", bearer)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"methodCode\":\"CARD\",\"inputValues\":{}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.orderId").value("P" + p.getId() + "-HOLD-1"));
        mvc.perform(get("/api/participations/" + p.getId() + "/payment-result").header("Authorization", bearer))
                .andExpect(jsonPath("$.data.phase").value("AWAITING_WINDOW"));

        callback("P" + p.getId() + "-HOLD-1", p.getId(), "SUCCESS");

        mvc.perform(get("/api/participations/" + p.getId() + "/payment-result").header("Authorization", bearer))
                .andExpect(jsonPath("$.data.phase").value("HELD"))
                .andExpect(jsonPath("$.data.confirmedOrder").value(1))
                .andExpect(jsonPath("$.data.capacity").value(5));
        mvc.perform(get("/api/me/participations").header("Authorization", bearer))
                .andExpect(jsonPath("$.data[0].status").value("PAYMENT_PENDING"))
                .andExpect(jsonPath("$.data[0].methodName").value("카드"))
                .andExpect(jsonPath("$.data[0].canCancel").value(true))
                .andExpect(jsonPath("$.data[0].amount").value(10000));

        // 남의 참여는 P006
        String other = "Bearer " + jwtProvider.createAccessToken(account().getId(), Role.USER);
        mvc.perform(get("/api/participations/" + p.getId()).header("Authorization", other))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("P006"));
    }

    @Test
    @DisplayName("카탈로그 API: 물품 종류·결제 수단은 레지스트리의 구현체 그대로 나온다 (QA-1)")
    void catalogComesFromRegistries() throws Exception {
        mvc.perform(get("/api/item-types"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.code=='GENERAL')].name").value("일반 물품"));
        mvc.perform(get("/api/payment-methods"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.code=='CARD')].name").value("카드"));
    }

    @Test
    @DisplayName("결제 실패 콜백 → 자리 반납, 대기 맨 앞 사람이 자리를 받는다")
    void failedHoldReturnsSeatToNextWaiter() {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Account b = account();
        Participation p = join(a, g);
        join(b, g);
        assertThat(statusOf(b, g)).isNull();   // 정원이 차서 대기 중

        callback(requestHold(a, p).orderId(), p.getId(), "FAIL");

        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.FAILED);
        assertThat(statusOf(b, g)).isEqualTo(ParticipationStatus.SEATED);
        assertThat(remainingSeats(g)).isZero();
    }

    @Test
    @DisplayName("결제 포기 → 맨 앞 대기자가 자리를 받고, 그 뒤에 줄 선 사람은 새치기하지 못한다 (R1)")
    void giveUpPromotesFrontWaiterWithoutQueueJumping() {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Account b = account();
        Account c = account();
        Account d = account();
        Participation p = join(a, g);
        join(b, g);
        join(c, g);

        paymentService.giveUp(a.getId(), p.getId());

        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.CANCELED);
        assertThat(statusOf(b, g)).isEqualTo(ParticipationStatus.SEATED);
        assertThat(statusOf(c, g)).isNull();
        assertThat(participationService.getPosition(c.getId(), g.getId()).aheadCount()).isZero();
        // 새로 들어온 사람도 자리를 못 받고 맨 뒤에 선다
        participationService.join(d.getId(), g.getId());
        assertThat(statusOf(d, g)).isNull();
        assertThat(participationService.getPosition(d.getId(), g.getId()).aheadCount()).isEqualTo(1);
        assertThat(remainingSeats(g)).isZero();
        assertThat(redis.opsForValue().get("groupbuy:" + g.getId() + ":seats")).isEqualTo("0");
    }

    @Test
    @DisplayName("대기자가 없으면 반납된 자리가 DB와 Redis에 하나씩 늘고 다음 참여자가 가져간다")
    void giveUpWithNoWaiterOpensSeat() {
        GroupBuy g = groupBuy(2, 1);
        Account a = account();
        Participation p = join(a, g);
        assertThat(remainingSeats(g)).isEqualTo(1);

        paymentService.giveUp(a.getId(), p.getId());

        assertThat(remainingSeats(g)).isEqualTo(2);
        assertThat(redis.opsForValue().get("groupbuy:" + g.getId() + ":seats")).isEqualTo("2");
        assertThat(participationService.join(account().getId(), g.getId()).status()).isEqualTo(ParticipationStatus.SEATED);
    }

    @Test
    @DisplayName("결제 기한이 지나면 만료 스케줄러가 자리를 반납하고 다음 대기자를 승격한다")
    void expiryReturnsSeat() {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Account b = account();
        Participation p = join(a, g);
        join(b, g);
        requestHold(a, p);
        jdbc.update("UPDATE participation SET pay_deadline = ? WHERE id = ?", LocalDateTime.now().minusSeconds(5), p.getId());

        expiryScheduler.expireDue();

        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.FAILED);
        assertThat(statusOf(b, g)).isEqualTo(ParticipationStatus.SEATED);
        // 결제창이 열려 있었으므로 늦은 보류에 대비해 해제 작업이 만들어진다
        assertThat(jobCount("RELEASE")).isEqualTo(1);
        assertThatThrownBy(() -> requestHold(a, p)).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(PaymentErrorCode.NOT_SEATED);
    }

    @Test
    @DisplayName("늦은 콜백(R3): 이미 만료된 참여에 보류 성공이 오면 상태는 그대로 두고 해제 작업을 만든다")
    void lateCallbackCreatesReleaseJob() {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Participation p = join(a, g);
        String key = requestHold(a, p).orderId();
        jdbc.update("UPDATE participation SET pay_deadline = ? WHERE id = ?", LocalDateTime.now().minusSeconds(5), p.getId());
        expiryScheduler.expireDue();
        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.FAILED);
        jdbc.update("DELETE FROM payment_job WHERE job_type = 'RELEASE'");   // 만료 때 만든 해제 작업을 지우고 콜백 경로만 본다

        callback(key, p.getId(), "SUCCESS");

        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.FAILED);
        assertThat(jobCount("RELEASE")).isEqualTo(1);
        assertThat(jobStatus("P" + p.getId() + "-RELEASE-1")).isEqualTo("PENDING");
        callback(key, p.getId(), "SUCCESS");   // 같은 콜백 재전송: 해제 작업은 여전히 하나
        assertThat(jobCount("RELEASE")).isEqualTo(1);
    }

    @Test
    @DisplayName("참여 취소(U-13): 마감 전 PAYMENT_PENDING이면 취소되고 보류 해제 작업과 반납이 일어난다")
    void cancelHeldParticipation() {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Account b = account();
        Participation p = join(a, g);
        join(b, g);
        callback(requestHold(a, p).orderId(), p.getId(), "SUCCESS");

        paymentService.cancel(a.getId(), p.getId());

        assertThat(statusOf(p)).isEqualTo(ParticipationStatus.CANCELED);
        assertThat(jobCount("RELEASE")).isEqualTo(1);
        assertThat(statusOf(b, g)).isEqualTo(ParticipationStatus.SEATED);
        assertThatThrownBy(() -> paymentService.cancel(a.getId(), p.getId())).isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(PaymentErrorCode.NOT_CANCELABLE);
    }

    @Test
    @DisplayName("PG 장애 중에는 결제하기를 막고 기한 만료도 멈춘다. 복구되면 멈춘 시간만큼 기한이 밀린다")
    void pgOutagePausesPayment() {
        GroupBuy g = groupBuy(2, 1);
        Account a = account();
        Participation p = join(a, g);
        // 6분 전에 자리를 받았고 기한이 4분 남았다. 장애는 5분 전에 시작했다.
        LocalDateTime deadline = LocalDateTime.now().plusMinutes(4);
        jdbc.update("UPDATE participation SET seated_at = ?, pay_deadline = ? WHERE id = ?",
                LocalDateTime.now().minusMinutes(6), deadline, p.getId());

        pgHealthMonitor.markFailure(LocalDateTime.now().minusMinutes(5));
        try {
            assertThatThrownBy(() -> requestHold(a, p)).isInstanceOf(BusinessException.class)
                    .extracting(e -> ((BusinessException) e).getErrorCode()).isEqualTo(PaymentErrorCode.PG_UNAVAILABLE);
            assertThat(participationService.getPosition(a.getId(), g.getId()).payPaused()).isTrue();
            jdbc.update("UPDATE participation SET pay_deadline = ? WHERE id = ?", LocalDateTime.now().minusSeconds(5), p.getId());
            expiryScheduler.expireDue();
            assertThat(statusOf(p)).isEqualTo(ParticipationStatus.SEATED);   // 멈춘 동안은 만료하지 않는다
            jdbc.update("UPDATE participation SET pay_deadline = ? WHERE id = ?", deadline, p.getId());
        } finally {
            pgHealthMonitor.markRecovered();
        }

        LocalDateTime extended = participationRepository.findById(p.getId()).orElseThrow().getPayDeadline();
        assertThat(extended).isAfter(deadline.plusMinutes(4));
        assertThat(pgHealthMonitor.isAvailable()).isTrue();
    }
}
