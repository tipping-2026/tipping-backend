package com.tipping.itemtype.service;

import com.tipping.itemtype.dto.InputField;
import com.tipping.participation.entity.Participation;
import java.util.List;
import java.util.Map;

// 물품 종류 (QA-1 변경 지점). 새 종류는 BaseItemType의 자식 클래스 하나로 추가한다.
public interface ItemType {

    String code();

    List<InputField> inputFields();

    void validateInput(Map<String, String> values);

    void afterConfirm(Participation participation);
}
