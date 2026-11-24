package com.jss.auth.service.impl;

import com.jss.auth.dto.*;
import com.jss.auth.entity.User;
import com.jss.auth.exception.DuplicateUserException;
import com.jss.auth.exception.UnauthorizedException;
import com.jss.auth.exception.UserNotFoundException;
import com.jss.auth.repository.UserRepository;
import com.jss.auth.security.JwtUtil;
import com.jss.auth.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtUtil jwtUtil;

    @Override
    @Transactional
    public AuthResponseDTO register(RegisterRequestDTO requestDTO) {
        String cleanUsername = requestDTO.getUsername().trim();
        String cleanEmail = requestDTO.getEmail().trim().toLowerCase();

        if (userRepository.existsByUsernameIgnoreCase(cleanUsername)) {
            throw new DuplicateUserException("Username '" + cleanUsername + "' is already taken");
        }
        if (userRepository.existsByEmailIgnoreCase(cleanEmail)) {
            throw new DuplicateUserException("Email '" + cleanEmail + "' is already registered");
        }

        User user = User.builder()
                .username(cleanUsername)
                .email(cleanEmail)
                .password(passwordEncoder.encode(requestDTO.getPassword()))
                .role(requestDTO.getRole().trim())
                .build();

        User savedUser = userRepository.save(user);
        return buildAuthResponse(savedUser);
    }

    @Override
    @Transactional(readOnly = true)
    public AuthResponseDTO login(LoginRequestDTO requestDTO) {
        String identifier = requestDTO.getUsernameOrEmail().trim();

        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(identifier, requestDTO.getPassword()));

        User user = userRepository.findByUsernameOrEmail(identifier, identifier)
                .orElseThrow(() -> new UnauthorizedException("Invalid username/email or password"));

        return buildAuthResponse(user);
    }

    @Override
    public TokenValidationResponseDTO validateToken(String token) {
        if (token == null || token.isBlank()) {
            throw new UnauthorizedException("JWT token is required for validation");
        }

        String cleanToken = token.startsWith("Bearer ") ? token.substring(7).trim() : token.trim();
        try {
            jwtUtil.validateToken(cleanToken);
            Long userId = jwtUtil.extractUserId(cleanToken);
            String username = jwtUtil.extractUsername(cleanToken);
            String role = jwtUtil.extractRole(cleanToken);

            return TokenValidationResponseDTO.builder()
                    .valid(true)
                    .userId(userId)
                    .username(username)
                    .role(role)
                    .message("Token is valid")
                    .build();
        } catch (Exception ex) {
            throw new UnauthorizedException("Invalid or expired JWT token");
        }
    }

    @Override
    @Transactional(readOnly = true)
    public UserResponseDTO getCurrentUser(String username) {
        User user = userRepository.findByUsername(username)
                .orElseThrow(() -> new UserNotFoundException(username));

        return UserResponseDTO.builder()
                .userId(user.getUserId())
                .username(user.getUsername())
                .email(user.getEmail())
                .role(user.getRole())
                .createdDate(user.getCreatedDate())
                .modifiedDate(user.getModifiedDate())
                .build();
    }

    private AuthResponseDTO buildAuthResponse(User user) {
        String jwtToken = jwtUtil.generateToken(user);
        return AuthResponseDTO.builder()
                .token(jwtToken)
                .tokenType("Bearer")
                .expiresInMs(jwtUtil.getJwtExpirationMs())
                .userId(user.getUserId())
                .username(user.getUsername())
                .email(user.getEmail())
                .role(user.getRole())
                .build();
    }
}
