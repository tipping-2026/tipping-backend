package com.tipping.groupbuy.entity;

import com.tipping.auth.entity.Account;
import com.tipping.global.entity.BaseTimeEntity;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 오픈 알림 신청 (U-05). 공구의 부분(GroupBuy ◇— OpenAlertSubscription): 그 공구에서만 쓰이고 공구와 함께 없어지며
// 공구가 만든다(GroupBuy.subscribeOpenAlert, 참여와 같은 판단). 계정은 알림·참여가 함께 쓰므로 Association으로만 가리킨다.
// 계정당 공구 하나에 1건(UNIQUE). 알림은 오픈 1분 전과 오픈 순간 한 번씩 보낸다.
@Getter
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"group_buy_id", "account_id"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OpenAlertSubscription extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "group_buy_id", nullable = false)
    private GroupBuy groupBuy;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    private LocalDateTime soonNotifiedAt;

    private LocalDateTime openNotifiedAt;

    OpenAlertSubscription(GroupBuy groupBuy, Account account) {
        this.groupBuy = groupBuy;
        this.account = account;
    }

    public void markSoonNotified(LocalDateTime now) {
        this.soonNotifiedAt = now;
    }

    // 오픈 알림을 보냈다. 1분 전 알림을 건너뛴 신청(서버가 꺼져 있었음)도 함께 닫는다.
    public void markOpenNotified(LocalDateTime now) {
        this.openNotifiedAt = now;
        if (this.soonNotifiedAt == null) {
            this.soonNotifiedAt = now;
        }
    }
}
