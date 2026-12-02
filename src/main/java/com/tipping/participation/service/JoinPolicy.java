package com.tipping.participation.service;

import com.tipping.global.exception.BusinessException;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.risk.service.RiskGradeReader;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

// 참여 자격 검사: 오픈 시각 전 거절(서버 시각), 확인 문제를 안 푼 의심 계정 거절 (U-06, U-15)
@Component
@RequiredArgsConstructor
public class JoinPolicy {

    private final RiskGradeReader riskGradeReader;

    public void check(Long accountId, GroupBuy groupBuy, LocalDateTime now) {
        if (!groupBuy.isOpen(now)) {
            throw new BusinessException(ParticipationErrorCode.NOT_OPEN_YET);
        }
        if (riskGradeReader.needsCheck(accountId, groupBuy.getId())) {
            throw new BusinessException(ParticipationErrorCode.CHECK_REQUIRED);
        }
    }
}
