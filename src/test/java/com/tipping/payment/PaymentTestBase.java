package com.tipping.payment;

import com.tipping.auth.entity.Account;
import com.tipping.auth.repository.AccountRepository;
import com.tipping.groupbuy.dto.GroupBuyCreateRequest;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.participation.repository.ParticipationRepository;
import com.tipping.participation.service.ParticipationService;
import com.tipping.payment.client.PgSignature;
import com.tipping.payment.dto.PaymentHoldRequest;
import com.tipping.payment.dto.PaymentHoldResponse;
import com.tipping.payment.repository.PaymentJobRepository;
import com.tipping.payment.service.PaymentService;
import com.tipping.payment.service.PgHealthMonitor;
import com.tipping.support.TestDataCleaner;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

// 결제 테스트 공통 준비. 가짜 PG(MockWebServer)는 JVM에서 하나만 띄우고 테스트마다 비운다.
// 스케줄러는 꺼져 있다(tipping.scheduling.enabled=false). 테스트가 작업자·스케줄러 메서드를 직접 부른다.
@SpringBootTest
@AutoConfigureMockMvc
abstract class PaymentTestBase {

    static final FakePg PG = new FakePg();

    @DynamicPropertySource
    static void pgProperties(DynamicPropertyRegistry registry) {
        registry.add("tipping.pg.internal-url", PG::url);
        registry.add("tipping.pg.public-url", PG::url);
        registry.add("tipping.pg.shared-secret", () -> "test-shared-secret");
        registry.add("tipping.pg.calls-per-second", () -> "1000");
    }

    @Autowired MockMvc mvc;
    @Autowired TestDataCleaner cleaner;
    @Autowired AccountRepository accountRepository;
    @Autowired GroupBuyRepository groupBuyRepository;
    @Autowired ParticipationRepository participationRepository;
    @Autowired PaymentJobRepository paymentJobRepository;
    @Autowired ParticipationService participationService;
    @Autowired PaymentService paymentService;
    @Autowired PgSignature pgSignature;
    @Autowired JdbcTemplate jdbc;
    @Autowired StringRedisTemplate redis;
    @Autowired PgHealthMonitor pgHealthMonitor;

    @BeforeEach
    void resetWorld() {
        pgHealthMonitor.markRecovered();   // 앞 테스트가 장애 상태를 남기지 않게
        cleaner.clean();
        PG.reset();
    }

    private int accountSeq;

    Account account() {
        int n = ++accountSeq;
        return accountRepository.save(Account.create("pay" + n + "-" + System.nanoTime() + "@test.dev", "pw", "결제" + n));
    }

    GroupBuy groupBuy(int capacity, int target) {
        LocalDateTime open = LocalDateTime.now().minusMinutes(1);
        return groupBuyRepository.save(GroupBuy.create(new GroupBuyCreateRequest("결제 테스트 공구", "설명", 10000, "GENERAL",
                target, capacity, open, open.plusDays(7), Map.of())));
    }

    // 참여하기: 자리가 있으면 SEATED인 참여를 돌려준다
    Participation join(Account a, GroupBuy g) {
        participationService.join(a.getId(), g.getId());
        return participationRepository.findByGroupBuyIdAndAccountId(g.getId(), a.getId()).orElse(null);
    }

    PaymentHoldResponse requestHold(Account a, Participation p) {
        return paymentService.requestHold(a.getId(), p.getId(), new PaymentHoldRequest("CARD", Map.of()));
    }

    // 결제창이 끝난 뒤 PG가 보내는 서명된 콜백
    void callback(String key, Long participationId, String result) {
        byte[] raw = callbackBody(key, participationId, result);
        paymentService.recordHoldResult(raw, pgSignature.sign(raw));
    }

    byte[] callbackBody(String key, Long participationId, String result) {
        return ("{\"idempotencyKey\":\"" + key + "\",\"participationId\":" + participationId
                + ",\"amount\":10000,\"methodCode\":\"CARD\",\"result\":\"" + result + "\",\"pgTxId\":\"PGTX-1\"}")
                .getBytes(StandardCharsets.UTF_8);
    }

    ParticipationStatus statusOf(Participation p) {
        return participationRepository.findById(p.getId()).orElseThrow().getStatus();
    }

    ParticipationStatus statusOf(Account a, GroupBuy g) {
        return participationRepository.findByGroupBuyIdAndAccountId(g.getId(), a.getId())
                .map(Participation::getStatus).orElse(null);
    }

    int remainingSeats(GroupBuy g) {
        return groupBuyRepository.findById(g.getId()).orElseThrow().getRemainingSeats();
    }

    int jobCount(String type) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM payment_job WHERE job_type = ?", Integer.class, type);
        return n == null ? 0 : n;
    }

    String jobStatus(String key) {
        return jdbc.queryForObject("SELECT status FROM payment_job WHERE idempotency_key = ?", String.class, key);
    }
}
