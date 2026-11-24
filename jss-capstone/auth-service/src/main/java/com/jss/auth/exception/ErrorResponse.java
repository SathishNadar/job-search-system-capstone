package com.jss.auth.exception;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Schema(description = "Standard API error response structure")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ErrorResponse {

    @Schema(description = "Timestamp when the error occurred", example = "2026-11-27T11:30:00")
    private LocalDateTime timestamp;

    @Schema(description = "HTTP status code", example = "401")
    private int status;

    @Schema(description = "HTTP error title", example = "Unauthorized")
    private String error;

    @Schema(description = "Detailed error message", example = "Invalid username/email or password")
    private String message;

    @Schema(description = "Request URI path", example = "/api/auth/login")
    private String path;
}
