package com.jss.auth.controller;

import com.jss.auth.dto.*;
import com.jss.auth.exception.ErrorResponse;
import com.jss.auth.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

// Public: /register, /login, /validate | Protected (Bearer JWT): /me
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
@Tag(name = "Authentication Management", description = "Endpoints for user registration, login, JWT validation, and authenticated profile lookup")
public class AuthController {

    private final AuthService authService;

    @Operation(
            summary = "Register a new Employer or Job Seeker (Public)",
            description = "Hashes password with BCrypt, persists user in auth_db, and returns an immediate JWT token (Option B).")
    @SecurityRequirements()
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Account registered and JWT issued",
                    content = @Content(schema = @Schema(implementation = AuthResponseDTO.class))),
            @ApiResponse(responseCode = "400", description = "Validation error in registration fields",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "409", description = "Username or email already exists",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @PostMapping("/register")
    public ResponseEntity<AuthResponseDTO> register(@Valid @RequestBody RegisterRequestDTO requestDTO) {
        return ResponseEntity.status(HttpStatus.CREATED).body(authService.register(requestDTO));
    }

    @Operation(
            summary = "Authenticate & get JWT token (Public)",
            description = "Accepts either username or email along with password and returns a signed HS256 JWT token.")
    @SecurityRequirements()
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Authentication successful",
                    content = @Content(schema = @Schema(implementation = AuthResponseDTO.class))),
            @ApiResponse(responseCode = "400", description = "Missing required login credentials",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
            @ApiResponse(responseCode = "401", description = "Invalid username/email or password",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @PostMapping("/login")
    public ResponseEntity<AuthResponseDTO> login(@Valid @RequestBody LoginRequestDTO requestDTO) {
        return ResponseEntity.ok(authService.login(requestDTO));
    }

    @Operation(
            summary = "Validate a JWT token (Public)",
            description = "Inspects token passed either via ?token= query parameter or Authorization: Bearer header. Throws 401 if invalid or expired.")
    @SecurityRequirements()
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Token is valid and decoded claims returned",
                    content = @Content(schema = @Schema(implementation = TokenValidationResponseDTO.class))),
            @ApiResponse(responseCode = "401", description = "Invalid, missing, or expired JWT token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @GetMapping("/validate")
    public ResponseEntity<TokenValidationResponseDTO> validateToken(
            @Parameter(description = "Optional Authorization header (Bearer <token>)", hidden = true)
            @RequestHeader(value = "Authorization", required = false) String authHeader,
            @Parameter(description = "JWT token to inspect", example = "eyJhbGciOiJIUzI1NiJ9...")
            @RequestParam(value = "token", required = false) String token) {
        String rawToken = (token != null && !token.isBlank()) ? token : authHeader;
        return ResponseEntity.ok(authService.validateToken(rawToken));
    }

    @Operation(
            summary = "Get currently logged-in user profile (Protected - Bearer JWT)",
            description = "Reads identity securely from the validated JWT in SecurityContextHolder (prevents IDOR attacks).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Authenticated user profile retrieved",
                    content = @Content(schema = @Schema(implementation = UserResponseDTO.class))),
            @ApiResponse(responseCode = "401", description = "Missing, invalid, or expired Bearer JWT token",
                    content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    })
    @GetMapping("/me")
    public ResponseEntity<UserResponseDTO> getCurrentUser(Authentication authentication) {
        return ResponseEntity.ok(authService.getCurrentUser(authentication.getName()));
    }
}
