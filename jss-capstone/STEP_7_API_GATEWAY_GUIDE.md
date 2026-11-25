# Step 7: API Gateway (`api-gateway`) — Architecture & Implementation Guide (Gate 1)

> [!NOTE]
> For the conceptual breakdown of why we use **Spring Cloud Gateway Server MVC (Tomcat)**, dynamic Eureka routing (`lb://`), centralized JWT/RBAC offloading, and the Token Bucket Rate Limiting walkthrough, refer to [STEP_7_API_GATEWAY_THEORY.md](file:///c:/Users/satrajes/OneDrive%20-%20Capgemini/Documents/SpringProject/jss-capstone/STEP_7_API_GATEWAY_THEORY.md).

---

## 1. Overview & Architectural Role

The **`api-gateway`** (running on **Port 8080**) acts as the **Single Front Door & Edge Security Enforcer** for the entire **Job Search System (JSS)** microservices architecture.

Key Scope & Design Choices (Locked for Single-Gateway Simplicity):
1. **Single Gateway Instance (Lean & Practical):** Designed specifically as a **single `api-gateway` instance (`8080`)** — zero clustering complexity, zero Redis dependency, and clean Java code you can easily read and audit.
2. **Spring Cloud Gateway Server MVC (Apache Tomcat):** Uses **`spring-cloud-starter-gateway-mvc`** (`4.1.5` in our Spring Cloud `2023.0.3` BOM) rather than Netty/WebFlux, keeping `OncePerRequestFilter`, `HttpServletRequest`, and `HttpServletResponse` syntax identical to Services `8081`–`8087`.
3. **Dynamic Eureka Service Routing (`lb://`):** Resolves `lb://auth-service`, `lb://employer-service`, `lb://jobseeker-service`, `lb://job-service`, `lb://application-service`, and `lb://messaging-service` dynamically from Eureka (`8761`) via Spring Cloud LoadBalancer.
4. **Centralized JWT + Role-Based Access Control (RBAC):** Validates HMAC-SHA256 tokens locally in RAM using `auth-service`'s shared `jwt.secret`, enforces `EMPLOYER` vs `JOB_SEEKER` rules across all protected routes, and forwards trusted `X-Auth-*` identity headers downstream without modifying existing microservices or breaking OpenFeign calls.
5. **Lightweight In-Memory Rate Limiting:** Single-JVM `ConcurrentHashMap<String, TokenBucket>` inside a `OncePerRequestFilter` blocks brute-force logins and request bursts with **`429 Too Many Requests`**.
6. **Centralized Logging, CORS & Uniform Errors:** Single-line traffic timing logs, global CORS handling for browser frontends, and our exact **5-field `ErrorResponse` JSON** envelope (`401`, `403`, `429`).

---

## 2. Service Specifications

| Specification | Configuration Detail |
| :--- | :--- |
| **Artifact ID** | `api-gateway` (added to parent `jss-capstone/pom.xml` `<modules>`) |
| **Port** | `8080` |
| **Database** | **None** (Stateless HTTP router & security filter) |
| **Gateway Engine** | `spring-cloud-starter-gateway-mvc` (**Spring Cloud `2023.0.3` / Gateway `4.1.5`** on **Apache Tomcat**) |
| **Load Balancing** | `spring-cloud-starter-loadbalancer` (`lb://service-name` URI scheme) |
| **Service Discovery** | Eureka Client registered as **`API-GATEWAY`** (`http://localhost:8761/eureka/`) |
| **JWT Library** | `io.jsonwebtoken:jjwt` (`0.12.6` — HS256 verification matching `auth-service`) |
| **Filter Chain Stack** | Servlet `OncePerRequestFilter` (`CorsFilter` -> `LoggingFilter` -> `RateLimitFilter` -> `JwtAuthenticationFilter`) |
| **YAML Route Key** | `spring.cloud.gateway.mvc.routes` |
| **Lombok** | `@Data`, `@NoArgsConstructor`, `@AllArgsConstructor`, `@Builder`, `@RequiredArgsConstructor` |

> [!IMPORTANT]
> **Critical Gateway MVC Proxy Rule:**
> Spring Cloud Gateway Server MVC initializes its own internal HTTP proxy client (`RestClient`) to forward requests resolved by `lb://`. Never register a `@LoadBalanced RestClient.Builder` `@Bean` inside `api-gateway`, and never include reactive `spring-cloud-starter-gateway` (WebFlux/Netty) in `api-gateway/pom.xml`.

---

## 3. Package & Module Structure

Keeping `api-gateway` minimal, clear, and zero-bloat (**10 clean files + `pom.xml` + `application.yml`**):

```text
jss-capstone/api-gateway/
├── pom.xml                                        <-- Gateway MVC + LoadBalancer + Eureka + JJWT 0.12.6 + Lombok
└── src/main/
    ├── java/com/jss/gateway/
    │   ├── ApiGatewayApplication.java             <-- @SpringBootApplication
    │   ├── config/
    │   │   ├── CorsConfig.java                    <-- HIGHEST_PRECEDENCE Servlet CorsFilter for UI/browser access
    │   │   └── RouteValidator.java                <-- Central Public vs EMPLOYER vs JOB_SEEKER vs Authenticated rules
    │   ├── exception/
    │   │   └── ErrorResponse.java                 <-- Standard 5-field Lombok DTO (matches auth-service)
    │   ├── filter/
    │   │   ├── LoggingFilter.java                 <-- Order 1: Logs Method, Path, Identity/Role, Status & Latency (ms)
    │   │   ├── RateLimitFilter.java               <-- Order 2: Simple single-JVM ConcurrentHashMap Token Bucket (429)
    │   │   └── JwtAuthenticationFilter.java       <-- Order 3: Public skip, Bearer JWT validation, RBAC, X-Auth-* wrap
    │   └── util/
    │       ├── JwtUtil.java                       <-- Verifies HS256 JWT via shared jwt.secret & reads claims
    │       └── GatewayErrorWriter.java            <-- Shared helper writing uniform 5-field ErrorResponse JSON
    └── resources/
        └── application.yml                        <-- Port 8080, Eureka, shared jwt.secret, spring.cloud.gateway.mvc.routes
```

---

## 4. Dynamic Eureka Routes (`spring.cloud.gateway.mvc.routes`)

All external clients call **`http://localhost:8080/...`**. No downstream port (`8081`–`8087`) needs to be exposed directly to callers once Gateway runs:

| Route ID | Gateway Incoming Path Predicate | Target Eureka URI (`lb://`) | Backing Port (Dev) | Backing Microservice |
| :--- | :--- | :--- | :--- | :--- |
| `auth-service` | `Path=/api/auth/**` | `lb://auth-service` | `8081` | `AuthController` |
| `employer-service` | `Path=/api/employers/**` | `lb://employer-service` | `8082` | `EmployerController` |
| `jobseeker-service` | `Path=/api/jobseekers/**` | `lb://jobseeker-service` | `8083` | `JobSeekerController` |
| `job-service` | `Path=/api/jobs/**` | `lb://job-service` | `8084` | `JobController` |
| `application-service` | `Path=/api/applications/**` | `lb://application-service` | `8085` | `JobApplicationController` |
| `messaging-service` | `Path=/api/messages/**` | `lb://messaging-service` | `8087` | `MessageController` |

*(No `StripPrefix` filter is used because downstream controllers already listen on `/api/auth`, `/api/employers`, `/api/jobseekers`, `/api/jobs`, `/api/applications`, and `/api/messages`.)*

---

## 5. Exact Endpoint & RBAC Rules Matrix (Verified Against All 6 Controllers)

Every controller endpoint currently implemented across `jss-capstone` maps to one of **4 Access Tiers** in `RouteValidator.java`:

### Tier 1: Public Routes (`permitAll` — No JWT Required)

| Service | Method | Exact Controller URI | Purpose |
| :--- | :--- | :--- | :--- |
| `auth-service` | `POST` | `/api/auth/register` | User sign-up (`EMPLOYER` or `JOB_SEEKER`) |
| `auth-service` | `POST` | `/api/auth/login` | Credential check & JWT issuance |
| `auth-service` | `GET` | `/api/auth/validate` | Token inspection utility |
| `employer-service` | `GET` | `/api/employers`, `/api/employers/search`, `/api/employers/{id}` | Browse/search public company profiles |
| `job-service` | `GET` | `/api/jobs`, `/api/jobs/search`, `/api/jobs/{id}` | Browse/search open job postings |

### Tier 2: `EMPLOYER` Only (`403 Forbidden` if `JOB_SEEKER`)

| Service | Method | Exact Controller URI | Purpose |
| :--- | :--- | :--- | :--- |
| `employer-service` | `POST`, `PUT`, `DELETE` | `/api/employers`, `/api/employers/{id}` | Create, edit, or delete company profile |
| `job-service` | `POST`, `PUT`, `DELETE` | `/api/jobs`, `/api/jobs/{id}` | Publish, update, or deactivate jobs |
| `job-service` | `GET` | `/api/jobs/employer/{employerId}` | View all jobs posted by an employer |
| `jobseeker-service` | `GET` | `/api/jobseekers`, `/api/jobseekers/search` | Recruiters browse/search candidates by skills/experience |
| `application-service` | `GET` | `/api/applications/job/{jobId}`, `/api/applications/job/{jobId}/status/{status}` | View & filter applicants for a job opening |
| `application-service` | `PATCH` | `/api/applications/{id}/status` | Shortlist / Reject candidate applications |

### Tier 3: `JOB_SEEKER` Only (`403 Forbidden` if `EMPLOYER`)

| Service | Method | Exact Controller URI | Purpose |
| :--- | :--- | :--- | :--- |
| `jobseeker-service` | `POST`, `PUT`, `DELETE` | `/api/jobseekers`, `/api/jobseekers/{id}` | Create, update, or delete candidate resume profile |
| `application-service` | `POST` | `/api/applications` | Apply for a job posting |
| `application-service` | `GET` | `/api/applications/jobseeker/{jobSeekerId}` | Candidate tracks own application history |
| `application-service` | `DELETE` | `/api/applications/{id}` | Candidate withdraws an application |

### Tier 4: Any Authenticated User (`EMPLOYER` OR `JOB_SEEKER` — Valid JWT Required)

| Service | Method | Exact Controller URI | Purpose |
| :--- | :--- | :--- | :--- |
| `auth-service` | `GET` | `/api/auth/me` | View own authenticated account metadata |
| `jobseeker-service` | `GET` | `/api/jobseekers/{id}` | Employer reviews candidate profile OR candidate views own profile |
| `application-service` | `GET` | `/api/applications/{id}` | View single application detail |
| `messaging-service` | `POST`, `GET` | `/api/messages`, `/api/messages/conversation` | Send message or view employer-candidate thread |

> [!WARNING]
> **Critical Route-Matching Order Rule in `RouteValidator.java`:**
> Specific sub-paths MUST be evaluated **before** generic `{id}` wildcards!
> * `GET /api/jobs/employer/{employerId}` (**`EMPLOYER` Only**) must match **before** `GET /api/jobs/{id}` (**Public**)! Otherwise `/api/jobs/employer/1` would match `/api/jobs/*` as public.
> * `GET /api/applications/job/{jobId}/**` (**`EMPLOYER` Only**) and `GET /api/applications/jobseeker/{id}` (**`JOB_SEEKER` Only**) must match **before** `GET /api/applications/{id}` (**Any Authenticated User**).
> * `GET /api/jobseekers/search` (**`EMPLOYER` Only**) must match **before** `GET /api/jobseekers/{id}` (**Any Authenticated User**).
> * Unknown paths/methods not matching any Tier 1–4 rule default cleanly to **Authenticated-required** (`401` if no token; forwarded to microservice `404` if authenticated).

---

## 6. Servlet Filter Pipeline Order & Behavior

Every HTTP request arriving at port `8080` traverses 4 cleanly ordered Servlet filters before Gateway MVC proxies to `lb://...`:

```text
Incoming HTTP Request (:8080)
  │
  ▼  1. CorsConfig (CorsFilter — Ordered.HIGHEST_PRECEDENCE)
  │     Allows configured frontend origins (3000, 5173, 4200) & handles preflight OPTIONS
  │
  ▼  2. LoggingFilter (OncePerRequestFilter — Order: HIGHEST_PRECEDENCE + 1)
  │     Starts timer -> runs chain -> logs "[GATEWAY] METHOD /path | Role: ... | Status: 200 | Time: 18 ms"
  │     (Placed early so blocked 401 / 403 / 429 attempts are ALSO logged!)
  │
  ▼  3. RateLimitFilter (OncePerRequestFilter — Order: HIGHEST_PRECEDENCE + 2)
  │     Single-JVM ConcurrentHashMap<String, TokenBucket> keyed by IP + tier:
  │       • Auth Burst Guard (POST /api/auth/login, POST /api/auth/register): capacity=5, refill=1 token / 10s
  │       • General API Tier (all other /api/** routes):                     capacity=30, refill=5 tokens / 1s (6s to fill)
  │     Bucket empty? -> Immediate 429 Too Many Requests + Retry-After header!
  │
  ▼  4. JwtAuthenticationFilter (OncePerRequestFilter — Order: HIGHEST_PRECEDENCE + 3)
  │     • Skips OPTIONS preflight & RouteValidator.isPublic(path, method) routes
  │     • Validates Authorization: Bearer <token> via JwtUtil (401 if missing/expired/invalid)
  │     • Checks RouteValidator.isAuthorized(path, method, role) (403 if wrong role)
  │     • Strips any client-spoofed X-Auth-* headers & attaches trusted:
  │       X-Auth-User-Id, X-Auth-Username, X-Auth-Role via HttpServletRequestWrapper
  │
  ▼  5. Gateway MVC Router (spring.cloud.gateway.mvc.routes -> lb://<service>)
        Resolves live host:port via Eureka & forwards request via Tomcat RestClient!
```

### Lightweight Rate Limiting Implementation Notes (`RateLimitFilter.java`)
* **Caller Key Extraction:** Checks `X-Forwarded-For` first (if present, takes the leftmost client IP), otherwise falls back to `request.getRemoteAddr()`.
* **Two Simple Bucket Tiers:**
  * `"LOGIN:" + clientIp` for `POST /api/auth/login` and `POST /api/auth/register` (`capacity = 5`, `refill = 0.1 tokens/sec`, i.e., `1 token / 10 sec`, returning `Retry-After: 10`).
  * `"API:" + clientIp` for all other `/api/**` calls (`capacity = 30`, `refill = 5 tokens/sec`, i.e., `6 seconds` to refill from 0 to 30, returning `Retry-After: 1`).
* **Thread-Safe & Zero External Dependencies:** Uses standard JDK `ConcurrentHashMap<String, TokenBucket>` with simple synchronized fractional refill inside a tiny inner `TokenBucket` class (`~35–50` lines total, no Redis, no Guava/Bucket4j library needed unless you later decide to swap it out). To avoid unbounded map growth over long runs, a tiny cleanup guard can clear stale buckets when map size exceeds e.g. `10,000` entries.

---

## 7. Uniform Error Responses (`ErrorResponse.java`)

All Gateway rejections (`RateLimitFilter` and `JwtAuthenticationFilter`) use `GatewayErrorWriter` to output the **exact same 5-field JSON envelope** already established across Services `8081`–`8087`:

```json
{
  "timestamp": "2026-11-30T15:05:00",
  "status": 403,
  "error": "Forbidden",
  "message": "Access Denied: Role 'JOB_SEEKER' is not authorized for POST /api/jobs",
  "path": "/api/jobs"
}
```

| Rejection Scenario | Filter Layer | HTTP Status | `error` | Example `message` |
| :--- | :--- | :--- | :--- | :--- |
| Bucket exhausted (`0` tokens) | `RateLimitFilter` | `429` | `"Too Many Requests"` | `"Rate limit exceeded. Too many requests—please retry shortly."` |
| Missing `Authorization: Bearer ` header | `JwtAuthenticationFilter` | `401` | `"Unauthorized"` | `"Authentication required: missing Authorization Bearer header"` |
| Tampered, malformed, or expired JWT | `JwtAuthenticationFilter` | `401` | `"Unauthorized"` | `"Invalid or expired JWT token"` |
| Valid JWT with wrong role (`JOB_SEEKER` posting job) | `JwtAuthenticationFilter` | `403` | `"Forbidden"` | `"Access Denied: Role 'JOB_SEEKER' is not authorized for POST /api/jobs"` |

---

## 8. Gate 1 Alignment Checklist (Locked In)

All **4 alignment points** are now finalized:

1. **Shared `jwt.secret` Aligned (`auth-service` Fixed):**
   Stray trailing space in [auth-service/application.properties](file:///c:/Users/satrajes/OneDrive%20-%20Capgemini/Documents/SpringProject/jss-capstone/auth-service/src/main/resources/application.properties#L30) has been trimmed (`JSSMicroservicesJWTSecretKey2026AuthServiceSecure` — exact 49 chars). Both `auth-service` and `api-gateway` will use this identical key.
2. **Profile Registration Flow Locked In:**
   * `POST /api/employers` -> **`EMPLOYER`** JWT only.
   * `POST /api/jobseekers` -> **`JOB_SEEKER`** JWT only.
   *(Users register/login via `/api/auth/register` or `/api/auth/login` first, then create their domain profile with the issued JWT).*
3. **Candidate Lookup RBAC Locked In:**
   * `GET /api/jobseekers` & `GET /api/jobseekers/search` -> **`EMPLOYER`** only.
   * `GET /api/jobseekers/{id}` -> **Any Authenticated User (`EMPLOYER` or `JOB_SEEKER`)**.
4. **Rate Limit Thresholds Locked In (`RateLimitFilter.java`):**
   * **Tier A (`POST /api/auth/login`, `POST /api/auth/register`):** `5 burst`, `1 token / 10s` (`50s` to full).
   * **Tier B (All other `/api/**` routes):** `30 burst`, `5 tokens / sec` (`6s` to full).

**Gate 1 is locked in — say `"proceed"` whenever you are ready to start Gate 2 code generation for `api-gateway`!**
