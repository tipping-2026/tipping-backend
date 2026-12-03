package com.tipping.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tipping.auth.entity.Account;
import com.tipping.auth.entity.Role;
import com.tipping.global.security.JwtProvider;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.participation.entity.Participation;
import com.tipping.push.service.NotificationService;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;

// 프론트가 쓰는 응답 필드: 입력 항목 label, 공구 목록 serverTime, 참여 상세 closeAt, 알림 groupBuyId
class ResponseFieldsTest extends PaymentTestBase {

    @Autowired JwtProvider jwtProvider;
    @Autowired NotificationService notificationService;

    private String bearer(Account a) {
        return "Bearer " + jwtProvider.createAccessToken(a.getId(), Role.USER);
    }

    @Test
    @DisplayName("물품 종류 입력 항목에 한글 label이 있다 (종류 클래스가 자기 라벨을 정한다)")
    void inputFieldHasLabel() throws Exception {
        mvc.perform(get("/api/item-types"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.code=='EVENT_TICKET')].inputFields[0].name").value("eventAt"))
                .andExpect(jsonPath("$.data[?(@.code=='EVENT_TICKET')].inputFields[0].label").value("행사 일시"));
    }

    @Test
    @DisplayName("공구 목록의 각 항목에 serverTime이 있고, 상세의 summary·serverTime과 같은 형식이다")
    void listHasServerTime() throws Exception {
        GroupBuy g = groupBuy(5, 2);
        LocalDateTime before = LocalDateTime.now();

        MvcResult list = mvc.perform(get("/api/group-buys"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(g.getId()))
                .andExpect(jsonPath("$.data[0].serverTime").isString())
                .andReturn();
        String serverTime = com.jayway.jsonpath.JsonPath.read(list.getResponse().getContentAsString(), "$.data[0].serverTime");
        assertThat(LocalDateTime.parse(serverTime)).isBetween(before.minusSeconds(1), LocalDateTime.now().plusSeconds(1));

        mvc.perform(get("/api/group-buys/" + g.getId()))
                .andExpect(jsonPath("$.data.serverTime").isString())
                .andExpect(jsonPath("$.data.summary.serverTime").isString());
    }

    @Test
    @DisplayName("참여 상세와 내 참여 내역에 공구 closeAt이 있다")
    void participationDetailHasCloseAt() throws Exception {
        GroupBuy g = groupBuy(5, 2);
        Account a = account();
        Participation p = join(a, g);
        String closeAt = groupBuyRepository.findById(g.getId()).orElseThrow().getCloseAt().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);

        mvc.perform(get("/api/participations/" + p.getId()).header("Authorization", bearer(a)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.closeAt").value(closeAt));
        mvc.perform(get("/api/me/participations").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.data[0].closeAt").value(closeAt));
    }

    @Test
    @DisplayName("알림 응답에 groupBuyId가 있다: 참여 확정 알림은 그 공구, 공구와 관계없는 알림은 null")
    void notificationHasGroupBuyId() throws Exception {
        GroupBuy g = groupBuy(5, 2);
        Account a = account();
        Participation p = join(a, g);
        callback(requestHold(a, p).orderId(), p.getId(), "SUCCESS");   // PARTICIPATION_CONFIRMED
        notificationService.notify(a.getId(), "SEATED", "공구와 관계없는 알림");

        mvc.perform(get("/api/me/notifications").header("Authorization", bearer(a)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].message").value("공구와 관계없는 알림"))
                .andExpect(jsonPath("$.data[0].groupBuyId").value(nullValue()))
                .andExpect(jsonPath("$.data[1].type").value("PARTICIPATION_CONFIRMED"))
                .andExpect(jsonPath("$.data[1].groupBuyId").value(g.getId()));
    }

    @Test
    @DisplayName("실패·취소 알림과 자리 확보 알림도 공구를 가리킨다")
    void otherNotificationsPointToGroupBuy() throws Exception {
        GroupBuy g = groupBuy(1, 1);
        Account a = account();
        Account b = account();
        Participation p = join(a, g);
        join(b, g);   // 대기

        callback(requestHold(a, p).orderId(), p.getId(), "FAIL");   // a: PARTICIPATION_FAILED, b: 자리를 받아 SEATED

        mvc.perform(get("/api/me/notifications").header("Authorization", bearer(a)))
                .andExpect(jsonPath("$.data[0].type").value("PARTICIPATION_FAILED"))
                .andExpect(jsonPath("$.data[0].groupBuyId").value(g.getId()));
        mvc.perform(get("/api/me/notifications").header("Authorization", bearer(b)))
                .andExpect(jsonPath("$.data[0].type").value("SEATED"))
                .andExpect(jsonPath("$.data[0].groupBuyId").value(g.getId()));
    }
}
