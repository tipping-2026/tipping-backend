package com.tipping.global.metrics;

import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.payment.entity.PaymentResult;
import com.tipping.payment.service.PgHealthMonitor;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// 측정 중 서버 상태를 Grafana에서 보기 위한 사용자 지표 (Prometheus는 관리 포트 8081 /actuator/prometheus 에서 가져간다).
// 게이지는 시작할 때 값 조합마다 미리 만들어 0으로 두고(시리즈가 사라지지 않게), 5초마다 집계 쿼리 2번으로 갱신한다.
// 요청 경로에서는 DB를 치지 않는다: Prometheus가 긁을 때는 메모리 값만 읽는다.
//
//   tipping_payment_jobs{type,status}   결제 작업 수 (type: HOLD·CAPTURE·RELEASE, status: PaymentResult). 밀림은 PENDING·SENT·UNKNOWN이 쌓이는 것으로 본다
//   tipping_participations{status}      참여 수. SEATED = 자리를 받고 아직 결제 보류 전(결제 대기), PAYMENT_PENDING = 보류 성공 후 마감 대기
//   tipping_pg_available                결제대행사 상태 (1 정상, 0 장애로 결제 진입을 막는 중). 읽는 즉시 값이라 DB를 치지 않는다
@Slf4j
@Component
@RequiredArgsConstructor
public class TippingMetrics {

    private static final List<String> JOB_TYPES = List.of("HOLD", "CAPTURE", "RELEASE");
    private static final Set<ParticipationStatus> WATCHED_PARTICIPATIONS = EnumSet.of(
            ParticipationStatus.WAITING, ParticipationStatus.SEATED, ParticipationStatus.PAYMENT_PENDING);

    private final MeterRegistry registry;
    private final JdbcTemplate jdbcTemplate;
    private final PgHealthMonitor pgHealthMonitor;

    private final Map<String, AtomicLong> paymentJobs = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> participations = new ConcurrentHashMap<>();

    @PostConstruct
    void register() {
        for (String type : JOB_TYPES) {
            for (PaymentResult status : PaymentResult.values()) {
                AtomicLong value = new AtomicLong();
                paymentJobs.put(type + "/" + status, value);
                Gauge.builder("tipping.payment.jobs", value, AtomicLong::doubleValue)
                        .description("결제 작업 수 (종류·상태별)")
                        .tag("type", type).tag("status", status.name()).register(registry);
            }
        }
        for (ParticipationStatus status : WATCHED_PARTICIPATIONS) {
            AtomicLong value = new AtomicLong();
            participations.put(status.name(), value);
            Gauge.builder("tipping.participations", value, AtomicLong::doubleValue)
                    .description("참여 수 (상태별: WAITING·SEATED·PAYMENT_PENDING)")
                    .tag("status", status.name()).register(registry);
        }
        Gauge.builder("tipping.pg.available", pgHealthMonitor, m -> m.isAvailable() ? 1 : 0)
                .description("결제대행사 상태 (1 정상, 0 장애로 결제 진입을 막는 중)").register(registry);
    }

    @Scheduled(fixedDelayString = "${tipping.metrics.refresh-ms:5000}")
    public void refresh() {
        try {
            paymentJobs.values().forEach(v -> v.set(0));
            jdbcTemplate.query("SELECT job_type, status, COUNT(*) FROM payment_job GROUP BY job_type, status", rs -> {
                AtomicLong value = paymentJobs.get(rs.getString(1) + "/" + rs.getString(2));
                if (value != null) {
                    value.set(rs.getLong(3));
                }
            });
            participations.values().forEach(v -> v.set(0));
            jdbcTemplate.query("SELECT status, COUNT(*) FROM participation "
                    + "WHERE status IN ('WAITING', 'SEATED', 'PAYMENT_PENDING') GROUP BY status", rs -> {
                AtomicLong value = participations.get(rs.getString(1));
                if (value != null) {
                    value.set(rs.getLong(2));
                }
            });
        } catch (RuntimeException e) {
            // 지표 갱신이 실패해도 앱은 영향받지 않는다. 직전 값을 유지하고 다음 주기에 다시 한다
            log.debug("지표 갱신 실패: {}", e.toString());
        }
    }
}
