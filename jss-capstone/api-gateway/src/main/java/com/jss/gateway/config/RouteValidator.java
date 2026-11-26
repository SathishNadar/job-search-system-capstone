package com.jss.gateway.config;

import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;

import java.util.List;


// Central table-driven RBAC matrix mapping HTTP method + path patterns to required roles.
@Component
public class RouteValidator {

    public enum AccessLevel {
        PUBLIC,
        EMPLOYER_ONLY,
        JOB_SEEKER_ONLY,
        AUTHENTICATED
    }

    private record RouteRule(HttpMethod method, String pattern, AccessLevel accessLevel) {
    }

    private static final List<RouteRule> ROUTE_RULES = List.of(
            // Auth Service
            new RouteRule(HttpMethod.POST, "/api/auth/register", AccessLevel.PUBLIC),
            new RouteRule(HttpMethod.POST, "/api/auth/login", AccessLevel.PUBLIC),
            new RouteRule(HttpMethod.GET, "/api/auth/validate", AccessLevel.PUBLIC),
            new RouteRule(HttpMethod.GET, "/api/auth/me", AccessLevel.AUTHENTICATED),

            // Employer Service
            new RouteRule(HttpMethod.GET, "/api/employers/search", AccessLevel.PUBLIC),
            new RouteRule(HttpMethod.GET, "/api/employers/*", AccessLevel.PUBLIC),
            new RouteRule(HttpMethod.GET, "/api/employers", AccessLevel.PUBLIC),
            new RouteRule(HttpMethod.POST, "/api/employers", AccessLevel.EMPLOYER_ONLY),
            new RouteRule(HttpMethod.PUT, "/api/employers/*", AccessLevel.EMPLOYER_ONLY),
            new RouteRule(HttpMethod.DELETE, "/api/employers/*", AccessLevel.EMPLOYER_ONLY),

            // Job Seeker Service
            new RouteRule(HttpMethod.GET, "/api/jobseekers/search", AccessLevel.EMPLOYER_ONLY),
            new RouteRule(HttpMethod.GET, "/api/jobseekers", AccessLevel.EMPLOYER_ONLY),
            new RouteRule(HttpMethod.GET, "/api/jobseekers/*", AccessLevel.AUTHENTICATED),
            new RouteRule(HttpMethod.POST, "/api/jobseekers", AccessLevel.JOB_SEEKER_ONLY),
            new RouteRule(HttpMethod.PUT, "/api/jobseekers/*", AccessLevel.JOB_SEEKER_ONLY),
            new RouteRule(HttpMethod.DELETE, "/api/jobseekers/*", AccessLevel.JOB_SEEKER_ONLY),

            // Job Service
            new RouteRule(HttpMethod.GET, "/api/jobs/employer/*", AccessLevel.EMPLOYER_ONLY),
            new RouteRule(HttpMethod.GET, "/api/jobs/search", AccessLevel.PUBLIC),
            new RouteRule(HttpMethod.GET, "/api/jobs/*", AccessLevel.PUBLIC),
            new RouteRule(HttpMethod.GET, "/api/jobs", AccessLevel.PUBLIC),
            new RouteRule(HttpMethod.POST, "/api/jobs", AccessLevel.EMPLOYER_ONLY),
            new RouteRule(HttpMethod.PUT, "/api/jobs/*", AccessLevel.EMPLOYER_ONLY),
            new RouteRule(HttpMethod.DELETE, "/api/jobs/*", AccessLevel.EMPLOYER_ONLY),

            // Application Service
            new RouteRule(HttpMethod.GET, "/api/applications/job/**", AccessLevel.EMPLOYER_ONLY),
            new RouteRule(HttpMethod.GET, "/api/applications/jobseeker/*", AccessLevel.JOB_SEEKER_ONLY),
            new RouteRule(HttpMethod.GET, "/api/applications/*", AccessLevel.AUTHENTICATED),
            new RouteRule(HttpMethod.POST, "/api/applications", AccessLevel.JOB_SEEKER_ONLY),
            new RouteRule(HttpMethod.PATCH, "/api/applications/*/status", AccessLevel.EMPLOYER_ONLY),
            new RouteRule(HttpMethod.DELETE, "/api/applications/*", AccessLevel.JOB_SEEKER_ONLY),

            // Messaging Service
            new RouteRule(HttpMethod.POST, "/api/messages", AccessLevel.AUTHENTICATED),
            new RouteRule(HttpMethod.GET, "/api/messages/conversation", AccessLevel.AUTHENTICATED)
    );

    private final AntPathMatcher pathMatcher = new AntPathMatcher();

    //Resolves required access tier for an incoming request, failing closed to AUTHENTICATED if unmapped.
    public AccessLevel resolveRequiredAccess(String httpMethod, String requestPath) {
        String normalizedPath = normalizePath(requestPath);
        for (RouteRule rule : ROUTE_RULES) {
            if (rule.method().name().equalsIgnoreCase(httpMethod) && pathMatcher.match(rule.pattern(), normalizedPath)) {
                //rule.method(): Returns a Spring HttpMethod object 
                //rule.method().name(): Returns the String
                //coz (httpMethod) is a String...
                return rule.accessLevel();
            }
        }
        return AccessLevel.AUTHENTICATED;
    }

    // Verifies whether the authenticated role from the JWT satisfies the matched route policy.
    //role (String): Extracted from the "role" claim inside the verified JWT token via jwtUtil.extractRole(claims)
    public boolean isRoleAllowed(AccessLevel required, String role) { 
        return switch (required) {
            case PUBLIC -> true;
            case AUTHENTICATED -> "EMPLOYER".equals(role) || "JOB_SEEKER".equals(role);
            case EMPLOYER_ONLY -> "EMPLOYER".equals(role);
            case JOB_SEEKER_ONLY -> "JOB_SEEKER".equals(role);
        };
    }

    private String normalizePath(String path) {
        if (path == null || path.isEmpty()) {
            return "/";
        }
        return (path.length() > 1 && path.endsWith("/"))
                ? path.substring(0, path.length() - 1) //removes last char if last+_char="/", so accidental URL endings still match ROUTE_RULES
                : path;
    }
}
