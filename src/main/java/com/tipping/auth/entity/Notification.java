package com.tipping.auth.entity;

import com.tipping.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import java.time.LocalDateTime;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 알림함 한 건 (U-14). 계정의 부분이라 만드는 곳은 Account.notify 하나뿐이다.
@Getter
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notification extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "account_id", nullable = false)
    private Account account;

    @Column(nullable = false)
    private String type;

    @Column(nullable = false, length = 1000)
    private String message;

    private LocalDateTime readAt;

    // 알림이 가리키는 공구. 공구와 관계없는 알림은 null (FK 없이 ID만 둔다: 알림은 공구가 없어져도 남는 기록이다)
    private Long groupBuyId;

    Notification(Account account, String type, String message, Long groupBuyId) {
        this.account = account;
        this.type = type;
        this.message = message;
        this.groupBuyId = groupBuyId;
    }

    public void markRead(LocalDateTime now) {
        if (readAt == null) {
            this.readAt = now;
        }
    }
}
