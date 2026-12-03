package com.tipping.global.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tipping.global.exception.CommonErrorCode;
import com.tipping.global.exception.ErrorCode;
import com.tipping.global.response.ApiResponse;
import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

// /api/admin/** 는 ADMIN, 참여는 USER, 공구 조회·로그인·Swagger는 누구나.
// Swagger의 Authorize(JWT) 버튼은 아래 어노테이션으로 붙인다 (R1).
@OpenAPIDefinition(info = @Info(title = "티핑 API", version = "v1",
        description = "조건부 공동구매 티핑 — 참여하기 + 순번 (QA-2)"),
        security = @SecurityRequirement(name = "bearerAuth"))
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
@Configuration
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtProvider jwtProvider;
    private final ObjectMapper objectMapper;
    private final Environment environment;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // 관리 포트(8081)는 JWT 없이 연다(노출된 actuator는 health·prometheus뿐). 관리 포트 요청도 이 체인을 지나기 때문이다.
                        // 앱 포트(8080)로 온 /actuator/** 는 이 규칙에 맞지 않아 아래 anyRequest 규칙(401)을 받는다 (MonitoringTest)
                        .requestMatchers(this::isManagementPortRequest).permitAll()
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/group-buys", "/api/group-buys/*").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/item-types", "/api/payment-methods").permitAll()
                        // PG 콜백: JWT가 없고 X-Signature(HMAC) 검사가 유일한 인증이다 (PaymentService.recordHoldResult)
                        .requestMatchers(HttpMethod.POST, "/api/pg/callback").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                // 401·403도 ApiResponse 모양으로 응답한다 (G5)
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> write(res, CommonErrorCode.UNAUTHORIZED))
                        .accessDeniedHandler((req, res, ex) -> write(res, CommonErrorCode.FORBIDDEN)))
                .addFilterBefore(new JwtAuthenticationFilter(jwtProvider), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    // AuthService가 쓰는 PasswordEncoder (auth 다이어그램의 «Spring Security» 인터페이스)
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    // 관리 포트(MANAGEMENT_PORT, 앱 포트와 달라야 한다)로 들어온 요청인가. 실제 포트는 서버가 뜬 뒤 local.management.port로 알 수 있다.
    // 이 포트는 actuator만 서빙하므로 경로를 가리지 않고 연다: 노출 안 된 경로가 401이 아니라 404를 받게 한다.
    private boolean isManagementPortRequest(HttpServletRequest request) {
        Integer managementPort = environment.getProperty("local.management.port", Integer.class);
        return managementPort != null && request.getLocalPort() == managementPort;
    }

    private void write(HttpServletResponse res, ErrorCode code) throws IOException {
        res.setStatus(code.getStatus().value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(res.getWriter(), ApiResponse.fail(code));
    }
}
