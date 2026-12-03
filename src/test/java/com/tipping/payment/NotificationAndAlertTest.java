package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tipping.auth.entity.Account;
import com.tipping.auth.entity.Role;
import com.tipping.auth.repository.NotificationRepository;
import com.tipping.global.security.JwtProvider;
import com.tipping.groupbuy.dto.GroupBuyCreateRequest;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.repository.OpenAlertSubscriptionRepository;
import com.tipping.groupbuy.service.OpenAlertScheduler;
import com.tipping.participation.entity.Participation;
import com.tipping.payment.dto.PaymentHoldRequest;
import com.tipping.push.service.NotificationService;
import com.tipping.push.service.SseEmitterRegistry;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

// 알림함(U-14), 오픈 알림 신청·발송(U-05), SSE(선택 개선), 내 정보(U-02)
class NotificationAndAlertTest extends PaymentTestBase {

    @Autowired JwtProvider jwtProvider;
    @Autowired NotificationService notificationService;
    @Autowired NotificationRepository notificationRepository;
    @Autowired OpenAlertSubscriptionRepository subscriptionRepository;
    @Autowired OpenAlertScheduler openAlertScheduler;
    @Autowired SseEmitterRegistry sseRegistry;

    private String bearer(Account a) {
        return "Bearer " + jwtProvider.createAccessToken(a.getId(), Role.USER);
    }

    private GroupBuy scheduledGroupBuy(LocalDateTime openAt) {
        return groupBuyRepository.save(GroupBuy.create(new GroupBuyCreateRequest("예정 공구", "설명", 5000, "GENERAL", 1, 3,
                openAt, openAt.plusDays(3), Map.of())));
    }

