package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tipping.auth.entity.Account;
import com.tipping.auth.entity.Role;
import com.tipping.global.security.JwtProvider;
import com.tipping.groupbuy.dto.GroupBuyCreateRequest;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.risk.entity.RiskGrade;
import com.tipping.risk.repository.RiskGradeRepository;
import com.tipping.risk.repository.RiskSignalRepository;
import com.tipping.risk.service.RiskAssessmentJob;
import com.tipping.risk.service.TurnstileCaptchaVerifier;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import okhttp3.mockwebserver.MockResponse;
import okhttp3.mockwebserver.MockWebServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

// 확인 문제 (U-15, QA-4): 오픈 1분 전 판정, 확인 문제 풀기, 참여하기 거절, 개발용·Turnstile 검증기
class RiskTest extends PaymentTestBase {

    @Autowired JwtProvider jwtProvider;
    @Autowired RiskAssessmentJob assessmentJob;
    @Autowired RiskGradeRepository riskGradeRepository;
    @Autowired RiskSignalRepository riskSignalRepository;

    private String bearer(Account a) {
        return "Bearer " + jwtProvider.createAccessToken(a.getId(), Role.USER);
    }

    private GroupBuy upcoming(LocalDateTime openAt) {
        return groupBuyRepository.save(GroupBuy.create(new GroupBuyCreateRequest("위험 판정 공구", "설명", 5000, "GENERAL", 1, 5,
                openAt, openAt.plusDays(3), Map.of())));
    }

