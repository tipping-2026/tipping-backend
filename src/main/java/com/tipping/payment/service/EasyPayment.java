package com.tipping.payment.service;

import com.tipping.payment.client.PgClient;
import com.tipping.payment.client.PgResponse;
import com.tipping.payment.entity.PaymentJob;
import com.tipping.payment.entity.PaymentResult;
import com.tipping.payment.repository.PaymentJobRepository;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

// 추가 예시 결제 수단 (QA-1). 이 클래스 하나만 더하면 결제 수단 목록·결제 요청·작업자 실행이 모두 따라온다:
// 기존 코드(레지스트리, 서비스, 작업자, 컨트롤러)는 한 줄도 고치지 않는다. final 흐름은 부모가 고정한다.
@Component
public class EasyPayment extends BasePaymentMethod {

    private final PgClient pgClient;

    public EasyPayment(PaymentJobRepository paymentJobRepository, TransactionTemplate transactionTemplate,
                       PgClient pgClient) {
        super(paymentJobRepository, transactionTemplate);
        this.pgClient = pgClient;
    }

    @Override
    public String code() {
        return "EASY";
    }

    @Override
    public String name() {
        return "간편결제";
    }

    @Override
    protected PgResponse call(PaymentJob job) {
        return pgClient.send(job.requestPath(), job.requestBody());
    }

    @Override
    protected PgResponse inquire(PaymentJob job) {
        return pgClient.send("/pg/inquire", Map.of("idempotencyKey", job.getIdempotencyKey()));
    }

    // 판정 규칙은 pg-contract 6.1·8절: 응답 없음·5xx는 결과 모름, 계약 위반은 실패, 처리 중은 결과 모름, 받은 적 없음(NONE)은 다시 보낼 수 있다
    @Override
    protected PaymentResult judge(PgResponse res) {
        int http = res.httpStatus();
        if (http == 0 || http >= 500) {
            return PaymentResult.UNKNOWN;
        }
        if (http == 400 || http == 401 || http == 409) {
            return PaymentResult.FAIL;
        }
        if ("SUCCESS".equals(res.result())) {
            return PaymentResult.SUCCESS;
        }
        if ("FAIL".equals(res.result())) {
            return PaymentResult.FAIL;
        }
        return "NONE".equals(res.status()) ? PaymentResult.PENDING : PaymentResult.UNKNOWN;
    }
}
