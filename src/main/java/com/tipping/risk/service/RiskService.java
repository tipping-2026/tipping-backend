package com.tipping.risk.service;

import org.springframework.stereotype.Service;

// 매크로 판정 (QA-4). 이번 숙제 범위에서는 needsCheck만, 항상 "확인 필요 없음"을 돌려주는 임시 구현이다.
// 오픈 1분 전 판정·확인 문제(recordVisit, issueChallenge, verifyChallenge 등)는 01-7 그림대로 다음에 구현한다.
@Service
public class RiskService implements RiskGradeReader {

    @Override
    public boolean needsCheck(Long accountId, Long groupBuyId) {
        return false;
    }
}
