package com.tipping.itemtype.dto;

import java.util.List;

// 물품 종류별 입력 항목 정의 (누가 입력 · 형식 · 선택지 · 필수)
public record InputField(String name, String inputBy, String format, List<String> options, boolean required) {
}
