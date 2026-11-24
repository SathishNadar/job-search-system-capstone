package com.jss.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

// Response representation of an authenticated user's profile returned by /api/auth/me.
@Schema(description = "Authenticated user account profile")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class UserResponseDTO {

    @Schema(description = "Unique Identifier of the user", example = "1")
    private Long userId;

    @Schema(description = "Account username", example = "capgemini_hr")
    private String username;

    @Schema(description = "Email address", example = "careers@capgemini.com")
    private String email;

    @Schema(description = "Assigned RBAC role (EMPLOYER or JOB_SEEKER)", example = "EMPLOYER")
    private String role;

    @Schema(description = "Account creation timestamp", example = "2026-11-27T11:30:00")
    private LocalDateTime createdDate;

    @Schema(description = "Last modification timestamp", example = "2026-11-27T11:30:00")
    private LocalDateTime modifiedDate;
}
