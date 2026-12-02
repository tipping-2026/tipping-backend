package com.tipping.payment;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tipping.auth.entity.Account;
import com.tipping.auth.entity.Role;
import com.tipping.global.security.JwtProvider;
import com.tipping.groupbuy.dto.GroupBuyCreateRequest;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.participation.entity.Participation;
import com.tipping.payment.dto.PaymentHoldRequest;
import com.tipping.payment.service.ClosingScheduler;
import com.tipping.payment.service.PaymentJobWorker;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

// 관리자 API (A-01, A-04~A-06): 권한, 목록, 현황, 참여자 명단, 마감 처리 진행, 결제 기록
class AdminApiTest extends PaymentTestBase {

    @Autowired JwtProvider jwtProvider;
    @Autowired ClosingScheduler closingScheduler;
    @Autowired PaymentJobWorker worker;

    private String admin() {
        return "Bearer " + jwtProvider.createAccessToken(0L, Role.ADMIN);
    }

    private Participation heldWithSize(Account a, GroupBuy g, String size) {
        participationService.join(a.getId(), g.getId());
        Participation p = participationRepository.findByGroupBuyIdAndAccountId(g.getId(), a.getId()).orElseThrow();
        String key = paymentService.requestHold(a.getId(), p.getId(), new PaymentHoldRequest("CARD", Map.of("size", size))).orderId();
        callback(key, p.getId(), "SUCCESS");
        return p;
    }

    private void closeNow(GroupBuy g) {
        jdbc.update("UPDATE group_buy SET close_at = ? WHERE id = ?", LocalDateTime.now().minusSeconds(1), g.getId());
    }

