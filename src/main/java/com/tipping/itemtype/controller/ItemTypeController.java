package com.tipping.itemtype.controller;

import com.tipping.global.response.ApiResponse;
import com.tipping.global.response.SuccessCode;
import com.tipping.itemtype.dto.ItemTypeResponse;
import com.tipping.itemtype.service.ItemTypeRegistry;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "물품 종류 카탈로그 (QA-1)", description = "프론트가 종류 선택·입력 폼을 하드코딩하지 않게 레지스트리에서 그대로 만든다")
@RestController
@RequiredArgsConstructor
public class ItemTypeController {

    private final ItemTypeRegistry itemTypeRegistry;

    @Operation(summary = "물품 종류 목록 (입력 항목 포함)")
    @GetMapping("/api/item-types")
    public ApiResponse<List<ItemTypeResponse>> getItemTypes() {
        return ApiResponse.ok(SuccessCode.OK, itemTypeRegistry.all().stream()
                .map(t -> new ItemTypeResponse(t.code(), t.name(), t.inputFields())).toList());
    }
}
