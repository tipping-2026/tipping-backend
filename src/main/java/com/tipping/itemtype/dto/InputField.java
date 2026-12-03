package com.tipping.itemtype.dto;

import java.util.List;

// 물품 종류별 입력 항목 정의 (이름 · 화면에 보이는 이름 · 누가 입력 · 형식 · 선택지 · 필수)
// label은 한글 표시 이름이다. 각 물품 종류가 자기 항목의 라벨을 직접 정한다(프론트가 키별 문구를 하드코딩하지 않는다).
public record InputField(String name, String label, String inputBy, String format, List<String> options, boolean required) {
}
