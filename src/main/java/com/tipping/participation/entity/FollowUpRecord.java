package com.tipping.participation.entity;

import com.tipping.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 확정 후처리 기록. 참여 하나에 한 번만. 참여의 부분(Aggregation)이라 참여와 같은 패키지에 둔다.
@Getter
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FollowUpRecord extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "participation_id", nullable = false, unique = true)
    private Participation participation;

    @Column(nullable = false)
    private String itemTypeCode;

    @Column(nullable = false)
    private String status;

    public FollowUpRecord(Participation participation, String itemTypeCode, String status) {
        this.participation = participation;
        this.itemTypeCode = itemTypeCode;
        this.status = status;
    }
}
