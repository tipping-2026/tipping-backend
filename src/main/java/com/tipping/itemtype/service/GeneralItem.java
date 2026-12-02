package com.tipping.itemtype.service;

import com.tipping.participation.repository.FollowUpRecordRepository;
import org.springframework.stereotype.Component;

// 처음 제공하는 물품 종류. 훅을 재정의하지 않는다.
@Component
public class GeneralItem extends BaseItemType {

    public GeneralItem(FollowUpRecordRepository followUpRecordRepository) {
        super(followUpRecordRepository);
    }

    @Override
    public String code() {
        return "GENERAL";
    }

    @Override
    public String name() {
        return "일반 물품";
    }
}