    @Test
    @DisplayName("알림함: 최신순 목록, 읽지 않은 수, 읽음, 모두 읽음, 남의 알림은 N001")
    void inbox() throws Exception {
        Account a = account();
        Account b = account();
        notificationService.notify(a.getId(), "SEATED", "첫째");
        notificationService.notify(a.getId(), "CANCELED", "둘째");
        notificationService.notify(a.getId(), "GROUPBUY_SUCCEEDED", "셋째");
        notificationService.notify(b.getId(), "SEATED", "남의 것");

        mvc.perform(get("/api/me/notifications").header("Authorization", bearer(a)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(3))
                .andExpect(jsonPath("$.data[0].message").value("셋째"))
                .andExpect(jsonPath("$.data[2].message").value("첫째"))
                .andExpect(jsonPath("$.data[0].read").value(false))
                .andExpect(jsonPath("$.data[0].groupBuyId").value(org.hamcrest.Matchers.nullValue()));
        mvc.perform(get("/api/me/notifications").param("limit", "2").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.data.length()").value(2));
        mvc.perform(get("/api/me/notifications/unread-count").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.data.count").value(3));

        Long firstId = notificationRepository.findByAccountIdOrderByIdDesc(a.getId()).get(2).getId();
        mvc.perform(post("/api/me/notifications/" + firstId + "/read").header("Authorization", bearer(a))).andExpect(status().isOk());
        mvc.perform(get("/api/me/notifications/unread-count").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.data.count").value(2));

        Long othersId = notificationRepository.findByAccountIdOrderByIdDesc(b.getId()).get(0).getId();
        mvc.perform(post("/api/me/notifications/" + othersId + "/read").header("Authorization", bearer(a)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("N001"));

        mvc.perform(post("/api/me/notifications/read-all").header("Authorization", bearer(a))).andExpect(status().isOk());
        mvc.perform(get("/api/me/notifications/unread-count").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.data.count").value(0));
        mvc.perform(get("/api/me/notifications/unread-count").header("Authorization", bearer(b)))
                .andExpect(jsonPath("$.data.count").value(1));   // 남의 읽음 처리는 영향이 없다
        mvc.perform(get("/api/me/notifications")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("오픈 알림 신청: 멱등, 취소, 이미 오픈이면 G005, 공구가 없어지면 신청도 없어진다")
    void openAlertSubscription() throws Exception {
        Account a = account();
        GroupBuy later = scheduledGroupBuy(LocalDateTime.now().plusMinutes(10));
        String path = "/api/group-buys/" + later.getId() + "/open-alerts";

        mvc.perform(get(path + "/me").header("Authorization", bearer(a))).andExpect(jsonPath("$.data.subscribed").value(false));
        mvc.perform(post(path).header("Authorization", bearer(a))).andExpect(status().isOk());
        mvc.perform(post(path).header("Authorization", bearer(a))).andExpect(status().isOk());   // 다시 눌러도 같다
        assertThat(subscriptionRepository.count()).isEqualTo(1);
        mvc.perform(get(path + "/me").header("Authorization", bearer(a))).andExpect(jsonPath("$.data.subscribed").value(true));
        mvc.perform(delete(path).header("Authorization", bearer(a))).andExpect(status().isOk());
        mvc.perform(delete(path).header("Authorization", bearer(a))).andExpect(status().isOk());
        assertThat(subscriptionRepository.count()).isZero();

        GroupBuy open = groupBuy(5, 2);
        mvc.perform(post("/api/group-buys/" + open.getId() + "/open-alerts").header("Authorization", bearer(a)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("G005"));
        mvc.perform(post("/api/group-buys/999999/open-alerts").header("Authorization", bearer(a)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("G001"));
        mvc.perform(post(path)).andExpect(status().isUnauthorized());

        mvc.perform(post(path).header("Authorization", bearer(a))).andExpect(status().isOk());
        groupBuyRepository.deleteById(later.getId());
        assertThat(subscriptionRepository.count()).isZero();   // 공구의 부분: 함께 없어진다
    }

    @Test
    @DisplayName("오픈 알림 발송: 오픈 1분 전에 OPEN_SOON, 오픈 순간에 OPEN을 신청마다 한 번씩만")
    void openAlertScheduler() throws Exception {
        Account a = account();
        Account other = account();   // 신청하지 않은 계정
        GroupBuy g = scheduledGroupBuy(LocalDateTime.now().plusMinutes(10));
        mvc.perform(post("/api/group-buys/" + g.getId() + "/open-alerts").header("Authorization", bearer(a)));

        openAlertScheduler.notifyDue();   // 아직 10분 남았다
        assertThat(notificationRepository.count()).isZero();

        jdbc.update("UPDATE group_buy SET open_at = ? WHERE id = ?", LocalDateTime.now().plusSeconds(30), g.getId());
        openAlertScheduler.notifyDue();
        openAlertScheduler.notifyDue();
        List<String> types = notificationRepository.findByAccountIdOrderByIdDesc(a.getId()).stream().map(n -> n.getType()).toList();
        assertThat(types).containsExactly("OPEN_SOON");

        jdbc.update("UPDATE group_buy SET open_at = ? WHERE id = ?", LocalDateTime.now().minusSeconds(1), g.getId());
        openAlertScheduler.notifyDue();
        openAlertScheduler.notifyDue();
        types = notificationRepository.findByAccountIdOrderByIdDesc(a.getId()).stream().map(n -> n.getType()).toList();
        assertThat(types).containsExactly("OPEN", "OPEN_SOON");
        assertThat(notificationRepository.findByAccountIdOrderByIdDesc(other.getId())).isEmpty();
    }

    @Test
    @DisplayName("서버가 꺼져 있다가 오픈 뒤에 켜지면 1분 전 알림은 건너뛰고 오픈 알림만 보낸다")
    void lateStartSendsOnlyOpen() throws Exception {
        Account a = account();
        GroupBuy g = scheduledGroupBuy(LocalDateTime.now().plusMinutes(10));
        mvc.perform(post("/api/group-buys/" + g.getId() + "/open-alerts").header("Authorization", bearer(a)));
        jdbc.update("UPDATE group_buy SET open_at = ? WHERE id = ?", LocalDateTime.now().minusSeconds(5), g.getId());

        openAlertScheduler.notifyDue();

        assertThat(notificationRepository.findByAccountIdOrderByIdDesc(a.getId())).extracting("type").containsExactly("OPEN");
    }

    @Test
    @DisplayName("SSE: 쿼리 토큰으로 연결하면 snapshot을 먼저 받고, 알림·참여 상태 변화를 이벤트로 받는다. 토큰이 없으면 401")
    void sse() throws Exception {
        Account a = account();
        Account other = account();
        String token = jwtProvider.createAccessToken(a.getId(), Role.USER);

        mvc.perform(get("/api/sse/subscribe")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/sse/subscribe").param("token", "garbage")).andExpect(status().isUnauthorized());

        notificationService.notify(a.getId(), "SEATED", "연결 전 알림");   // 스냅샷의 읽지 않은 수에 잡힌다
        MvcResult stream = mvc.perform(get("/api/sse/subscribe").param("token", token))
                .andExpect(request().asyncStarted()).andReturn();
        String content = utf8(stream);
        assertThat(content).contains("event:snapshot").contains("\"unreadCount\":1");
        assertThat(sseRegistry.connectionCount()).isEqualTo(1);

        notificationService.notify(a.getId(), "GROUPBUY_SUCCEEDED", "연결 뒤 알림");
        notificationService.notify(other.getId(), "SEATED", "남의 알림은 오지 않는다");
        content = utf8(stream);
        assertThat(content).contains("event:notification").contains("연결 뒤 알림").doesNotContain("남의 알림");

        // 참여 상태 변화: 결제 보류 성공 → participation 이벤트
        GroupBuy g = groupBuy(3, 1);
        Participation p = join(a, g);
        String key = paymentService.requestHold(a.getId(), p.getId(), new PaymentHoldRequest("CARD", Map.of())).orderId();
        callback(key, p.getId(), "SUCCESS");
        content = utf8(stream);
        assertThat(content).contains("event:participation").contains("\"status\":\"PAYMENT_PENDING\"");

        sseRegistry.heartbeat();
        assertThat(utf8(stream)).contains("event:heartbeat");
    }

    // SSE 본문은 UTF-8이다(브라우저 EventSource도 그렇게 읽는다). MockMvc 기본 디코딩은 ISO-8859-1이라 직접 읽는다.
    private static String utf8(MvcResult result) {
        return new String(result.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("내 정보: 토큰으로 id·이메일·이름·역할을 돌려준다")
    void me() throws Exception {
        Account a = account();
        mvc.perform(get("/api/me").header("Authorization", bearer(a)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(a.getId()))
                .andExpect(jsonPath("$.data.email").value(a.getEmail()))
                .andExpect(jsonPath("$.data.role").value("USER"));
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
    }
}
