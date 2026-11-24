package com.jss.auth.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Schema(description = "Payload to register a new user account")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RegisterRequestDTO {

    @Schema(description = "Unique login username", example = "capgemini_hr", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "Username is required")
    @Size(min = 3, max = 50, message = "Username must be between 3 and 50 characters")
    private String username;

    @Schema(description = "Unique email address", example = "careers@capgemini.com", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "Email is required")
    @Email(message = "Email must be a valid email address")
    private String email;

    @Schema(description = "Account password (stored hashed with BCrypt)", example = "Pass@123", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "Password is required")
    @Size(min = 6, max = 100, message = "Password must be at least 6 characters")
    private String password;

    @Schema(description = "User role: EMPLOYER or JOB_SEEKER", example = "EMPLOYER", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "Role is required")
    @Pattern(regexp = "^(EMPLOYER|JOB_SEEKER)$", message = "Role must be either 'EMPLOYER' or 'JOB_SEEKER'")
    private String role;
}
