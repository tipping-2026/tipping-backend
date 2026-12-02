package com.tipping.participation.entity;

import com.tipping.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 자리를 확보한 참여 한 건. 계정당 한 공구에 1건 (UNIQUE).
// 공구는 groupBuyId 값으로만 가리킨다 (패키지 경계를 넘는 연관을 만들지 않음).
@Getter
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"groupBuyId", "accountId"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Participation extends BaseTimeEntity {

    private static final long PAY_MINUTES = 10;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long groupBuyId;

    @Column(nullable = false)
    private Long accountId;

    @Column(nullable = false)
    private long queueNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ParticipationStatus status;

    private LocalDateTime seatedAt;

    private LocalDateTime payDeadline;

    public Participation(Long groupBuyId, Long accountId, long queueNo) {
        this.groupBuyId = groupBuyId;
        this.accountId = accountId;
        this.queueNo = queueNo;
        this.status = ParticipationStatus.WAITING;
    }

    // 자리 확보: 결제 기한 = 지금 + 10분 (U-09)
    public void seat(LocalDateTime now) {
        this.status = ParticipationStatus.SEATED;
        this.seatedAt = now;
        this.payDeadline = now.plusMinutes(PAY_MINUTES);
    }

    public void leave() {
        this.status = ParticipationStatus.LEFT;
    }
}