    @Test
    @DisplayName("관리자만 들어온다: 토큰이 없으면 401, 일반 사용자는 403")
    void onlyAdmins() throws Exception {
        mvc.perform(get("/api/admin/group-buys")).andExpect(status().isUnauthorized());
        String user = "Bearer " + jwtProvider.createAccessToken(account().getId(), Role.USER);
        mvc.perform(get("/api/admin/group-buys").header("Authorization", user)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/payments").param("keyword", "ab").header("Authorization", user))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/group-buys").header("Authorization", admin())).andExpect(status().isOk());
    }

    @Test
    @DisplayName("A-01 공구 관리 목록: 상태별로 거르고 인원·종류 이름·결과를 보여 준다")
    void groupBuyList() throws Exception {
        GroupBuy open = groupBuy(5, 2);
        LocalDateTime later = LocalDateTime.now().plusDays(1);
        GroupBuy scheduled = groupBuyRepository.save(GroupBuy.create(new GroupBuyCreateRequest("예정 공구", "설명", 5000,
                "GENERAL", 1, 3, later, later.plusDays(3), Map.of())));
        GroupBuy done = groupBuy(5, 1);
        participationService.join(account().getId(), done.getId());
        closeNow(done);
        closingScheduler.closeDue();   // 참여는 있지만 결제 보류가 없어 무산, 작업이 없으니 바로 종료

        mvc.perform(get("/api/admin/group-buys").header("Authorization", admin()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(3));
        mvc.perform(get("/api/admin/group-buys").param("status", "OPEN").header("Authorization", admin()))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(open.getId()))
                .andExpect(jsonPath("$.data[0].itemTypeName").value("일반 물품"))
                .andExpect(jsonPath("$.data[0].capacity").value(5))
                .andExpect(jsonPath("$.data[0].result").doesNotExist());
        mvc.perform(get("/api/admin/group-buys").param("status", "SCHEDULED").header("Authorization", admin()))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(scheduled.getId()));
        mvc.perform(get("/api/admin/group-buys").param("status", "FAILED").header("Authorization", admin()))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(done.getId()))
                .andExpect(jsonPath("$.data[0].result").value("FAILED"))
                .andExpect(jsonPath("$.data[0].joinedCount").value(1));
    }

    @Test
    @DisplayName("A-04 모집 중 현황과 참여자 명단(이름·상태·참여자 입력 항목)")
    void statusAndParticipants() throws Exception {
        GroupBuy g = groupBuy(2, 1);
        Account a = account();
        Account b = account();
        Account c = account();
        heldWithSize(a, g, "L");
        participationService.join(b.getId(), g.getId());
        participationService.join(c.getId(), g.getId());   // 정원 2: 대기

        mvc.perform(get("/api/admin/group-buys/" + g.getId() + "/status").header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.groupBuyStatus").value("OPEN"))
                .andExpect(jsonPath("$.data.joined").value(2))
                .andExpect(jsonPath("$.data.remaining").value(0))
                .andExpect(jsonPath("$.data.waiting").value(1))
                .andExpect(jsonPath("$.data.closingDone").value(0))
                .andExpect(jsonPath("$.data.closingUpdatedAt").doesNotExist());
        mvc.perform(get("/api/admin/group-buys/" + g.getId() + "/participants").header("Authorization", admin()))
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].name").value(a.getName()))
                .andExpect(jsonPath("$.data[0].status").value("PAYMENT_PENDING"))
                .andExpect(jsonPath("$.data[0].inputValues.size").value("L"))
                .andExpect(jsonPath("$.data[1].name").value(b.getName()))
                .andExpect(jsonPath("$.data[1].status").value("SEATED"));
        mvc.perform(get("/api/admin/group-buys/999999/status").header("Authorization", admin()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("G001"));
    }

    @Test
    @DisplayName("A-05 마감 후 일괄 처리 진행: 남음 → 재시도 중 → 완료, 마지막 갱신 시각")
    void closingProgress() throws Exception {
        GroupBuy g = groupBuy(5, 2);
        heldWithSize(account(), g, "M");
        heldWithSize(account(), g, "S");
        closeNow(g);
        closingScheduler.closeDue();

        mvc.perform(get("/api/admin/group-buys/" + g.getId() + "/status").header("Authorization", admin()))
                .andExpect(jsonPath("$.data.groupBuyStatus").value("CLOSING"))
                .andExpect(jsonPath("$.data.result").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.closingLeft").value(2))
                .andExpect(jsonPath("$.data.closingRetrying").value(0))
                .andExpect(jsonPath("$.data.closingDone").value(0));

        PG.program("/pg/captures", FakePg.disconnect());   // 첫 확정은 응답이 끊긴다
        worker.pollAndRun();
        mvc.perform(get("/api/admin/group-buys/" + g.getId() + "/status").header("Authorization", admin()))
                .andExpect(jsonPath("$.data.closingDone").value(1))
                .andExpect(jsonPath("$.data.closingRetrying").value(1))
                .andExpect(jsonPath("$.data.closingLeft").value(0))
                .andExpect(jsonPath("$.data.closingUpdatedAt").exists());

        jdbc.update("UPDATE payment_job SET checked_at = ? WHERE status = 'UNKNOWN'", LocalDateTime.now().minusSeconds(10));
        PG.program("/pg/inquire", FakePg.json(200, "{\"result\":\"SUCCESS\",\"status\":\"CAPTURED\"}"));
        worker.requeryUnknown();
        closingScheduler.closeDue();
        mvc.perform(get("/api/admin/group-buys/" + g.getId() + "/status").header("Authorization", admin()))
                .andExpect(jsonPath("$.data.groupBuyStatus").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.closingDone").value(2))
                .andExpect(jsonPath("$.data.closingRetrying").value(0));
        mvc.perform(get("/api/admin/group-buys").param("status", "SUCCEEDED").header("Authorization", admin()))
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].result").value("SUCCEEDED"));
    }

    @Test
    @DisplayName("A-06 결제 기록: 이름·이메일 일부로 찾고 계정별 시간순, PG 응답 문구, 2자 미만은 400")
    void paymentHistorySearch() throws Exception {
        GroupBuy g = groupBuy(5, 1);
        Account a = account();
        Account b = account();
        Participation pa = heldWithSize(a, g, "L");
        heldWithSize(b, g, "M");
        closeNow(g);
        closingScheduler.closeDue();
        PG.program("/pg/captures", FakePg.json(200, "{\"result\":\"FAIL\",\"status\":\"NONE\",\"failCode\":\"INJECTED_FAILURE\"}"));
        worker.pollAndRun();

        String emailPart = a.getEmail().substring(0, a.getEmail().indexOf('@'));
        mvc.perform(get("/api/admin/payments").param("keyword", emailPart).header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))   // a의 보류와 확정 (같은 접두사의 다른 계정은 없다)
                .andExpect(jsonPath("$.data[0].jobType").value("HOLD"))
                .andExpect(jsonPath("$.data[0].result").value("SUCCESS"))
                .andExpect(jsonPath("$.data[0].accountEmail").value(a.getEmail()))
                .andExpect(jsonPath("$.data[0].participationId").value(pa.getId()))
                .andExpect(jsonPath("$.data[1].jobType").value("CAPTURE"))
                .andExpect(jsonPath("$.data[1].attempts").value(1))
                .andExpect(jsonPath("$.data[1].failCode").value("INJECTED_FAILURE"))
                .andExpect(jsonPath("$.data[1].pgMessage").value("INJECTED_FAILURE"));
        // 이름으로: 두 계정 모두(이름이 "결제N"), 계정별로 묶여 나온다
        mvc.perform(get("/api/admin/payments").param("keyword", "결제").header("Authorization", admin()))
                .andExpect(jsonPath("$.data.length()").value(4))
                .andExpect(jsonPath("$.data[0].accountName").value(a.getName()))
                .andExpect(jsonPath("$.data[1].accountName").value(a.getName()))
                .andExpect(jsonPath("$.data[2].accountName").value(b.getName()));
        mvc.perform(get("/api/admin/payments").param("keyword", "x").header("Authorization", admin()))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("C001"));
    }
}
