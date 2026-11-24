package com.jss.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;


// Response returned by /api/auth/validate when a valid JWT is inspected.
@Schema(description = "JWT token validation response with extracted claims")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TokenValidationResponseDTO {

    @Schema(description = "Whether the token signature and expiration are valid", example = "true")
    private boolean valid;

    @Schema(description = "User ID extracted from JWT claims", example = "1")
    private Long userId;

    @Schema(description = "Username extracted from JWT subject claim", example = "capgemini_hr")
    private String username;

    @Schema(description = "Role extracted from JWT claims", example = "EMPLOYER")
    private String role;

    @Schema(description = "Validation status message", example = "Token is valid")
    private String message;
}
