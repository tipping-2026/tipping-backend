package com.tipping.payment.client;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

// 결제대행사(PG) 연결 설정. 이름과 뜻은 docs/pg-contract.md 2절.
@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "tipping.pg")
public class PgProperties {

    // 티핑 서버 → PG (서버 간)
    private String internalUrl = "http://localhost:8090";
    // 브라우저 → PG 결제창
    private String publicUrl = "http://localhost:8090";
    // PG → 티핑 콜백
    private String callbackUrl = "http://localhost:8080/api/pg/callback";
    // 결제창이 끝난 뒤 브라우저가 돌아갈 프론트 주소
    private String frontReturnUrl = "http://localhost:5173/payments/return";
    // HMAC-SHA256 공유 비밀값 (로컬 전용 기본값. 배포 때는 환경변수)
    private String sharedSecret = "local-pg-shared-secret-change-me";
    // 연결·읽기 제한 시간
    private int timeoutMillis = 2000;
    // 티핑이 PG에 보내는 호출의 합계 상한 (초당)
    private int callsPerSecond = 20;
}
