package com.tipping.itemtype.service;

import com.tipping.global.exception.BusinessException;
import com.tipping.global.exception.CommonErrorCode;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

// Spring이 ItemType 구현체를 모두 넣어 준다. 호출하는 쪽은 레지스트리만 안다.
@Component
public class ItemTypeRegistry {

    private final Map<String, ItemType> types;

    public ItemTypeRegistry(List<ItemType> itemTypes) {
        this.types = itemTypes.stream().collect(Collectors.toMap(ItemType::code, Function.identity()));
    }

    public ItemType get(String code) {
        ItemType type = types.get(code);
        if (type == null) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT);
        }
        return type;
    }

    // 화면용 목록. 새 ItemType 구현체를 추가하면 이 목록(과 API)이 코드 수정 없이 늘어난다.
    public List<ItemType> all() {
        return types.values().stream().sorted(java.util.Comparator.comparing(ItemType::code)).toList();
    }
}
