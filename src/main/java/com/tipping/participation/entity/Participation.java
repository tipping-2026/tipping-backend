package com.tipping.participation.entity;

import com.tipping.auth.entity.Account;
import com.tipping.global.entity.BaseTimeEntity;
import com.tipping.groupbuy.entity.GroupBuy;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 자리를 확보한 참여 한 건. 같은 공구·계정에 진행 중인 참여는 1건이다(줄 서는 곳인 대기열이 보장한다).
// 실패·취소·나가기로 끝난 참여는 결제 작업 기록과 함께 남기고, 다시 참여하면 새 행이 생긴다(UNIQUE가 아니라 일반 인덱스).
// 공구의 부분(GroupBuy ◇— Participation): 공구가 만들고(GroupBuy.join) 공구와 함께 없어진다.
// 계정은 여러 곳에서 쓰므로 Association으로만 가리킨다. 후처리 기록은 참여의 부분이다.
@Getter
@Entity
@Table(indexes = @Index(name = "idx_participation_group_account", columnList = "group_buy_id, account_id"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Participation extends BaseTimeEntity {

    private static final long PAY_MINUTES = 10;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_buy_id", nullable = false)
    private GroupBuy groupBuy;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    @Column(nullable = false)
    private long queueNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ParticipationStatus status;

    private LocalDateTime seatedAt;

    private LocalDateTime payDeadline;

    // 대기하다가 반납된 자리를 받아 승격된 시각. 직접 자리를 받았으면 null. 예상 대기 시간(승격 속도)에 쓴다.
    private LocalDateTime promotedAt;

    // 결제를 시작할 때 정해지는 값 (U-09). 금액은 그때의 공구 가격이다.
    private String methodCode;

    @Column(length = 2000)
    private String inputValues;

    private Long amount;

    // 이번 보류의 멱등 키. 확정·해제 작업이 이 키로 보류를 가리킨다
    private String holdKey;

    private String pgTxId;

    // 결제 보류 성공(참여 확정) 시각. "N명 중 K번째"를 센다
    private LocalDateTime confirmedAt;

    // 마감 때 목표 미달로 보류가 풀린 참여
    @Column(nullable = false)
    private boolean refunded;

    @OneToOne(mappedBy = "participation", cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    private FollowUpRecord followUpRecord;

    // 만드는 곳은 GroupBuy.join 하나뿐이다.
    public Participation(GroupBuy groupBuy, Account account, long queueNo) {
        this.groupBuy = groupBuy;
        this.account = account;
        this.queueNo = queueNo;
        this.status = ParticipationStatus.WAITING;
    }

    // 자리 확보: 결제 기한 = 지금 + 10분 (U-09)
    public void seat(LocalDateTime now) {
        this.status = ParticipationStatus.SEATED;
        this.seatedAt = now;
        this.payDeadline = now.plusMinutes(PAY_MINUTES);
    }

    // 결제 요청(U-09): 수단·참여자 입력·금액을 정한다
    public void startPayment(String methodCode, String inputValues, long amount) {
        this.methodCode = methodCode;
        this.inputValues = inputValues;
        this.amount = amount;
    }

    // 이번 보류의 멱등 키 (확정·해제 작업이 이 키로 보류를 가리킨다)
    public void assignHoldKey(String holdKey) {
        this.holdKey = holdKey;
    }

    public void markPromoted(LocalDateTime now) {
        this.promotedAt = now;
    }

    public void leave() {
        this.status = ParticipationStatus.LEFT;
    }
}
