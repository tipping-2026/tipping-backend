package com.tipping.itemtype.dto;

import java.util.List;

public record ItemTypeResponse(String code, String name, List<InputField> inputFields) {
}
