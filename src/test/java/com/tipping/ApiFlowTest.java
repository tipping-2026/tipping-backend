package com.tipping;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tipping.auth.repository.AccountRepository;
import com.tipping.auth.repository.NotificationRepository;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.participation.repository.FollowUpRecordRepository;
import com.tipping.participation.repository.ParticipationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

// Swagger 시연과 같은 순서를 HTTP로 확인한다: 회원가입 → 로그인 → 참여 → 내 순번
@SpringBootTest
@AutoConfigureMockMvc
class ApiFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper om;
    @Autowired AccountRepository accountRepository;
    @Autowired GroupBuyRepository groupBuyRepository;
    @Autowired ParticipationRepository participationRepository;
    @Autowired FollowUpRecordRepository followUpRecordRepository;
    @Autowired NotificationRepository notificationRepository;
    @Autowired StringRedisTemplate redis;

    @BeforeEach
    void clean() {
        // FK 순서: follow_up_record → participation → notification → group_buy → account
        followUpRecordRepository.deleteAll();
        participationRepository.deleteAll();
        notificationRepository.deleteAll();
        groupBuyRepository.deleteAll();
        accountRepository.deleteAll();
        redis.getConnectionFactory().getConnection().serverCommands().flushDb();
    }

    private String token(String email) throws Exception {
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"password1!\",\"name\":\"테스터\"}"))
                .andExpect(status().isCreated());
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"password1!\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode node = om.readTree(body);
        return node.path("data").path("accessToken").asText();
    }

    @Test
    @DisplayName("회원가입 → 로그인 → 참여하기 → 내 순번: 전역 응답 모양으로 순번을 받는다")
    void signupLoginJoinPosition() throws Exception {
        String token = token("flow@tipping.dev");
        Long groupBuyId = groupBuyRepository.save(com.tipping.groupbuy.entity.GroupBuy.create(
                new com.tipping.groupbuy.dto.GroupBuyCreateRequest("흐름 공구", null, 1000, "GENERAL", 1, 2,
                        java.time.LocalDateTime.now().minusMinutes(1), java.time.LocalDateTime.now().plusDays(1),
                        java.util.Map.of()))).getId();

        mvc.perform(post("/api/group-buys/" + groupBuyId + "/participations").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.queueNo").value(1))
                .andExpect(jsonPath("$.data.status").value("SEATED"));

        mvc.perform(get("/api/group-buys/" + groupBuyId + "/participations/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.queueNo").value(1));

        mvc.perform(get("/api/group-buys/" + groupBuyId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.remainingSeats").value(1));
    }

    @Test
    @DisplayName("토큰 없이 참여하면 401, 일반 사용자가 공구를 등록하면 403 (ApiResponse 모양)")
    void securityErrors() throws Exception {
        mvc.perform(post("/api/group-buys/1/participations"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("C002"));

        String token = token("user@tipping.dev");
        mvc.perform(post("/api/admin/group-buys").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("C003"));
    }

    @Test
    @DisplayName("같은 이메일로 다시 가입하면 DUPLICATE_EMAIL")
    void duplicateEmail() throws Exception {
        token("dup@tipping.dev");
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"dup@tipping.dev\",\"password\":\"password1!\",\"name\":\"테스터\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("A001"));
    }
}
