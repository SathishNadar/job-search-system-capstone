package com.jss.gateway.filter;

import com.jss.gateway.config.RouteValidator;
import com.jss.gateway.config.RouteValidator.AccessLevel;
import com.jss.gateway.util.GatewayErrorWriter;
import com.jss.gateway.util.JwtUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
 
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 3) //it equals Integer.MIN_VALUE (-2,147,483,648). now + 3 = -2,147,483,645. (this makes RateLimitter run b4 jwt auth)
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String HEADER_PREFIX = "x-auth-";

    private final RouteValidator routeValidator;
    private final JwtUtil jwtUtil;
    private final GatewayErrorWriter errorWriter;

    // @Override
    // protected boolean shouldNotFilter(HttpServletRequest request) { //shouldNotFilter is a built-in OncePerRequestFilter hook (if true doFilterInternal is skipped. else runs it.)
    //     return HttpMethod.OPTIONS.matches(request.getMethod());
    // }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        AccessLevel requiredAccess = routeValidator.resolveRequiredAccess(request.getMethod(), path);

        // Strip any client-supplied X-Auth-* headers even on public routes to prevent spoofing
        if (requiredAccess == AccessLevel.PUBLIC) {
            filterChain.doFilter(new HeaderSanitizingRequestWrapper(request, Map.of()), response);
            return;
        }

        String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
            errorWriter.writeError(
                    response,
                    HttpStatus.UNAUTHORIZED,
                    "Authentication required: missing Authorization Bearer header",
                    path
            );
            return;
        }

        String token = authHeader.substring(BEARER_PREFIX.length()).trim();
        Claims claims;
        try {
            claims = jwtUtil.extractValidClaims(token);
        } catch (JwtException | IllegalArgumentException ex) {
            errorWriter.writeError(
                    response,
                    HttpStatus.UNAUTHORIZED,
                    "Invalid or expired JWT token",
                    path
            );
            return;
        }

        Long userId = jwtUtil.extractUserId(claims);
        String username = jwtUtil.extractUsername(claims);
        String role = jwtUtil.extractRole(claims);

        if (userId == null || username == null || username.isBlank() || role == null || role.isBlank()) {
            errorWriter.writeError(
                    response,
                    HttpStatus.UNAUTHORIZED,
                    "Invalid JWT claims",
                    path
            );
            return;
        }

        if (!routeValidator.isRoleAllowed(requiredAccess, role)) {
            errorWriter.writeError(
                    response,
                    HttpStatus.FORBIDDEN,
                    "Access Denied: Role '" + role + "' is not authorized for " + request.getMethod() + " " + path,
                    path
            );
            return;
        }

        Map<String, String> trustedHeaders = Map.of(
                "X-Auth-User-Id", String.valueOf(userId),
                "X-Auth-Username", username,
                "X-Auth-Role", role
        );
        filterChain.doFilter(new HeaderSanitizingRequestWrapper(request, trustedHeaders), response);
    }

    /**
    Because HttpServletRequest is locked as read-only, HeaderSanitizingRequestWrapper sits on top of the original request like a filter mask. It holds two things inside it:
        1. request: The original incoming HTTP request (which might contain fake X-Auth-* headers from an attacker).
        2. trustedHeaders: A Java Map<String, String> that only the Gateway creates.
     */
    private static final class HeaderSanitizingRequestWrapper extends HttpServletRequestWrapper {

        private final Map<String, String> trustedHeaders;

        private HeaderSanitizingRequestWrapper(HttpServletRequest request, Map<String, String> headersToSet) {
            super(request);
            this.trustedHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            this.trustedHeaders.putAll(headersToSet);
        }

        @Override
        public String getHeader(String name) {
            if (name != null && isAuthHeader(name)) { 
                return trustedHeaders.get(name); //If the downstream microservice asks for X-Auth-*, the wrapper intercepts the call and answers from trustedHeaders
            }
            return super.getHeader(name); //If it asks for anything else (Content-Type, Accept), super.getHeader(name) delegates the call down to the original request saved inside super(request)
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            if (name != null && isAuthHeader(name)) {
                String value = trustedHeaders.get(name);
                return (value != null)
                        ? Collections.enumeration(List.of(value)) //(Protected route), wrap that single value in a list
                        : Collections.emptyEnumeration(); //(Public route), return an empty list
            }
            return super.getHeaders(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            Set<String> names = new LinkedHashSet<>();
            Enumeration<String> delegateNames = super.getHeaderNames();
            while (delegateNames.hasMoreElements()) {
                String headerName = delegateNames.nextElement();
                if (!isAuthHeader(headerName)) {
                    names.add(headerName);
                }
            }
            names.addAll(trustedHeaders.keySet());
            return Collections.enumeration(names);
        }

        private boolean isAuthHeader(String name) {
            return name.toLowerCase(Locale.ROOT).startsWith(HEADER_PREFIX);
        }
    }
}
