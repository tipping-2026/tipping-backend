package com.tipping;

import static org.assertj.core.api.Assertions.assertThat;

import com.tipping.auth.entity.Account;
import com.tipping.auth.repository.AccountRepository;
import com.tipping.global.metrics.TippingMetrics;
import com.tipping.groupbuy.dto.GroupBuyCreateRequest;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.participation.service.ParticipationService;
import com.tipping.support.TestDataCleaner;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

// 모니터링 노출 확인: 관리 포트(8081 대신 임의 포트)로 /actuator/prometheus가 JWT 없이 200이고
// 사용자 지표가 들어 있다. 앱 포트에서는 지표가 열리지 않는다.
@AutoConfigureObservability   // @SpringBootTest는 지표 내보내기를 끈다. 켜야 /actuator/prometheus가 생긴다
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0"})
class MonitoringTest {

    @LocalServerPort int appPort;
    @LocalManagementPort int managementPort;

    @Autowired TestDataCleaner cleaner;
    @Autowired AccountRepository accountRepository;
    @Autowired GroupBuyRepository groupBuyRepository;
    @Autowired ParticipationService participationService;
    @Autowired TippingMetrics tippingMetrics;

    @BeforeEach
    @AfterEach
    void clean() {
        cleaner.clean();
    }

    private String scrape() {
        return RestClient.create("http://localhost:" + managementPort).get()
                .uri("/actuator/prometheus").retrieve().body(String.class);
    }

    @Test
    void 관리_포트의_prometheus는_JWT_없이_열리고_사용자_지표가_있다() {
        String body = scrape();

        assertThat(body).contains("tipping_payment_jobs{")
                .contains("tipping_participations{")
                .contains("tipping_pg_available")
                .contains("application=\"tipping-backend\"")
                .contains("jvm_memory_used_bytes")
                .contains("hikaricp_connections_active");
        // 결제 작업은 종류·상태 조합이 미리 0으로 잡혀 있다
        assertThat(body).contains("tipping_payment_jobs{application=\"tipping-backend\",status=\"UNKNOWN\",type=\"CAPTURE\"} 0.0");
    }

    @Test
    void 결제_대기_참여_수는_갱신_주기마다_DB_집계가_반영된다() {
        Account a = accountRepository.save(Account.create("mon-" + System.nanoTime() + "@test.dev", "pw", "지표"));
        LocalDateTime open = LocalDateTime.now().minusMinutes(1);
        GroupBuy g = groupBuyRepository.save(GroupBuy.create(new GroupBuyCreateRequest("지표 테스트 공구", "설명", 10000,
                "GENERAL", 1, 5, open, open.plusDays(7), Map.of())));
        participationService.join(a.getId(), g.getId());

        tippingMetrics.refresh();

        assertThat(scrape()).contains("tipping_participations{application=\"tipping-backend\",status=\"SEATED\"} 1.0");
    }

    @Test
    void 지표는_앱_포트로는_열리지_않는다() {
        RestClient app = RestClient.create("http://localhost:" + appPort);
        try {
            app.get().uri("/actuator/prometheus").retrieve().toBodilessEntity();
            throw new AssertionError("앱 포트에서 지표가 열려 있다");
        } catch (HttpClientErrorException e) {
            assertThat(e.getStatusCode().value()).isIn(401, 404);
        }
    }

    @Test
    void 관리_포트의_노출_안_된_경로는_500이_아니라_404다() {
        RestClient management = RestClient.create("http://localhost:" + managementPort);
        for (String path : new String[] {"/actuator/env", "/없는-경로"}) {
            try {
                management.get().uri(path).retrieve().toBodilessEntity();
                throw new AssertionError("노출 안 된 경로가 열려 있다: " + path);
            } catch (HttpClientErrorException e) {
                assertThat(e.getStatusCode().value()).isEqualTo(404);
            }
        }
    }
}
