package com.tipping.risk.service;

// 참여(JoinPolicy)가 매크로 판정 도메인을 아는 유일한 창구. 오픈 순간에는 이 조회 한 번만 한다.
public interface RiskGradeReader {

    boolean needsCheck(Long accountId, Long groupBuyId);
}
