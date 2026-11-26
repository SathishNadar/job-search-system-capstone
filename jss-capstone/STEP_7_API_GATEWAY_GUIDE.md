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
5. **Uniform Errors:** Returns our exact **5-field `ErrorResponse` JSON** envelope (`401`, `403`). *(Rate Limiting, CORS, custom request logging, record ownership, and automated tests are documented in Future Scope.)*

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
| **Filter Chain Stack** | Servlet `OncePerRequestFilter` (`JwtAuthenticationFilter`) |
| **YAML Route Key** | `spring.cloud.gateway.mvc.routes` |
| **Lombok** | `@Data`, `@NoArgsConstructor`, `@AllArgsConstructor`, `@Builder`, `@RequiredArgsConstructor` |

> [!IMPORTANT]
> **Critical Gateway MVC Proxy Rule:**
> Spring Cloud Gateway Server MVC initializes its own internal HTTP proxy client (`RestClient`) to forward requests resolved by `lb://`. Never register a `@LoadBalanced RestClient.Builder` `@Bean` inside `api-gateway`, and never include reactive `spring-cloud-starter-gateway` (WebFlux/Netty) in `api-gateway/pom.xml`.

---

## 3. Package & Module Structure

Keeping `api-gateway` minimal, clear, and zero-bloat (**6 clean Java files + `pom.xml` + `application.yml`**):

```text
jss-capstone/api-gateway/
├── pom.xml                                        <-- Gateway MVC + LoadBalancer + Eureka + JJWT 0.12.6 + Lombok
└── src/main/
    ├── java/com/jss/gateway/
    │   ├── ApiGatewayApplication.java             <-- @SpringBootApplication
    │   ├── config/
    │   │   └── RouteValidator.java                <-- Central Public vs EMPLOYER vs JOB_SEEKER vs Authenticated rules
    │   ├── exception/
    │   │   └── ErrorResponse.java                 <-- Standard 5-field Lombok DTO (matches auth-service)
    │   ├── filter/
    │   │   └── JwtAuthenticationFilter.java       <-- Public skip, Bearer JWT validation, RBAC, X-Auth-* header wrap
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

Every HTTP request arriving at port `8080` passes through our edge security filter before Gateway MVC proxies to `lb://...`:

```text
Incoming HTTP Request (:8080)
  │
  ▼  1. JwtAuthenticationFilter (OncePerRequestFilter — Order: HIGHEST_PRECEDENCE + 3)
  │     • Skips OPTIONS preflight & RouteValidator.resolveRequiredAccess(...) == PUBLIC routes
  │     • Validates Authorization: Bearer <token> via JwtUtil (401 if missing/expired/invalid)
  │     • Checks RouteValidator.isRoleAllowed(requiredAccess, role) (403 if wrong role)
  │     • Strips any client-spoofed X-Auth-* headers & attaches trusted:
  │       X-Auth-User-Id, X-Auth-Username, X-Auth-Role via HttpServletRequestWrapper
  │
  ▼  2. Gateway MVC Router (spring.cloud.gateway.mvc.routes -> lb://<service>)
        Resolves live host:port via Eureka & forwards request via Tomcat RestClient!
```

---

## 7. Uniform Error Responses (`ErrorResponse.java`)

All Gateway security rejections from `JwtAuthenticationFilter` use `GatewayErrorWriter` to output the **exact same 5-field JSON envelope** already established across Services `8081`–`8087`:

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
| Missing `Authorization: Bearer ` header | `JwtAuthenticationFilter` | `401` | `"Unauthorized"` | `"Authentication required: missing Authorization Bearer header"` |
| Tampered, malformed, or expired JWT | `JwtAuthenticationFilter` | `401` | `"Unauthorized"` | `"Invalid or expired JWT token"` |
| Valid JWT with wrong role (`JOB_SEEKER` posting job) | `JwtAuthenticationFilter` | `403` | `"Forbidden"` | `"Access Denied: Role 'JOB_SEEKER' is not authorized for POST /api/jobs"` |

---

## 8. Alignment Checklist (Locked In) & Future Scope

1. **Shared `jwt.secret` Aligned (`auth-service` Fixed):**
   Stray trailing space in [auth-service/application.properties](file:///c:/Users/satrajes/OneDrive%20-%20Capgemini/Documents/SpringProject/jss-capstone/auth-service/src/main/resources/application.properties#L30) has been trimmed (`JSSMicroservicesJWTSecretKey2026AuthServiceSecure` — exact 49 chars). Both `auth-service` and `api-gateway` use this identical key.
2. **Profile Registration Flow Locked In:**
   * `POST /api/employers` -> **`EMPLOYER`** JWT only.
   * `POST /api/jobseekers` -> **`JOB_SEEKER`** JWT only.
   *(Users register/login via `/api/auth/register` or `/api/auth/login` first, then create their domain profile with the issued JWT).*
3. **Candidate Lookup RBAC Locked In:**
   * `GET /api/jobseekers` & `GET /api/jobseekers/search` -> **`EMPLOYER`** only.
   * `GET /api/jobseekers/{id}` -> **Any Authenticated User (`EMPLOYER` or `JOB_SEEKER`)**.

> [!TIP]
> **Future Scope (Removed / Deferred from Current Implementation for Simplicity):**
> * **Rate Limiting (`RateLimitFilter` — Token Bucket / Redis for multi-instance):** Protect `POST /api/auth/login` & `/register` (`5` burst, `1` token / `10s`) and general `/api/**` routes (`30` burst, `5` tokens / `sec`, `6s` to full) against brute-force attacks and traffic floods with `429 Too Many Requests` + `Retry-After`.
> * **Centralized CORS (`CorsConfig`):** Add global `CorsFilter` (`FilterRegistrationBean` at `Ordered.HIGHEST_PRECEDENCE`) for frontend browser origins (`localhost:3000`, `5173`, `4200`) once UI development begins.
> * **Custom Request Logging (`LoggingFilter`):** Re-add single-line Gateway traffic & latency logging (`[GATEWAY] METHOD /path | Role | Status | Time (ms)`).
> * **Record-Level Ownership (IDOR / BOLA Protection):** Link `authUserId` (from Gateway's verified `X-Auth-User-Id` header) on `Employer` and `JobSeeker` entities so domain services enforce per-owner updates/deletes (e.g., preventing Employer A from modifying/deleting Employer B's jobs or Candidate A from withdrawing Candidate B's applications).
> * **Automated Filter & Route Tests (`src/test`):** Add JUnit 5 + MockMvc / embedded Tomcat tests (`RouteValidatorTest`, `JwtAuthenticationFilterTest`, `ApiGatewayContextTest`) when adding test suites later.

**Gate 2 Implemented:** `api-gateway` (`8080`) is built and compiles cleanly (`6` Java files).
