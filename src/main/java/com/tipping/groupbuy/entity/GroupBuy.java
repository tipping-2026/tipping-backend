package com.tipping.groupbuy.entity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tipping.auth.entity.Account;
import com.tipping.global.entity.BaseTimeEntity;
import com.tipping.global.exception.BusinessException;
import com.tipping.global.exception.CommonErrorCode;
import com.tipping.groupbuy.dto.GroupBuyCreateRequest;
import com.tipping.groupbuy.service.GroupBuyErrorCode;
import com.tipping.participation.entity.Participation;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.Hibernate;

@Getter
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GroupBuy extends BaseTimeEntity {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(nullable = false)
    private long price;

    @Column(nullable = false)
    private String itemTypeCode;

    @Column(length = 2000)
    private String itemValues;

    @Column(nullable = false)
    private int targetCount;

    @Column(nullable = false)
    private int capacity;

    // DB 쪽 자리 정본. 참여 확정 때 조건부 UPDATE로만 줄인다 (R1)
    @Column(nullable = false)
    private int remainingSeats;

    @Column(nullable = false)
    private LocalDateTime openAt;

    @Column(nullable = false)
    private LocalDateTime closeAt;

    // 마감 처리(ClosingScheduler)가 정하는 값. closingResult: 성사/무산 판정, closedAt: 일괄 처리가 끝난 시각
    @Enumerated(EnumType.STRING)
    private GroupBuyStatus closingResult;

    private LocalDateTime closedAt;

    // 참여는 공구의 부분(Aggregation): 공구가 만들고 공구와 함께 없어진다.
    @OneToMany(mappedBy = "groupBuy", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<Participation> participations = new ArrayList<>();

    // 오픈 알림 신청도 공구의 부분(Aggregation): 공구가 만들고 공구와 함께 없어진다 (U-05).
    @OneToMany(mappedBy = "groupBuy", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OpenAlertSubscription> openAlerts = new ArrayList<>();

    // 등록 규칙: 목표 <= 정원, 오픈 < 마감, 가격 > 0 (A-02)
    public static GroupBuy create(GroupBuyCreateRequest req) {
        if (req.price() <= 0) {
            throw new BusinessException(GroupBuyErrorCode.INVALID_PRICE);
        }
        if (req.targetCount() > req.capacity()) {
            throw new BusinessException(GroupBuyErrorCode.TARGET_OVER_CAPACITY);
        }
        if (!req.openAt().isBefore(req.closeAt())) {
            throw new BusinessException(GroupBuyErrorCode.INVALID_PERIOD);
        }
        GroupBuy g = new GroupBuy();
        g.name = req.name();
        g.description = req.description();
        g.price = req.price();
        g.itemTypeCode = req.itemTypeCode();
        g.itemValues = toJson(req.itemValues());
        g.targetCount = req.targetCount();
        g.capacity = req.capacity();
        g.remainingSeats = req.capacity();
        g.openAt = req.openAt();
        g.closeAt = req.closeAt();
        return g;
    }

    // 마감 시각이 지나면 일괄 처리가 끝날 때까지 CLOSING, 끝나면 판정(성사·무산)이 상태다
    public GroupBuyStatus statusAt(LocalDateTime now) {
        if (now.isBefore(openAt)) {
            return GroupBuyStatus.SCHEDULED;
        }
        if (now.isBefore(closeAt)) {
            return GroupBuyStatus.OPEN;
        }
        return closedAt == null ? GroupBuyStatus.CLOSING : closingResult;
    }

    // 마감 처리 시작: 성사·무산을 정한다
    public void startClosing(boolean succeeded) {
        this.closingResult = succeeded ? GroupBuyStatus.SUCCEEDED : GroupBuyStatus.FAILED;
    }

    // 모든 확정·환불 작업이 끝났다
    public void finishClosing(LocalDateTime now) {
        this.closedAt = now;
    }

    public boolean isOpen(LocalDateTime now) {
        return statusAt(now) == GroupBuyStatus.OPEN;
    }

    // 전체가 부분을 만든다. 목록이 아직 안 읽혔으면(참여 폭주 때 읽지 않으려고) 목록은 건드리지 않고,
    // 저장은 호출하는 쪽이 ParticipationRepository로 한다.
    public Participation join(Account account, long queueNo) {
        Participation participation = new Participation(this, account, queueNo);
        if (Hibernate.isInitialized(participations)) {
            participations.add(participation);
        }
        return participation;
    }

    // 전체가 부분을 만든다 (join과 같은 방식: 목록이 안 읽혔으면 건드리지 않고, 저장은 호출하는 쪽이 한다).
    public OpenAlertSubscription subscribeOpenAlert(Account account) {
        OpenAlertSubscription subscription = new OpenAlertSubscription(this, account);
        if (Hibernate.isInitialized(openAlerts)) {
            openAlerts.add(subscription);
        }
        return subscription;
    }

    private static String toJson(Map<String, String> values) {
        try {
            return JSON.writeValueAsString(values == null ? Map.of() : values);
        } catch (JsonProcessingException e) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
    }
}
