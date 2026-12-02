package com.tipping.admin.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tipping.admin.dto.AdminGroupBuyResponse;
import com.tipping.admin.dto.AdminStatusResponse;
import com.tipping.admin.dto.ParticipantResponse;
import com.tipping.admin.dto.PaymentHistoryResponse;
import com.tipping.admin.repository.AdminQueryRepository;
import com.tipping.admin.repository.AdminQueryRepository.ClosingJobCounts;
import com.tipping.global.exception.BusinessException;
import com.tipping.global.exception.CommonErrorCode;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.entity.GroupBuyStatus;
import com.tipping.groupbuy.service.GroupBuyErrorCode;
import com.tipping.itemtype.service.ItemTypeRegistry;
import com.tipping.participation.repository.WaitingQueueRepository;
import com.tipping.payment.entity.CaptureJob;
import com.tipping.payment.entity.HoldJob;
import com.tipping.payment.entity.PaymentJob;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// 관리자 조회 (A-01, A-04~A-06). 조회만 하고 상태를 바꾸지 않는다.
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AdminService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int PAYMENT_LIMIT = 500;

    private final AdminQueryRepository adminQueryRepository;
    private final ItemTypeRegistry itemTypeRegistry;
    private final WaitingQueueRepository waitingQueueRepository;

    // A-01: 상태 필터(null이면 전부). 상태는 시각으로 정해지므로 조회 시점 기준으로 거른다.
    public List<AdminGroupBuyResponse> getGroupBuys(GroupBuyStatus status) {
        LocalDateTime now = LocalDateTime.now();
        return adminQueryRepository.findGroupBuys().stream()
                .filter(g -> status == null || g.statusAt(now) == status)
                .map(g -> new AdminGroupBuyResponse(g.getId(), g.getName(), g.getPrice(),
                        g.getCapacity() - g.getRemainingSeats(), g.getTargetCount(), g.getCapacity(), g.getOpenAt(),
                        g.getCloseAt(), g.statusAt(now), g.getItemTypeCode(),
                        itemTypeRegistry.get(g.getItemTypeCode()).name(), g.getClosedAt() == null ? null : g.getClosingResult()))
                .toList();
    }

    // A-04·A-05: 참여·남은 자리·대기 + 마감 일괄 처리 진행
    public AdminStatusResponse getStatus(Long groupBuyId) {
        GroupBuy g = adminQueryRepository.findGroupBuy(groupBuyId)
                .orElseThrow(() -> new BusinessException(GroupBuyErrorCode.GROUPBUY_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now();
        ClosingJobCounts counts = g.getClosingResult() == null ? new ClosingJobCounts(0, 0, 0, null)
                : adminQueryRepository.countClosingJobs(groupBuyId, g.getCloseAt());
        return new AdminStatusResponse(g.getId(), g.statusAt(now), g.getTargetCount(), g.getCapacity(),
                g.getCapacity() - g.getRemainingSeats(), g.getRemainingSeats(), waitingQueueRepository.waitingCount(groupBuyId),
                g.getClosingResult(), counts.done(), counts.left(), counts.retrying(), counts.updatedAt(), now);
    }

    // A-04 참여자 명단
    public List<ParticipantResponse> getParticipants(Long groupBuyId) {
        adminQueryRepository.findGroupBuy(groupBuyId)
                .orElseThrow(() -> new BusinessException(GroupBuyErrorCode.GROUPBUY_NOT_FOUND));
        return adminQueryRepository.findParticipants(groupBuyId).stream()
                .map(p -> new ParticipantResponse(p.getId(), p.getAccount().getName(), p.getStatus(), p.getQueueNo(),
                        readValues(p.getInputValues())))
                .toList();
    }

    // A-06 결제 기록: 이름·이메일의 일부(2자 이상)로 찾아 계정별 시간순 이력
    public List<PaymentHistoryResponse> searchPayments(String keyword) {
        if (keyword == null || keyword.strip().length() < 2) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return adminQueryRepository.findPaymentJobs(keyword.strip(), PAYMENT_LIMIT).stream()
                .map(j -> new PaymentHistoryResponse(j.getCreatedAt(), j.getUpdatedAt(), j.getParticipation().getId(),
                        j.getParticipation().getGroupBuy().getName(), j.getParticipation().getAccount().getName(),
                        j.getParticipation().getAccount().getEmail(), jobType(j), j.getMethodCode(), j.getStatus(),
                        j.getAttempts(), j.getFailCode(), j.getPgMessage() != null ? j.getPgMessage() : j.getFailCode()))
                .toList();
    }

    private static String jobType(PaymentJob job) {
        if (job instanceof HoldJob) {
            return "HOLD";
        }
        return job instanceof CaptureJob ? "CAPTURE" : "RELEASE";
    }

    private static Map<String, String> readValues(String json) {
        try {
            return json == null ? Map.of() : JSON.readValue(json, new TypeReference<>() { });
        } catch (Exception e) {
            return Map.of();
        }
    }
}
