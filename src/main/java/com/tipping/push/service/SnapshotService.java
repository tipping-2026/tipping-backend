package com.tipping.push.service;

import com.tipping.auth.repository.NotificationRepository;
import com.tipping.participation.entity.ParticipationStatus;
import com.tipping.participation.repository.ParticipationRepository;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

// SSE 연결 직후 보내는 현재 상태 (재연결해도 화면이 맞게): 읽지 않은 알림 수 + 진행 중인 내 참여
@Service
@RequiredArgsConstructor
public class SnapshotService {

    private static final EnumSet<ParticipationStatus> ACTIVE =
            EnumSet.of(ParticipationStatus.SEATED, ParticipationStatus.PAYMENT_PENDING);

    private final NotificationRepository notificationRepository;
    private final ParticipationRepository participationRepository;

    @Transactional(readOnly = true)
    public Map<String, Object> snapshot(Long accountId) {
        List<Map<String, Object>> participations = participationRepository.findByAccountIdOrderByIdDesc(accountId).stream()
                .filter(p -> ACTIVE.contains(p.getStatus()))
                .map(p -> Map.<String, Object>of("participationId", p.getId(), "groupBuyId", p.getGroupBuy().getId(),
                        "status", p.getStatus().name()))
                .toList();
        return Map.of("unreadCount", notificationRepository.countByAccountIdAndReadAtIsNull(accountId),
                "participations", participations);
    }
}
