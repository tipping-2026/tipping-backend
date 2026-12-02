package com.tipping.risk.service;

import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.risk.repository.RiskGradeRepository;
import java.time.LocalDateTime;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

// 오픈 1분 전 위험 판정 (QA-4, U-15): 오픈이 1분 안으로 다가온 공구마다 한 번, 의심 계정에만 SUSPECT 행을 쓴다.
// 근거: (1) 같은 기기로 접속한 계정이 threshold개 이상 (2) 같은 분에 가입한 계정이 몰림 (3) 공구 상세 화면에 한 번도 안 들어온 계정(API 직접 호출).
// 한 번에 SQL로 쓰고 INSERT IGNORE라 다시 돌려도 안전하다(이미 VERIFIED인 계정을 덮지 않는다).
// 판정 뒤에 가입한 계정은 행이 없어 정상으로 본다. 오픈 순간 참여하기는 등급 행 조회 한 번만 한다.
@Slf4j
@Component
@RequiredArgsConstructor
public class RiskAssessmentJob {

    private final GroupBuyRepository groupBuyRepository;
    private final RiskGradeRepository riskGradeRepository;
    private final TransactionTemplate transactionTemplate;

    @Value("${tipping.risk.shared-device-threshold:4}")
    private int sharedDeviceThreshold;

    @Value("${tipping.risk.burst-signup-threshold:20}")
    private int burstSignupThreshold;

    // 이 서버가 이미 판정한 공구 (다시 시작해도 SQL이 멱등이라 한 번 더 돌 뿐이다)
    private final Set<Long> assessed = ConcurrentHashMap.newKeySet();

    @Scheduled(fixedDelayString = "${tipping.risk.interval-ms:1000}")
    public void assessBeforeOpen() {
        LocalDateTime now = LocalDateTime.now();
        for (Long groupBuyId : groupBuyRepository.findIdsOpeningBetween(now, now.plusMinutes(1))) {
            if (assessed.add(groupBuyId)) {
                try {
                    assess(groupBuyId);
                } catch (RuntimeException e) {
                    assessed.remove(groupBuyId);
                    log.error("위험 판정 실패(다음 주기에 다시): 공구 {}", groupBuyId, e);
                }
            }
        }
    }

    public void assess(Long groupBuyId) {
        transactionTemplate.executeWithoutResult(tx -> {
            int shared = riskGradeRepository.markSharedDeviceSuspects(groupBuyId, sharedDeviceThreshold);
            int burst = riskGradeRepository.markBurstSignupSuspects(groupBuyId, LocalDateTime.now().minusDays(7),
                    burstSignupThreshold);
            int noVisit = riskGradeRepository.markNoVisitSuspects(groupBuyId);
            log.info("위험 판정 공구 {}: 같은 기기 {}, 가입 몰림 {}, 미접속 {}", groupBuyId, shared, burst, noVisit);
        });
    }
}
