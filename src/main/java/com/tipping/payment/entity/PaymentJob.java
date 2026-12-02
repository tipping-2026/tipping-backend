package com.tipping.payment.entity;

import com.tipping.global.entity.BaseTimeEntity;
import com.tipping.participation.entity.Participation;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorColumn;
import jakarta.persistence.DiscriminatorType;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.time.LocalDateTime;
import java.util.Map;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 결제 작업 한 건 (QA-3 결제 작업 테이블). 종류(승인 보류·매입·취소)마다 결제대행사에 보내는 요청이 달라
// 자식 클래스로 일반화하고, 저장은 단일 테이블 상속(job_type 구분 열)이다.
// 결제 작업은 기록으로 따로 남아 참여를 가리키기만 한다(Association).
@Getter
@Entity
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "job_type", discriminatorType = DiscriminatorType.STRING)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public abstract class PaymentJob extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "participation_id", nullable = false)
    private Participation participation;

    @Column(nullable = false)
    private String methodCode;

    // 결제대행사의 멱등 키. 결과 모름이어도 바꾸지 않는다 (R2, pg-contract 7절)
    @Column(nullable = false, unique = true)
    private String idempotencyKey;

    // 확정·해제가 가리키는 보류의 키 (보류 작업은 null)
    private String holdKey;

    @Column(nullable = false)
    private long amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PaymentResult status;

    @Column(nullable = false)
    private int attempts;

    @Column(nullable = false)
    private LocalDateTime nextRunAt;

    private LocalDateTime sentAt;

    private LocalDateTime checkedAt;

    // 결과 모름이 처음 생긴 때. 확정 결과가 나오면 지운다 (U-11 "확인 지연" 판단)
    private LocalDateTime unknownSince;

    private String pgTxId;

    private String failCode;

    @Column(length = 1000)
    private String pgMessage;

    protected PaymentJob(Participation participation, String methodCode, String idempotencyKey, String holdKey) {
        this.participation = participation;
        this.methodCode = methodCode;
        this.idempotencyKey = idempotencyKey;
        this.holdKey = holdKey;
        this.amount = participation.getAmount() == null ? 0 : participation.getAmount();
        this.status = PaymentResult.PENDING;
        this.nextRunAt = LocalDateTime.now();
    }

    // 결제대행사에 보낼 경로와 본문. 종류마다 다르다.
    public abstract String requestPath();

    public abstract Map<String, Object> requestBody();

    // 호출 전 기록: 보내기 시작했다고 남긴다 (작업자가 집을 때도 같은 일을 한다)
    public void markSent(LocalDateTime now) {
        this.status = PaymentResult.SENT;
        this.sentAt = now;
        this.attempts++;
    }

    // 조회만 한 때를 남긴다 (조회 간격 조절용)
    public void markChecked(LocalDateTime now) {
        this.checkedAt = now;
    }

    // 처음 나온 확정 결과(SUCCESS·FAIL)가 이긴다. 콜백과 재조회가 겹쳐도 결과가 뒤로 가지 않는다.
    public void record(PaymentResult result, String pgTxId, String failCode, String message, LocalDateTime now) {
        if (isFinished()) {
            return;
        }
        this.status = result;
        this.checkedAt = now;
        if (pgTxId != null) {
            this.pgTxId = pgTxId;
        }
        this.failCode = failCode;
        this.pgMessage = message;
        if (result == PaymentResult.UNKNOWN) {
            if (this.unknownSince == null) {
                this.unknownSince = now;
            }
        } else {
            this.unknownSince = null;
        }
    }

    // 확정·해제의 일시 실패는 같은 키로 다시 보낸다 (백오프)
    public void retryAt(LocalDateTime when) {
        this.status = PaymentResult.PENDING;
        this.nextRunAt = when;
    }

    public boolean isFinished() {
        return status == PaymentResult.SUCCESS || status == PaymentResult.FAIL;
    }
}
