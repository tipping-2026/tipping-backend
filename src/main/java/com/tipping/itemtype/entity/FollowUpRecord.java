package com.tipping.itemtype.entity;

import com.tipping.global.entity.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 확정 후처리 기록. 참여 하나에 한 번만.
@Getter
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FollowUpRecord extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long participationId;

    @Column(nullable = false)
    private String itemTypeCode;

    @Column(nullable = false)
    private String status;

    public FollowUpRecord(Long participationId, String itemTypeCode, String status) {
        this.participationId = participationId;
        this.itemTypeCode = itemTypeCode;
        this.status = status;
    }
}
