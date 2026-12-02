package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.tipping.auth.entity.Account;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.participation.entity.Participation;
import com.tipping.payment.entity.CaptureJob;
import com.tipping.payment.entity.PaymentJob;
import com.tipping.payment.entity.PaymentResult;
import com.tipping.payment.entity.ReleaseJob;
import com.tipping.payment.service.PaymentMethod;
import com.tipping.payment.service.PaymentMethodRegistry;
import java.util.HashSet;
import java.util.List;
import java.util.function.BiFunction;
import java.util.stream.Stream;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.RecordedRequest;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

// 결제 수단 계약 테스트 (QA-1 04-1 검증 3·4). 레지스트리가 가진 **모든** PaymentMethod 빈을 돈다.
// 새 결제 수단은 이 파일을 고치지 않아도 자동으로 이 계약을 받는다.
// 계약: 코드가 비어 있지 않고 유일 / final execute·requery가 같은 판정·같은 상태 전이 / 멱등 키는 바뀌지 않는다 / 호출 전 기록(SENT)
class PaymentMethodContractTest extends PaymentTestBase {

    @Autowired PaymentMethodRegistry registry;

    // PG가 돌려줄 수 있는 결과들과 티핑이 내려야 할 판정 (pg-contract 6.1·8절)
    private record Outcome(String name, MockResponse response, PaymentResult expected) {
    }

    private static List<Outcome> outcomes() {
        return List.of(
                new Outcome("성공", FakePg.json(200, "{\"result\":\"SUCCESS\",\"status\":\"CAPTURED\",\"pgTxId\":\"PGTX-C\"}"),
                        PaymentResult.SUCCESS),
                new Outcome("실패", FakePg.json(200, "{\"result\":\"FAIL\",\"status\":\"NONE\",\"failCode\":\"CARD_DECLINED\"}"),
                        PaymentResult.FAIL),
                new Outcome("PG도 처리 중", FakePg.json(202, "{\"result\":\"UNKNOWN\",\"status\":\"PROCESSING\"}"),
                        PaymentResult.UNKNOWN),
                new Outcome("5xx", FakePg.json(503, "{}"), PaymentResult.UNKNOWN),
                new Outcome("응답 없음", FakePg.disconnect(), PaymentResult.UNKNOWN));
    }

    private static final List<BiFunction<Participation, String, PaymentJob>> JOB_KINDS =
            List.of((p, code) -> CaptureJob.create(p, code), (p, code) -> ReleaseJob.create(p, code));

    // 보류 키가 있는 참여(결제 요청을 한 번 한 상태)와 그 참여의 확정·해제 작업
    private PaymentJob newJob(PaymentMethod method, int kind) {
        resetWorld();
        Account a = account();
        GroupBuy g = groupBuy(5, 1);
        Participation p = join(a, g);
        requestHold(a, p);
        return paymentJobRepository.save(JOB_KINDS.get(kind)
                .apply(participationRepository.findById(p.getId()).orElseThrow(), method.code()));
    }

    private PaymentJob reload(PaymentJob job) {
        return paymentJobRepository.findById(job.getId()).orElseThrow();
    }

    @Test
    void registryHasMethodsWithUniqueNonBlankCodesAndNames() {
        List<PaymentMethod> all = registry.all();
        assertThat(all).isNotEmpty();
        assertThat(all).allSatisfy(m -> {
            assertThat(m.code()).isNotBlank();
            assertThat(m.name()).isNotBlank();
            assertThat(registry.get(m.code())).isSameAs(m);
        });
        assertThat(new HashSet<>(all.stream().map(PaymentMethod::code).toList())).hasSameSizeAs(all);
    }

    @Test
    void catalogApiListsExactlyTheRegisteredMethods() throws Exception {
        List<PaymentMethod> all = registry.all();
        // 레지스트리 순서 그대로, 코드와 이름이 그대로 나온다 (프론트가 하드코딩하지 않는다)
        ResultActions response = mvc.perform(get("/api/payment-methods"))
                .andExpect(jsonPath("$.data.length()").value(all.size()));
        for (int i = 0; i < all.size(); i++) {
            response.andExpect(jsonPath("$.data[" + i + "].code").value(all.get(i).code()))
                    .andExpect(jsonPath("$.data[" + i + "].name").value(all.get(i).name()));
        }
    }

