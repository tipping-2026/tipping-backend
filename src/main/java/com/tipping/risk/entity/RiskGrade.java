package com.tipping.risk.entity;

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
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// (계정, 공구) 한 쌍의 위험 등급. 행이 없으면 NORMAL이다: 오픈 1분 전 판정이 의심 계정에만 행을 만든다.
// 참여하기는 이 행을 인덱스로 한 번 조회한다(JoinPolicy → RiskGradeReader). 계정·공구는 ID 값으로만 가리킨다.
@Getter
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"account_id", "group_buy_id"}))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RiskGrade extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "group_buy_id", nullable = false)
    private Long groupBuyId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RiskStatus status;

    // 의심 이유: NO_VISIT / SHARED_DEVICE / BURST_SIGNUP
    private String reasons;

    public void suspect(String reasons) {
        this.status = RiskStatus.SUSPECT;
        this.reasons = reasons;
    }

    public void verify() {
        this.status = RiskStatus.VERIFIED;
    }
}
