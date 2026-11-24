package com.jss.auth.service;

import com.jss.auth.dto.*;

public interface AuthService {

    AuthResponseDTO register(RegisterRequestDTO requestDTO);

    AuthResponseDTO login(LoginRequestDTO requestDTO);

    TokenValidationResponseDTO validateToken(String token);

    UserResponseDTO getCurrentUser(String username);
}