    @TestFactory
    Stream<DynamicTest> executeJudgesEveryOutcomeAndRecordsBeforeCall() {
        return registry.all().stream().flatMap(m -> Stream.of(0, 1).flatMap(kind -> outcomes().stream()
                .map(o -> DynamicTest.dynamicTest(m.code() + " execute " + (kind == 0 ? "확정" : "해제") + ": " + o.name(), () -> {
                    PaymentJob job = newJob(m, kind);
                    PG.program(job.requestPath(), o.response());

                    PaymentResult result = m.execute(job);

                    PaymentJob saved = reload(job);
                    assertThat(result).isEqualTo(o.expected());
                    assertThat(saved.getStatus()).isEqualTo(o.expected());
                    assertThat(saved.getAttempts()).isEqualTo(1);               // 호출 전 기록
                    assertThat(saved.getSentAt()).isNotNull();
                    assertThat(saved.getIdempotencyKey()).isEqualTo(job.getIdempotencyKey());   // 키는 그대로
                    assertThat(saved.getUnknownSince() != null).isEqualTo(o.expected() == PaymentResult.UNKNOWN);
                    if (o.expected() == PaymentResult.FAIL) {
                        assertThat(saved.getFailCode()).isEqualTo("CARD_DECLINED");
                    }
                    List<RecordedRequest> sent = PG.requestsTo(job.requestPath());
                    assertThat(sent).hasSize(1);
                    assertThat(sent.get(0).getBody().readUtf8()).contains("\"idempotencyKey\":\"" + job.getIdempotencyKey() + "\"");
                    assertThat(sent.get(0).getHeader("X-Signature")).isNotBlank();   // 서명 헤더
                }))));
    }

    @TestFactory
    Stream<DynamicTest> requeryJudgesEveryOutcomeLikeExecuteWithSameKey() {
        return registry.all().stream().flatMap(m -> outcomes().stream()
                .map(o -> DynamicTest.dynamicTest(m.code() + " requery: " + o.name() + " → execute와 같은 판정", () -> {
                    PaymentJob job = newJob(m, 0);
                    PG.program(job.requestPath(), FakePg.disconnect());   // 먼저 결과 모름을 만든다
                    assertThat(m.execute(job)).isEqualTo(PaymentResult.UNKNOWN);
                    PG.program("/pg/inquire", o.response());

                    PaymentResult result = m.requery(job);

                    assertThat(result).isEqualTo(o.expected());
                    assertThat(reload(job).getStatus()).isEqualTo(o.expected());
                    List<RecordedRequest> inquiries = PG.requestsTo("/pg/inquire");
                    assertThat(inquiries).hasSize(1);
                    assertThat(inquiries.get(0).getBody().readUtf8())
                            .contains("\"idempotencyKey\":\"" + job.getIdempotencyKey() + "\"");   // 조회도 같은 키
                })));
    }

    @TestFactory
    Stream<DynamicTest> pgUnawareInquiryGoesBackToPendingAndResendsWithSameKey() {
        return registry.all().stream().map(m -> DynamicTest.dynamicTest(m.code() + " 조회가 NONE이면 PENDING, 다시 보내도 같은 요청", () -> {
            PaymentJob job = newJob(m, 0);
            PG.program(job.requestPath(), FakePg.disconnect(), FakePg.json(200, "{\"result\":\"SUCCESS\",\"status\":\"CAPTURED\"}"));
            assertThat(m.execute(job)).isEqualTo(PaymentResult.UNKNOWN);
            // 기본 조회 응답: 받은 적 없음(NONE)
            assertThat(m.requery(job)).isEqualTo(PaymentResult.PENDING);
            assertThat(reload(job).getStatus()).isEqualTo(PaymentResult.PENDING);

            assertThat(m.execute(job)).isEqualTo(PaymentResult.SUCCESS);

            List<RecordedRequest> sent = PG.requestsTo(job.requestPath());
            assertThat(sent).hasSize(2);
            assertThat(sent.get(0).getBody().readUtf8()).isEqualTo(sent.get(1).getBody().readUtf8());   // 같은 멱등 키·같은 본문
            assertThat(reload(job).getAttempts()).isEqualTo(2);
        }));
    }

    @TestFactory
    Stream<DynamicTest> firstDefiniteResultWins() {
        return registry.all().stream().map(m -> DynamicTest.dynamicTest(m.code() + " 확정된 결과는 늦은 조회가 되돌리지 못한다", () -> {
            PaymentJob job = newJob(m, 0);
            PG.program(job.requestPath(), FakePg.json(200, "{\"result\":\"SUCCESS\",\"status\":\"CAPTURED\"}"));
            assertThat(m.execute(job)).isEqualTo(PaymentResult.SUCCESS);
            PG.program("/pg/inquire", FakePg.disconnect());

            m.requery(job);

            assertThat(reload(job).getStatus()).isEqualTo(PaymentResult.SUCCESS);
        }));
    }
}
