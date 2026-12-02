package com.tipping.itemtype.service;

import com.tipping.itemtype.dto.InputField;
import com.tipping.participation.entity.Participation;
import java.util.List;
import java.util.Map;

// 물품 종류 (QA-1 변경 지점). 새 종류는 BaseItemType의 자식 클래스 하나로 추가한다.
public interface ItemType {

    String code();

    // 화면에 보이는 이름 (GET /api/item-types)
    String name();

    List<InputField> inputFields();

    // 관리자가 등록할 때 넣는 항목(inputBy ADMIN)을 검사한다
    void validateInput(Map<String, String> values);

    // 참여자가 결제할 때 넣는 항목(inputBy PARTICIPANT)을 검사한다 (U-09)
    void validateParticipantInput(Map<String, String> values);

    void afterConfirm(Participation participation);
}
