package com.tipping.auth.dto;

import com.tipping.auth.entity.Role;

public record MeResponse(Long id, String email, String name, Role role) {
}
