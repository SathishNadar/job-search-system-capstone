package com.jss.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Schema(description = "Authentication response containing JWT token and identity metadata")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuthResponseDTO {

    @Schema(description = "Signed HMAC-SHA256 JSON Web Token", example = "eyJhbGciOiJIUzI1NiJ9...")
    private String token;

    @Schema(description = "HTTP token scheme", example = "Bearer")
    private String tokenType;

    @Schema(description = "Token lifetime in milliseconds", example = "86400000")
    private long expiresInMs;

    @Schema(description = "Unique Identifier of the user", example = "1")
    private Long userId;

    @Schema(description = "Account username", example = "capgemini_hr")
    private String username;

    @Schema(description = "Account email address", example = "careers@capgemini.com")
    private String email;

    @Schema(description = "Assigned RBAC role (EMPLOYER or JOB_SEEKER)", example = "EMPLOYER")
    private String role;
}