    private void visit(Account a, GroupBuy g, String deviceId) throws Exception {
        mvc.perform(post("/api/group-buys/" + g.getId() + "/risk/visits").header("Authorization", bearer(a))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"deviceId\":\"" + deviceId + "\"}"))
                .andExpect(status().isOk());
    }

    private String riskStatus(Account a, GroupBuy g) throws Exception {
        String body = mvc.perform(get("/api/group-buys/" + g.getId() + "/risk/status").header("Authorization", bearer(a)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return new ObjectMapper().readTree(body).path("data").path("status").asText();
    }

    private void opensIn(GroupBuy g, long seconds) {
        jdbc.update("UPDATE group_buy SET open_at = ? WHERE id = ?", LocalDateTime.now().plusSeconds(seconds), g.getId());
    }

    @Test
    @DisplayName("접속 신호: 같은 (계정, 공구, 기기)는 한 번만 남고, deviceId가 비면 400, 없는 공구는 404")
    void recordVisit() throws Exception {
        Account a = account();
        GroupBuy g = upcoming(LocalDateTime.now().plusMinutes(10));
        visit(a, g, "dev-1");
        visit(a, g, "dev-1");
        visit(a, g, "dev-2");
        assertThat(riskSignalRepository.count()).isEqualTo(2);
        mvc.perform(post("/api/group-buys/" + g.getId() + "/risk/visits").header("Authorization", bearer(a))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"deviceId\":\" \"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("C001"));
        mvc.perform(post("/api/group-buys/999999/risk/visits").header("Authorization", bearer(a))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"deviceId\":\"d\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("G001"));
        mvc.perform(post("/api/group-buys/" + g.getId() + "/risk/visits").contentType(MediaType.APPLICATION_JSON)
                .content("{\"deviceId\":\"d\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("오픈 1분 전 판정: 미접속·같은 기기 4계정은 SUSPECT, 정상 접속은 NORMAL. 다시 돌려도 같다")
    void assessmentMarksSuspects() throws Exception {
        GroupBuy g = upcoming(LocalDateTime.now().plusMinutes(10));
        Account human = account();
        Account macro = account();   // 화면에 한 번도 안 들어옴
        List<Account> farm = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            farm.add(account());
        }
        visit(human, g, "human-phone");
        for (Account a : farm) {
            visit(a, g, "shared-device");
        }
        opensIn(g, 30);

        assessmentJob.assessBeforeOpen();

        assertThat(riskStatus(human, g)).isEqualTo("NORMAL");
        assertThat(riskStatus(macro, g)).isEqualTo("SUSPECT");
        assertThat(riskGradeRepository.findByAccountIdAndGroupBuyId(macro.getId(), g.getId()).orElseThrow().getReasons())
                .isEqualTo("NO_VISIT");
        for (Account a : farm) {
            assertThat(riskStatus(a, g)).isEqualTo("SUSPECT");
            assertThat(riskGradeRepository.findByAccountIdAndGroupBuyId(a.getId(), g.getId()).orElseThrow().getReasons())
                    .isEqualTo("SHARED_DEVICE");
        }
        long rows = riskGradeRepository.countByGroupBuyId(g.getId());
        assessmentJob.assess(g.getId());   // 같은 SQL을 다시 돌려도 행이 늘지 않는다
        assertThat(riskGradeRepository.countByGroupBuyId(g.getId())).isEqualTo(rows).isEqualTo(5);
    }

    @Test
    @DisplayName("같은 분에 가입한 계정이 20개 이상이면 몰림으로 의심한다(접속했어도). 오래 전에 가입한 계정은 정상")
    void burstSignup() throws Exception {
        GroupBuy g = upcoming(LocalDateTime.now().plusMinutes(10));
        List<Account> burst = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            Account a = account();
            burst.add(a);
            visit(a, g, "device-" + i);
        }
        Account old = account();
        visit(old, g, "old-device");
        jdbc.update("UPDATE account SET created_at = '2026-12-03 10:15:30.000000'");
        jdbc.update("UPDATE account SET created_at = '2026-11-20 09:00:00.000000' WHERE id = ?", old.getId());
        opensIn(g, 30);

        assessmentJob.assessBeforeOpen();

        for (Account a : burst) {
            assertThat(riskGradeRepository.findByAccountIdAndGroupBuyId(a.getId(), g.getId()).orElseThrow().getReasons())
                    .isEqualTo("BURST_SIGNUP");
        }
        assertThat(riskStatus(old, g)).isEqualTo("NORMAL");
    }

    @Test
    @DisplayName("의심 계정은 오픈 전에 확인 문제를 풀면 참여할 수 있고, 못 풀면 오픈 뒤 참여가 P003으로 거절된다")
    void challengeThenJoin() throws Exception {
        GroupBuy g = upcoming(LocalDateTime.now().plusMinutes(10));
        Account human = account();
        Account solver = account();     // 미접속 → 의심 → 풂
        Account lazy = account();       // 미접속 → 의심 → 안 풂
        visit(human, g, "human-phone");
        opensIn(g, 30);
        assessmentJob.assessBeforeOpen();

        // 정상 계정에는 문제가 없다
        mvc.perform(get("/api/group-buys/" + g.getId() + "/risk/challenge").header("Authorization", bearer(human)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("R002"));
        // 의심 계정은 문제를 받는다. 틀리면 R001, 다시 풀 수 있고, 맞으면 VERIFIED
        mvc.perform(get("/api/group-buys/" + g.getId() + "/risk/challenge").header("Authorization", bearer(solver)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.challengeId").isNotEmpty())
                .andExpect(jsonPath("$.data.siteKey").isNotEmpty());
        String wrong = "{\"challengeId\":\"c-1\",\"answer\":\"nope\"}";
        mvc.perform(post("/api/group-buys/" + g.getId() + "/risk/challenge").header("Authorization", bearer(solver))
                        .contentType(MediaType.APPLICATION_JSON).content(wrong))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("R001"));
        assertThat(riskStatus(solver, g)).isEqualTo("SUSPECT");
        mvc.perform(post("/api/group-buys/" + g.getId() + "/risk/challenge").header("Authorization", bearer(solver))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"challengeId\":\"c-1\",\"answer\":\"pass\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("VERIFIED"));
        assertThat(riskStatus(solver, g)).isEqualTo("VERIFIED");
        // 판정을 다시 돌려도 VERIFIED는 그대로다
        assessmentJob.assess(g.getId());
        assertThat(riskStatus(solver, g)).isEqualTo("VERIFIED");

        // 오픈: 참여하기. 정상·푼 계정은 통과, 안 푼 계정은 P003
        jdbc.update("UPDATE group_buy SET open_at = ? WHERE id = ?", LocalDateTime.now().minusSeconds(1), g.getId());
        mvc.perform(post("/api/group-buys/" + g.getId() + "/participations").header("Authorization", bearer(human)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SEATED"));
        mvc.perform(post("/api/group-buys/" + g.getId() + "/participations").header("Authorization", bearer(solver)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("SEATED"));
        mvc.perform(post("/api/group-buys/" + g.getId() + "/participations").header("Authorization", bearer(lazy)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("P003"));
        // 오픈 뒤에는 문제를 풀 수 없다
        mvc.perform(get("/api/group-buys/" + g.getId() + "/risk/challenge").header("Authorization", bearer(lazy)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("R002"));
    }

    @Test
    @DisplayName("판정 대상이 아닌 공구(이미 오픈, 아직 먼 공구)에는 등급이 안 생기고 참여는 그대로 된다")
    void noAssessmentOutsideTheWindow() {
        GroupBuy far = upcoming(LocalDateTime.now().plusHours(1));
        GroupBuy open = groupBuy(3, 1);
        Account a = account();

        assessmentJob.assessBeforeOpen();

        assertThat(riskGradeRepository.countByGroupBuyId(far.getId())).isZero();
        assertThat(riskGradeRepository.countByGroupBuyId(open.getId())).isZero();
        assertThat(participationService.join(a.getId(), open.getId()).status().name()).isEqualTo("SEATED");
        RiskGrade none = riskGradeRepository.findByAccountIdAndGroupBuyId(a.getId(), open.getId()).orElse(null);
        assertThat(none).isNull();
    }

    @Test
    @DisplayName("Turnstile 검증기: success=true면 통과, false·HTTP 오류·응답 없음은 오답(닫힌 쪽으로)")
    void turnstileVerifier() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.start();
            TurnstileCaptchaVerifier verifier = new TurnstileCaptchaVerifier("test-secret",
                    server.url("/turnstile/v0/siteverify").toString(), new ObjectMapper());

            server.enqueue(new MockResponse().setBody("{\"success\":true}").addHeader("Content-Type", "application/json"));
            assertThat(verifier.verify("c1", "token-ok")).isTrue();
            var request = server.takeRequest();
            assertThat(request.getBody().readUtf8()).isEqualTo("secret=test-secret&response=token-ok");

            server.enqueue(new MockResponse().setBody("{\"success\":false,\"error-codes\":[\"invalid-input-response\"]}"));
            assertThat(verifier.verify("c2", "token-bad")).isFalse();
            server.enqueue(new MockResponse().setResponseCode(500).setBody("{}"));
            assertThat(verifier.verify("c3", "token")).isFalse();
            server.enqueue(new MockResponse().setBody("not json"));
            assertThat(verifier.verify("c4", "token")).isFalse();
        }
        // 서버가 없으면(연결 실패) 오답
        TurnstileCaptchaVerifier unreachable = new TurnstileCaptchaVerifier("s", "http://127.0.0.1:1/x", new ObjectMapper());
        assertThat(unreachable.verify("c5", "token")).isFalse();
    }
}
