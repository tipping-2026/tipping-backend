package com.tipping.itemtype.service;

import com.tipping.global.exception.BusinessException;
import com.tipping.global.exception.CommonErrorCode;
import com.tipping.itemtype.dto.InputField;
import com.tipping.participation.entity.FollowUpRecord;
import com.tipping.participation.entity.Participation;
import com.tipping.participation.repository.FollowUpRecordRepository;
import java.util.List;
import java.util.Map;

// 골격 구현 (QA-1 B): final 흐름이 규칙을 고정하고, 자식은 훅(inputFields, runFollowUp)만 채운다.
public abstract class BaseItemType implements ItemType {

    private static final String ADMIN = "ADMIN";
    private static final String PARTICIPANT = "PARTICIPANT";

    private final FollowUpRecordRepository followUpRecordRepository;

    protected BaseItemType(FollowUpRecordRepository followUpRecordRepository) {
        this.followUpRecordRepository = followUpRecordRepository;
    }

    // final: inputFields() 정의로 등록·참여 입력을 검사한다 (누가 입력하는 항목인지로 나눈다)
    @Override
    public final void validateInput(Map<String, String> values) {
        validate(ADMIN, values);
    }

    @Override
    public final void validateParticipantInput(Map<String, String> values) {
        validate(PARTICIPANT, values);
    }

    private void validate(String inputBy, Map<String, String> values) {
        Map<String, String> given = values == null ? Map.of() : values;
        for (InputField field : inputFields()) {
            if (!inputBy.equals(field.inputBy())) {
                continue;
            }
            String value = given.get(field.name());
            if (field.required() && (value == null || value.isBlank())) {
                throw new BusinessException(CommonErrorCode.INVALID_INPUT);
            }
            if (value != null && field.options() != null && !field.options().isEmpty()
                    && !field.options().contains(value)) {
                throw new BusinessException(CommonErrorCode.INVALID_INPUT);
            }
        }
    }

    // final: 후처리 기록 → runFollowUp(훅) → 결과 기록. 한 번만, 실패해도 결제 확정은 유지
    @Override
    public final void afterConfirm(Participation participation) {
        if (followUpRecordRepository.existsByParticipationId(participation.getId())) {
            return;
        }
        String status;
        try {
            runFollowUp(participation);
            status = "DONE";
        } catch (RuntimeException e) {
            status = "FAILED";
        }
        followUpRecordRepository.save(new FollowUpRecord(participation, code(), status));
    }

    // 훅 기본값: 공통 항목만 (추가 입력 없음)
    @Override
    public List<InputField> inputFields() {
        return List.of();
    }

    // 훅 기본값: 후처리 없음 (확정 알림만)
    protected void runFollowUp(Participation participation) {
    }
}
