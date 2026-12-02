package com.tipping.payment.service;

import com.tipping.payment.client.PgResponse;
import com.tipping.payment.entity.PaymentJob;
import com.tipping.payment.entity.PaymentResult;
import com.tipping.payment.repository.PaymentJobRepository;
import java.time.LocalDateTime;
import java.util.function.Supplier;
import org.springframework.transaction.support.TransactionTemplate;

// 골격 구현 (QA-1 B): final 흐름이 순서와 규칙을 고정하고, 자식은 훅(call, judge, inquire)만 채운다.
// execute: 멱등 키(작업이 가짐) → 호출 전 기록(SENT) → call → judge → 결과 기록. 모름이면 UNKNOWN을 기록한다.
// requery: inquire → 같은 judge → 같은 결과 기록. PG 호출은 항상 트랜잭션 밖이고, 기록은 짧은 트랜잭션이다.
public abstract class BasePaymentMethod implements PaymentMethod {

    private final PaymentJobRepository paymentJobRepository;
    private final TransactionTemplate transactionTemplate;

    protected BasePaymentMethod(PaymentJobRepository paymentJobRepository, TransactionTemplate transactionTemplate) {
        this.paymentJobRepository = paymentJobRepository;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public final PaymentResult execute(PaymentJob job) {
        Long id = job.getId();
        transactionTemplate.executeWithoutResult(tx -> {
            PaymentJob saved = paymentJobRepository.findById(id).orElseThrow();
            if (saved.getStatus() != PaymentResult.SENT) {
                saved.markSent(LocalDateTime.now());
            }
        });
        return judgeAndRecord(id, () -> call(job));
    }

    @Override
    public final PaymentResult requery(PaymentJob job) {
        return judgeAndRecord(job.getId(), () -> inquire(job));
    }

    private PaymentResult judgeAndRecord(Long id, Supplier<PgResponse> request) {
        PgResponse response;
        try {
            response = request.get();
        } catch (RuntimeException e) {
            response = PgResponse.noResponse();
        }
        PgResponse res = response;
        PaymentResult result = judge(res);
        transactionTemplate.executeWithoutResult(tx -> paymentJobRepository.findById(id).orElseThrow()
                .record(result, res.pgTxId(), res.failCode(), res.message(), LocalDateTime.now()));
        return result;
    }

    // 훅: 결제대행사에 작업을 보낸다
    protected abstract PgResponse call(PaymentJob job);

    // 훅: 응답을 결과로 판정한다 (응답이 없으면 UNKNOWN, PG가 모른다고 하면 PENDING)
    protected abstract PaymentResult judge(PgResponse response);

    // 훅: 같은 멱등 키로 결과를 조회한다
    protected abstract PgResponse inquire(PaymentJob job);
}
