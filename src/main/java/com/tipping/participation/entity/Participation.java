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
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 자리를 확보한 참여 한 건. 계정당 한 공구에 1건 (UNIQUE).
// 공구의 부분(GroupBuy ◇— Participation): 공구가 만들고(GroupBuy.join) 공구와 함께 없어진다.
// 계정은 여러 곳에서 쓰므로 Association으로만 가리킨다. 후처리 기록은 참여의 부분이다.
@Getter
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"group_buy_id", "account_id"}))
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

    public void leave() {
        this.status = ParticipationStatus.LEFT;
    }
}
