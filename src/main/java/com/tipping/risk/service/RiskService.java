package com.tipping.risk.service;

import com.tipping.global.exception.BusinessException;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.groupbuy.service.GroupBuyErrorCode;
import com.tipping.risk.dto.ChallengeAnswerRequest;
import com.tipping.risk.dto.ChallengeResponse;
import com.tipping.risk.dto.RiskStatusResponse;
import com.tipping.risk.entity.RiskGrade;
import com.tipping.risk.entity.RiskSignal;
import com.tipping.risk.entity.RiskStatus;
import com.tipping.risk.repository.RiskGradeRepository;
import com.tipping.risk.repository.RiskSignalRepository;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 매크로 판정 (QA-4, U-15). 참여하기는 needsCheck 하나만 부른다(등급 행 조회 한 번, 행이 없으면 정상).
// 오픈 1분 전에 RiskAssessmentJob이 의심 계정에 SUSPECT를 쓰고, 의심 계정은 오픈 전까지 확인 문제를 풀어 VERIFIED가 된다.
@Service
@RequiredArgsConstructor
public class RiskService implements RiskGradeReader {

    private final RiskGradeRepository riskGradeRepository;
    private final RiskSignalRepository riskSignalRepository;
    private final GroupBuyRepository groupBuyRepository;
    private final CaptchaVerifier captchaVerifier;

    // 공개 키: 확인 문제 위젯이 쓴다 (기본값은 Cloudflare Turnstile의 공개 테스트 키)
    @Value("${tipping.captcha.site-key:1x00000000000000000000AA}")
    private String siteKey;

    @Override
    public boolean needsCheck(Long accountId, Long groupBuyId) {
        return riskGradeRepository.findByAccountIdAndGroupBuyId(accountId, groupBuyId)
                .map(g -> g.getStatus() == RiskStatus.SUSPECT).orElse(false);
    }

    // 공구 상세 화면에 접속했다는 신호. 같은 (계정, 공구, 기기)는 한 번만 남긴다.
    @Transactional
    public void recordVisit(Long accountId, Long groupBuyId, String deviceId) {
        if (!groupBuyRepository.existsById(groupBuyId)) {
            throw new BusinessException(GroupBuyErrorCode.GROUPBUY_NOT_FOUND);
        }
        if (!riskSignalRepository.existsByAccountIdAndGroupBuyIdAndDeviceIdAndType(accountId, groupBuyId, deviceId,
                RiskSignal.VISIT)) {
            riskSignalRepository.save(new RiskSignal(accountId, groupBuyId, deviceId, RiskSignal.VISIT));
        }
    }

    @Transactional(readOnly = true)
    public RiskStatusResponse getStatus(Long accountId, Long groupBuyId) {
        return new RiskStatusResponse(riskGradeRepository.findByAccountIdAndGroupBuyId(accountId, groupBuyId)
                .map(RiskGrade::getStatus).orElse(RiskStatus.NORMAL));
    }

    // 의심 계정에게만, 오픈 전에만 확인 문제를 낸다 (R002)
    @Transactional(readOnly = true)
    public ChallengeResponse issueChallenge(Long accountId, Long groupBuyId) {
        requireChallengeable(accountId, groupBuyId);
        return new ChallengeResponse(UUID.randomUUID().toString(), siteKey);
    }

    // 맞으면 VERIFIED, 틀리면 R001(오픈 전까지 다시 풀 수 있다)
    @Transactional
    public RiskStatusResponse verifyChallenge(Long accountId, Long groupBuyId, ChallengeAnswerRequest req) {
        RiskGrade grade = requireChallengeable(accountId, groupBuyId);
        if (!captchaVerifier.verify(req.challengeId(), req.answer())) {
            throw new BusinessException(RiskErrorCode.CHALLENGE_FAILED);
        }
        grade.verify();
        return new RiskStatusResponse(RiskStatus.VERIFIED);
    }

    private RiskGrade requireChallengeable(Long accountId, Long groupBuyId) {
        GroupBuy groupBuy = groupBuyRepository.findById(groupBuyId)
                .orElseThrow(() -> new BusinessException(GroupBuyErrorCode.GROUPBUY_NOT_FOUND));
        RiskGrade grade = riskGradeRepository.findByAccountIdAndGroupBuyId(accountId, groupBuyId).orElse(null);
        if (grade == null || grade.getStatus() != RiskStatus.SUSPECT || !LocalDateTime.now().isBefore(groupBuy.getOpenAt())) {
            throw new BusinessException(RiskErrorCode.CHALLENGE_NOT_OPEN);
        }
        return grade;
    }
}
