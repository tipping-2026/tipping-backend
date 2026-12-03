package com.tipping.groupbuy.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tipping.global.exception.BusinessException;
import com.tipping.groupbuy.dto.GroupBuyCreateRequest;
import com.tipping.groupbuy.dto.GroupBuyDetailResponse;
import com.tipping.groupbuy.dto.GroupBuySummaryResponse;
import com.tipping.groupbuy.entity.GroupBuy;
import com.tipping.groupbuy.entity.GroupBuyStatus;
import com.tipping.groupbuy.repository.GroupBuyRepository;
import com.tipping.itemtype.service.ItemTypeRegistry;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.repository.ParticipationRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class GroupBuyService {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final ItemTypeRegistry itemTypeRegistry;
    private final GroupBuyRepository groupBuyRepository;
    private final ParticipationRepository participationRepository;

    // 등록: GroupBuy.create 규칙 검사 → 종류별 입력 검사(골격) → 저장
    @Transactional
    public Long register(GroupBuyCreateRequest req) {
        GroupBuy groupBuy = GroupBuy.create(req);
        itemTypeRegistry.get(req.itemTypeCode()).validateInput(req.itemValues());
        return groupBuyRepository.save(groupBuy).getId();
    }

    @Transactional(readOnly = true)
    public List<GroupBuySummaryResponse> getList(GroupBuyStatus status) {
        LocalDateTime now = LocalDateTime.now();
        return groupBuyRepository.findByStatus(status).stream().map(g -> summary(g, now)).toList();
    }

    @Transactional(readOnly = true)
    public GroupBuyDetailResponse getDetail(Long id) {
        GroupBuy g = groupBuyRepository.findById(id)
                .orElseThrow(() -> new BusinessException(GroupBuyErrorCode.GROUPBUY_NOT_FOUND));
        LocalDateTime now = LocalDateTime.now();
        return new GroupBuyDetailResponse(summary(g, now), g.getDescription(), readValues(g.getItemValues()),
                itemTypeRegistry.get(g.getItemTypeCode()).inputFields(), g.getRemainingSeats(), now);
    }

    // 결제 확정 뒤 물품 종류별 후처리(한 번만, 실패해도 결제 확정은 유지). 결제 도메인이 부른다.
    @Transactional
    public void confirmFollowUp(Long participationId) {
        Participation participation = participationRepository.findWithGroupBuyById(participationId).orElseThrow();
        itemTypeRegistry.get(participation.getGroupBuy().getItemTypeCode()).afterConfirm(participation);
    }

    private GroupBuySummaryResponse summary(GroupBuy g, LocalDateTime now) {
        return new GroupBuySummaryResponse(g.getId(), g.getName(), g.getPrice(), g.getCapacity() - g.getRemainingSeats(),
                g.getTargetCount(), g.getCapacity(), g.getOpenAt(), g.statusAt(now), g.getItemTypeCode(),
                itemTypeRegistry.get(g.getItemTypeCode()).name(), g.getCloseAt(), now);
    }

    private Map<String, String> readValues(String json) {
        try {
            return json == null ? Map.of() : JSON.readValue(json, new TypeReference<>() { });
        } catch (Exception e) {
            return Map.of();
        }
    }
}
