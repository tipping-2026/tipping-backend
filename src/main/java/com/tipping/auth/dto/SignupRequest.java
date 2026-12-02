package com.tipping.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SignupRequest(
        @Schema(example = "newuser@tipping.dev") @NotBlank @Email String email,
        @Schema(example = "password1!") @NotBlank @Size(min = 8) String password,
        @Schema(example = "신입생") @NotBlank String name) {
}
