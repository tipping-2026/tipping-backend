package com.tipping.risk.entity;

import com.tipping.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 추가만 하는 판정 근거 기록. 지금은 VISIT(공구 상세 화면에 접속했다) 하나.
@Getter
@Entity
@Table(indexes = @Index(name = "idx_risk_signal_group_device", columnList = "group_buy_id, device_id"))
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RiskSignal extends BaseTimeEntity {

    public static final String VISIT = "VISIT";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "group_buy_id", nullable = false)
    private Long groupBuyId;

    @Column(name = "device_id", nullable = false)
    private String deviceId;

    @Column(nullable = false)
    private String type;

    public RiskSignal(Long accountId, Long groupBuyId, String deviceId, String type) {
        this.accountId = accountId;
        this.groupBuyId = groupBuyId;
        this.deviceId = deviceId;
        this.type = type;
    }
}
