package com.tipping.auth.dto;

import com.tipping.auth.entity.Role;

public record TokenResponse(String accessToken, Role role) {
}
