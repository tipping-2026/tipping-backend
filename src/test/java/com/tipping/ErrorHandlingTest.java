package com.tipping;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.tipping.auth.entity.Role;
import com.tipping.global.security.JwtProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

// 요청 모양이 틀리거나 없는 경로일 때 500(C999)으로 새지 않는다.
@SpringBootTest
@AutoConfigureMockMvc
class ErrorHandlingTest {

    @Autowired MockMvc mvc;
    @Autowired JwtProvider jwtProvider;

    private String admin() {
        return "Bearer " + jwtProvider.createAccessToken(0L, Role.ADMIN);
    }

    @Test
    @DisplayName("없는 경로는 404 C004 (로그인한 사용자 기준)")
    void unknownPathIs404() throws Exception {
        mvc.perform(get("/api/없는-경로").header("Authorization", admin()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("C004"));
        mvc.perform(get("/nothing-here").header("Authorization", admin()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("C004"));
    }

    @Test
    @DisplayName("관리자 결제 기록 조회에서 keyword가 없으면 400 C001")
    void missingKeywordIs400() throws Exception {
        mvc.perform(get("/api/admin/payments").header("Authorization", admin()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("C001"));
    }

    @Test
    @DisplayName("경로 변수 타입이 틀리면(숫자 자리에 글자) 400 C001, 읽을 수 없는 본문도 400 C001")
    void typeMismatchAndUnreadableBodyAre400() throws Exception {
        mvc.perform(get("/api/group-buys/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("C001"));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{깨진 JSON"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("C001"));
    }

    @Test
    @DisplayName("지원하지 않는 요청 방식은 405 C005")
    void wrongMethodIs405() throws Exception {
        mvc.perform(post("/api/group-buys/1").header("Authorization", admin()))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("C005"));
    }
}
