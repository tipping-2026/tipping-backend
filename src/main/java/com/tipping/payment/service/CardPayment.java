package com.tipping.payment.service;

import com.tipping.payment.client.PgClient;
import com.tipping.payment.client.PgResponse;
import com.tipping.payment.entity.PaymentJob;
import com.tipping.payment.entity.PaymentResult;
import com.tipping.payment.repository.PaymentJobRepository;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

// 처음 제공하는 결제 수단. 판정 규칙은 docs/pg-contract.md 6.1·8절.
@Component
public class CardPayment extends BasePaymentMethod {

    private final PgClient pgClient;

    public CardPayment(PaymentJobRepository paymentJobRepository, TransactionTemplate transactionTemplate,
                       PgClient pgClient) {
        super(paymentJobRepository, transactionTemplate);
        this.pgClient = pgClient;
    }

    @Override
    public String code() {
        return "CARD";
    }

    @Override
    public String name() {
        return "카드";
    }

    @Override
    protected PgResponse call(PaymentJob job) {
        return pgClient.send(job.requestPath(), job.requestBody());
    }

    @Override
    protected PgResponse inquire(PaymentJob job) {
        return pgClient.send("/pg/inquire", Map.of("idempotencyKey", job.getIdempotencyKey()));
    }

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
        // PG가 그런 요청을 받은 적 없다(NONE): 아직 안 간 것이니 다시 보낼 수 있다. 처리 중이면 모름.
        return "NONE".equals(res.status()) ? PaymentResult.PENDING : PaymentResult.UNKNOWN;
    }
}
