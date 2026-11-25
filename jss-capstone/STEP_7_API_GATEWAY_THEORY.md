# Step 7: API Gateway (`api-gateway`) Theory & Microservices Integration Guide

> [!NOTE]
> **Purpose of This Document:** Before designing the formal Gate 1 route & exception contract (`STEP_7_API_GATEWAY_GUIDE.md`) and generating code, this document explains **what an API Gateway is**, **why we use Spring Cloud Gateway Server MVC (Apache Tomcat) instead of WebFlux/Netty**, **how it integrates dynamically with Eureka (`lb://`)**, **how it centralizes JWT + RBAC using `auth-service`'s shared secret**, **how Rate Limiting protects APIs step-by-step**, and **the exact files and simple code flow**.

---

## 1. Why Do We Need an API Gateway? (The "Front Door" Problem)

Look at our 6 backend microservices right now:

| Service | Running Port | Responsibility |
| :--- | :--- | :--- |
| **`auth-service`** | `8081` | Registration, Login, JWT Issuance |
| **`employer-service`** | `8082` | Company Profiles |
| **`jobseeker-service`** | `8083` | Candidate Profiles & Skills |
| **`job-service`** | `8084` | Job Postings & Search |
| **`application-service`** | `8085` | Job Applications & Shortlisting |
| **`messaging-service`** | `8087` | Employer-Candidate Chat |

### Life WITHOUT an API Gateway (Chaos for Frontend & Security)
1. **6 Different Ports Exposed:** Your React/Angular frontend has to hardcode 6 URLs (`localhost:8081`, `localhost:8082`, `localhost:8083`, `localhost:8084`, `localhost:8085`, `localhost:8087`). If `job-service` moves to another machine or scales onto `8094`, the frontend breaks!
2. **Duplicated Security Everywhere:** Right now, `employer-service`, `jobseeker-service`, `job-service`, `application-service`, and `messaging-service` have **no Spring Security or JWT verification** inside them! Without a Gateway, we would have to copy-paste `JwtUtil` + `JwtAuthenticationFilter` + `SecurityConfig` into all 5 microservices!
3. **Cross-Cutting Mess:** Every microservice would need its own CORS headers, logging filters, and rate limiting.

### Life WITH an API Gateway (Port `8080` — Office Building Receptionist)
Think of **`api-gateway` (Port 8080)** as the **Front Reception & Security Desk** of an office building:
* Every outside visitor (React UI, Mobile App, Bruno, Postman) **ONLY ever enters through ONE door: `http://localhost:8080`**.
* **Single Entry Point:** Clients hit `http://localhost:8080/api/jobs` or `http://localhost:8080/api/applications`—never needing to know ports `8081`–`8087`.
* **Security Checkpoint at the Door:** The Receptionist checks your **Bearer JWT Badge** and **Role (`EMPLOYER` vs `JOB_SEEKER`)** *before* letting you walk down the hallway to `job-service` or `application-service`!
* **Centralized Logging & CORS:** One single place logs all traffic latencies and handles browser CORS headers.

---

## 2. Gateway Stack Choice: Spring Cloud Gateway Server MVC (Tomcat) vs. WebFlux (`Netty`)

Spring Cloud `2023.0.3` (Gateway `4.1.5`) actually offers **two** Gateway starters:
1. `spring-cloud-starter-gateway` (**WebFlux / Netty** — reactive async event loop)
2. **`spring-cloud-starter-gateway-mvc`** (**Spring Cloud Gateway Server MVC** — standard **Apache Tomcat** Servlet stack!)

We specifically choose **`spring-cloud-starter-gateway-mvc`** so `api-gateway` stays **100% consistent** with the syntax and Servlet model of Services `8081`–`8087`:

| Feature | Classic Gateway (`WebFlux / Netty`) | **`api-gateway` (`Gateway Server MVC` — Our Choice!)** |
| :--- | :--- | :--- |
| **Spring Starter** | `spring-cloud-starter-gateway` (Reactive) | **`spring-cloud-starter-gateway-mvc`** (**Tomcat Servlet MVC**) |
| **Embedded Server** | Project Reactor Netty | **Apache Tomcat** (Exact same server as `auth-service`, `job-service`, etc.!) |
| **Request Model** | Asynchronous reactive streams (`Mono<Void>`) | Standard Thread-per-Request / Virtual-Thread friendly **Servlet MVC** (`WebMvc.fn`) |
| **Middleware Interface** | `GlobalFilter` (`ServerWebExchange`) | **`OncePerRequestFilter`** (**Exact same pattern as `auth-service`!**) |
| **HTTP Request / Response** | `ServerHttpRequest` / `ServerHttpResponse` | **`HttpServletRequest` / `HttpServletResponse`** (Familiar Java Servlet API!) |
| **Error JSON Output** | Reactive `DataBuffer` manual byte writing | Standard **`HttpServletResponse` + Jackson `ObjectMapper`** |
| **YAML Route Config Key** | `spring.cloud.gateway.routes` | **`spring.cloud.gateway.mvc.routes`** |

> [!TIP]
> **Why This Makes Learning & Debugging 10x Easier:**
> Because we use **`spring-cloud-starter-gateway-mvc`**, our JWT filter in `api-gateway` extends **`OncePerRequestFilter`** and uses `HttpServletRequest` / `HttpServletResponse`—**almost line-for-line identical** to `JwtAuthenticationFilter` that you just learned in `auth-service` (`8081`)! Just avoid adding the reactive `spring-cloud-starter-gateway` artifact alongside `gateway-mvc`, because mixing Netty and Servlet MVC in the same gateway app creates conflicting runtime expectations.

---

## 3. Dynamic Eureka Service Routing (`lb://service-name`)

### What Changes in Eureka (`eureka-server` - Port 8761)?
Previously, Eureka acted as a directory for OpenFeign calls between services (`job-service` $\rightarrow$ `employer-service`).
Now with `api-gateway` registered on Eureka:
1. All 7 microservices register on `http://localhost:8761`:
   `AUTH-SERVICE`, `EMPLOYER-SERVICE`, `JOBSEEKER-SERVICE`, `JOB-SERVICE`, `APPLICATION-SERVICE`, `MESSAGING-SERVICE`, and **`API-GATEWAY`**.
2. `api-gateway` downloads and caches Eureka's live phonebook locally every 30 seconds.
3. Inside `api-gateway/src/main/resources/application.yml`, we configure **Dynamic Load-Balanced Routes** under `spring.cloud.gateway.mvc.routes` using **`lb://`** (Load Balancer URI):

```yaml
spring:
  cloud:
    gateway:
      mvc:
        routes:
          - id: auth-service
            uri: lb://auth-service
            predicates:
              - Path=/api/auth/**

          - id: job-service
            uri: lb://job-service
            predicates:
              - Path=/api/jobs/**
```

### How `lb://job-service` Works Step-by-Step
1. User sends `GET http://localhost:8080/api/jobs/search?skill=Java`.
2. **Predicate Match:** Gateway inspects the URL path `/api/jobs/search` $\rightarrow$ matches `Path=/api/jobs/**` $\rightarrow$ selects route `job-service`.
3. **Eureka + LoadBalancer Resolution (`lb://`):** Gateway asks Spring Cloud LoadBalancer *"Where is `job-service` running?"*
   * LoadBalancer looks up `JOB-SERVICE` in its Eureka registry cache.
   * If 1 instance runs on `192.168.1.5:8084`, it forwards there.
   * If you launch a **2nd instance** of `job-service` on port `8094` during peak traffic, `lb://` **automatically round-robin load balances** (`8084` $\rightarrow$ `8094` $\rightarrow$ `8084`) with **zero code changes**!

---

## 4. Major Architectural Change: Centralized JWT & Edge RBAC Enforcement

### Before Step 7 vs. After Step 7
* **Before Step 7:** Only `auth-service` (`8081`) checked JWT tokens. Ports `8082`–`8087` had no token validation.
* **After Step 7 (Edge Security / Gateway Offloading Pattern):**
  `api-gateway` (`8080`) sits in front of **all 6 services** and shares the **exact same `jwt.secret`** configured in `auth-service` (`"JSSMicroservicesJWTSecretKey2026AuthServiceSecure"`).

```mermaid
sequenceDiagram
    autonumber
    actor User as Candidate / Employer
    participant GW as API Gateway (Port 8080)
    participant Eureka as Eureka Registry (8761)
    participant Auth as Auth Service (8081)
    participant Job as Job Service (8084)

    Note over User,Auth: Step A: Login (Public Route - No JWT check)
    User->>GW: POST /api/auth/login (capgemini_hr / Pass@123)
    GW->>Eureka: Resolve lb://auth-service
    GW->>Auth: Forward POST /api/auth/login
    Auth-->>User: 200 OK { token: "eyJhbGci...", role: "EMPLOYER" }

    Note over User,Job: Step B: Protected Action with Role Enforcement
    User->>GW: POST /api/jobs (Header Authorization Bearer eyJhbGci...)
    GW->>GW: 1. RouteValidator sees POST /api/jobs is PROTECTED
    GW->>GW: 2. JwtUtil validates HS256 signature & expiry using shared jwt.secret
    GW->>GW: 3. Extracts role = "EMPLOYER", checks rule: POST /api/jobs allows EMPLOYER -> PASS!
    GW->>GW: 4. Attaches headers X-Auth-User-Id & X-Auth-Role
    GW->>Eureka: Resolve lb://job-service
    GW->>Job: Forward POST /api/jobs
    Job-->>User: 201 Created!

    Note over User,Job: Step C: Role Violation Blocked at Gate!
    User->>GW: POST /api/jobs (with JOB_SEEKER Bearer token!)
    GW->>GW: Role is JOB_SEEKER, rule requires EMPLOYER -> BLOCKED!
    GW-->>User: 403 Forbidden (Job Service is never even touched!)
```

### Key Significance of Centralized Gateway Auth
1. **Zero Code Changes Needed in `employer`, `jobseeker`, `job`, `application`, `messaging`!**
   You do NOT have to add Spring Security or JWT code to 5 already-completed microservices! All existing OpenFeign calls between `job-service` $\rightarrow$ `employer-service` (`8082`) and `application-service` $\rightarrow$ `job-service` (`8084`) also keep working uninterrupted internally!
2. **In-Memory Verification (Zero Network Hops):**
   Because `api-gateway` holds the same `jwt.secret`, it validates tokens locally in microseconds using JJWT—no extra HTTP round-trip to `auth-service:8081` on every call!
3. **Trusted Context Propagation Headers:**
   Once Gateway validates the JWT, it forwards non-tamperable headers (`X-Auth-User-Id`, `X-Auth-Username`, `X-Auth-Role`) downstream so services can read *who* is calling whenever needed.
4. **Important Production Firewall Note:**
   On your laptop during testing, calling `8084` directly bypasses `8080`. In real cloud deployments (AWS VPC / Docker network / Kubernetes), ports `8081`–`8087` are placed on a **private internal subnet** unreachable from the internet—forcing 100% of external client traffic through `api-gateway:8080`!

---

## 5. Proposed RBAC Matrix Across All 6 Microservices

Here is how `api-gateway` classifies routes into **Public (`permitAll`)**, **`EMPLOYER` Only**, **`JOB_SEEKER` Only**, or **Any Authenticated User**:

| Route Pattern + HTTP Method | Required Access | Who Can Call? | Example Scenario |
| :--- | :--- | :--- | :--- |
| `/api/auth/register`, `/api/auth/login`, `/api/auth/validate` | **Public** | Anyone | New users signing up / logging in |
| `GET /api/jobs`, `GET /api/jobs/{id}`, `GET /api/jobs/search` | **Public** | Anyone | Visitors browsing open jobs before signing up |
| `GET /api/employers/**` | **Public** *(or Authenticated)* | Anyone | Candidates viewing company profiles |
| `POST /api/employers`, `PUT /api/employers/{id}`, `DELETE /api/employers/{id}` | **`EMPLOYER`** | Logged-in Employer | Company creates/edits its employer profile |
| `POST /api/jobs`, `PUT /api/jobs/{id}`, `DELETE /api/jobs/{id}`, `GET /api/jobs/employer/**` | **`EMPLOYER`** | Logged-in Employer | Company publishes, updates, or deactivates a job |
| `GET /api/applications/job/**`, `PATCH /api/applications/{id}/status` | **`EMPLOYER`** | Logged-in Employer | Recruiter views job applicants & shortlists/rejects |
| `POST /api/jobseekers`, `PUT /api/jobseekers/{id}`, `DELETE /api/jobseekers/{id}` | **`JOB_SEEKER`** | Logged-in Candidate | Candidate creates/edits resume profile |
| `GET /api/jobseekers/**` | **`EMPLOYER`** *(or Authenticated)* | Employer / Candidate | Recruiters searching candidates by skills |
| `POST /api/applications`, `DELETE /api/applications/{id}`, `GET /api/applications/jobseeker/**` | **`JOB_SEEKER`** | Logged-in Candidate | Candidate applies, tracks applications, or withdraws |
| `GET /api/auth/me`, `GET /api/applications/{id}`, `/api/messages/**` | **Any Authenticated User** | `EMPLOYER` or `JOB_SEEKER` | Viewing own auth profile, checking application, or chatting |

*(Wait: Notice `POST /api/employers` and `POST /api/jobseekers`—we will discuss cleanly in Gate 1 whether a user registers on `/api/auth/register` first to get a JWT and THEN creates their profile with that `EMPLOYER`/`JOB_SEEKER` token!)*

---

## 6. Keeping Gateway Code Simple: Exact Package & File Layout

To keep `api-gateway` crystal-clear and easy to trace without over-engineering, it needs only **clean Java Servlet classes + `application.yml`**:

```text
jss-capstone/api-gateway/
├── pom.xml                                  <-- Gateway MVC + LoadBalancer + Eureka Client + JJWT 0.12.6 + Lombok
└── src/main/
    ├── java/com/jss/gateway/
    │   ├── ApiGatewayApplication.java       <-- @SpringBootApplication
    │   ├── config/
    │   │   ├── RouteValidator.java          <-- Simple rules class: isPublicRoute(path, method) & hasRolePermission(path, method, role)
    │   │   └── CorsConfig.java              <-- Allows React/Angular frontend origins cleanly via Gateway
    │   ├── filter/
    │   │   ├── RateLimitFilter.java         <-- Token Bucket OncePerRequestFilter: blocks DDoS / brute-force with 429
    │   │   ├── JwtAuthenticationFilter.java <-- Simple OncePerRequestFilter (same pattern as auth-service!): checks public vs JWT vs RBAC!
    │   │   └── LoggingFilter.java           <-- OncePerRequestFilter: logs HTTP Method, Path, Status & response time in ms
    │   └── util/
    │       └── JwtUtil.java                 <-- Validates JWT using shared jwt.secret & extracts userId/username/role
    └── resources/
        └── application.yml                  <-- Clean spring.cloud.gateway.mvc.routes YAML defining lb:// routes!
```

### Why Use `OncePerRequestFilter` Instead of Complex Security Boilerplate?
In Gateway Server MVC, because everything runs on standard Apache Tomcat (`WebMvc.fn`), you already know the exact filter pattern from `auth-service` (`8081`): **`OncePerRequestFilter`**!

Instead of fighting complex security adapter chains, writing **`JwtAuthenticationFilter extends OncePerRequestFilter`** + **`RouteValidator`** reads **from top to bottom in 5 sequential steps**:

```java
// Simplified conceptual flow of our Gateway Middleware (Tomcat OncePerRequestFilter):
@Override
protected void doFilterInternal(HttpServletRequest request,
                                HttpServletResponse response,
                                FilterChain filterChain) throws ServletException, IOException {
    String path = request.getRequestURI();
    String method = request.getMethod();

    // 1. Public route? Let it pass straight to the microservice!
    if (routeValidator.isPublic(path, method)) {
        filterChain.doFilter(request, response);
        return;
    }

    // 2. Protected route -> Verify Authorization: Bearer <token> header exists!
    String authHeader = request.getHeader(HttpHeaders.AUTHORIZATION);
    if (authHeader == null || !authHeader.startsWith("Bearer ")) {
        writeJsonError(response, HttpStatus.UNAUTHORIZED, "Missing or invalid Authorization Bearer header");
        return;
    }

    // 3. Validate JWT signature & expiry using shared jwt.secret
    String token = authHeader.substring(7).trim();
    if (!jwtUtil.isTokenValid(token)) {
        writeJsonError(response, HttpStatus.UNAUTHORIZED, "Invalid or expired JWT token");
        return;
    }

    // 4. Extract role & check RBAC permission!
    String role = jwtUtil.extractRole(token);
    if (!routeValidator.isAuthorized(path, method, role)) {
        writeJsonError(response, HttpStatus.FORBIDDEN, "Access Denied: Role '" + role + "' cannot access this resource");
        return;
    }

    // 5. Wrap request with trusted identity headers (Servlet headers are read-only, so HttpServletRequestWrapper adds X-Auth-*)
    HttpServletRequest wrappedRequest = addIdentityHeaders(request,
            String.valueOf(jwtUtil.extractUserId(token)),
            jwtUtil.extractUsername(token),
            role);

    filterChain.doFilter(wrappedRequest, response);
}
```
Look how familiar and readable that is—**identical Servlet `OncePerRequestFilter` syntax to `auth-service`**, zero reactive learning curve, returns our **exact 5-field `ErrorResponse` JSON** (`401` / `403`), and enforces RBAC cleanly!

---

## 7. Cross-Cutting Gateway Responsibilities (Logging, CORS, Rate Limiting)

1. **Centralized Request Logging (`LoggingFilter.java`):**
   Every request passing through `8080` logs one clean line:
   `[GATEWAY] POST /api/jobs | Status: 201 | Time: 42 ms`
   Great for debugging which service responded and measuring latency!
2. **Centralized CORS (`CorsConfig.java` / `application.yml`):**
   Allows frontend apps (e.g., `http://localhost:3000`, `http://localhost:5173`, `http://localhost:4200`) in one place rather than adding `@CrossOrigin` across 6 controllers.
3. **Rate Limiting (`RateLimitFilter.java` — Token Bucket Algorithm):**
   Protects login & search APIs from DDoS or brute-force password guessing by blocking callers who exceed a burst limit with **`HTTP 429 Too Many Requests`**. In Gateway Server MVC, we can implement this cleanly in ~35 lines using an in-memory `ConcurrentHashMap<String, TokenBucket>` inside a `OncePerRequestFilter` (or swap the store to **Redis** when scaling multiple Gateway replicas in production—see **Q8 below** for the full step-by-step deep-dive!).

---

## 8. Five Real-World Scenarios Through Port `8080`

1. **Scenario A — Public Job Browsing (No Token):**
   `GET http://localhost:8080/api/jobs/search?skill=Spring`
   $\rightarrow$ `RouteValidator.isPublic()` returns `true` $\rightarrow$ skips JWT check $\rightarrow$ Eureka routes `lb://job-service` (`8084`) $\rightarrow$ `200 OK`.
2. **Scenario B — Register & Get JWT:**
   `POST http://localhost:8080/api/auth/register` (`role: EMPLOYER`)
   $\rightarrow$ Public route $\rightarrow$ Eureka routes `lb://auth-service` (`8081`) $\rightarrow$ returns `201 Created` + JWT!
3. **Scenario C — Employer Publishes Job (Authorized):**
   `POST http://localhost:8080/api/jobs` + `Authorization: Bearer <EMPLOYER_JWT>`
   $\rightarrow$ Gateway validates JWT signature $\rightarrow$ extracts `role = EMPLOYER` $\rightarrow$ checks `POST /api/jobs` allows `EMPLOYER` $\rightarrow$ attaches `X-Auth-Role: EMPLOYER` $\rightarrow$ routes `lb://job-service` (`8084`) $\rightarrow$ `job-service` calls `employer-service` (`8082`) via OpenFeign $\rightarrow$ `201 Created`!
4. **Scenario D — Job Seeker Tries to Post a Job (`403 Forbidden`):**
   `POST http://localhost:8080/api/jobs` + `Authorization: Bearer <JOB_SEEKER_JWT>`
   $\rightarrow$ Gateway verifies JWT is genuine $\rightarrow$ sees `role = JOB_SEEKER` $\rightarrow$ `RouteValidator.isAuthorized` returns `false` $\rightarrow$ **Gateway blocks at Port 8080** with `403 Forbidden` JSON! `job-service` is never touched!
5. **Scenario E — Unauthenticated Application Attempt (`401 Unauthorized`):**
   `POST http://localhost:8080/api/applications` (no header or expired token)
   $\rightarrow$ Gateway detects missing/bad Bearer token $\rightarrow$ returns `401 Unauthorized` 5-field `ErrorResponse` JSON!

---

## 9. Q&A & Deep-Dives

### Q1: Why can all other services (`8082`–`8087`) still be accessed without login right now?
* **YES — Until `api-gateway` (Step 7) Is Built, Services `8082`–`8087` Are Open Directly!**
1. **`auth-service` (`8081`) is the Passport Office:** Right now, Step 6 only built the service that registers accounts and prints signed JWT passports (and guards `/api/auth/me`). It has **not** been wired into `job-service`, `employer-service`, `jobseeker-service`, `application-service`, or `messaging-service`.
2. **`api-gateway` (`8080`) is the Airport Security Gate:** Once Step 7 is built, every frontend/Postman/Bruno call enters through **Port `8080`**. At Port `8080`, `JwtAuthenticationFilter` checks the JWT passport and Role (`EMPLOYER` vs `JOB_SEEKER`) **before** forwarding any request to `8082`–`8087`.
3. **Production Firewall Note:** In real cloud deployments (AWS VPC, Docker Compose, Kubernetes), ports `8081`–`8087` are blocked by an internal firewall—only Port `8080` is reachable from the outside world!

---

### Q2: Does `api-gateway` validate JWTs locally or call `auth-service/api/auth/validate`?
* **`api-gateway` creates its OWN local `JwtUtil` class** sharing the exact same `jwt.secret` as `auth-service`!
* **Why NOT call `auth-service/api/auth/validate` over HTTP on every request?**
  1. **Zero Extra Network Latency:** Gateway checks the HS256 signature mathematically inside its own RAM in ~0.1 ms—no extra HTTP round-trip to `auth-service` for every API call.
  2. **High Availability:** Even if `auth-service` temporarily restarts, already logged-in users with valid JWTs can continue browsing jobs and submitting applications uninterrupted through Gateway!

---

### Q3: What happens to OpenFeign internal service calls if we added Spring Security JWT inside all microservices?
* **They would immediately break with `401 Unauthorized` unless extra token-relay code were added everywhere!**
* Why? When `application-service` uses OpenFeign to call `jobseeker-service` (`GET /api/jobseekers/{id}`) or `job-service` (`GET /api/jobs/{id}`), OpenFeign by default creates a fresh outgoing HTTP request **without** copying the incoming user's `Authorization: Bearer <token>` header!
* Keeping JWT + RBAC enforcement centrally at `api-gateway` (`8080`) avoids duplicating `SecurityConfig`/`JwtUtil` across 5 services AND keeps all internal OpenFeign calls working seamlessly.

---

### Q4: Should Gateway URLs include the Eureka service name (e.g. `localhost:8080/employer-service/...`) or just `localhost:8080/api/employers`?
* **Clients call clean REST URLs like `http://localhost:8080/api/employers`—the Eureka name (`lb://employer-service`) stays hidden inside `application.yml`!**
* How it maps behind the scenes:
  1. Client sends: `GET http://localhost:8080/api/employers/1`
  2. Gateway matches Predicate: `Path=/api/employers/**` $\rightarrow$ selects route `employer-service`.
  3. Gateway reads Route `uri: lb://employer-service` $\rightarrow$ asks Eureka (`8761`) for `EMPLOYER-SERVICE`'s live IP & port (`192.168.1.5:8082`).
  4. Gateway internally forwards the request to **`http://192.168.1.5:8082/api/employers/1`**!
* *(Note: Spring Cloud Gateway's `discovery.locator.enabled=true` option CAN expose `/EMPLOYER-SERVICE/api/employers`, but real production APIs hide internal microservice names and expose clean `/api/...` paths mapped to `lb://service-name`!)*

---

### Q5: Real-World Analogy, Concrete Frontend Code Example & Cons of NOT Using an API Gateway

#### 1. The Real-World Analogy (6 Separate Street Shacks vs. 1 Hospital Reception)
* **Without API Gateway:** Imagine Registration is in Building A (Street `8081`), X-Ray is in Building B (`8084`), Blood Lab is in Building C (`8085`), and Billing is in Building D (`8087`).
  * Every time a patient walks into a building, a separate guard stops them, re-verifies their ID, writes in a separate register, and enforces separate rules.
  * If X-Ray shifts temporarily to Street `8094` during high traffic, patients walking to `8084` hit a locked door (`Connection Refused`).
* **With API Gateway (`8080`):** One grand **Main Reception Desk (`http://localhost:8080`)**.
  * You verify your ID card **once** at Reception. Reception checks if you're a Doctor (`EMPLOYER`) or Patient (`JOB_SEEKER`), logs your visit centrally, and directs you silently down the inside hallway to the right room—even if X-Ray scales to 3 rooms (`8084`, `8094`, `8095`) behind the scenes!

#### 2. Concrete Code Comparison (React / Frontend Calling Our APIs)

* **WITHOUT Gateway (Frontend Juggling 6 Ports):**
  ```javascript
  // Messy, fragile, and breaks if any port/IP changes or scales!
  await axios.post("http://localhost:8081/api/auth/login", loginData);
  await axios.get("http://localhost:8084/api/jobs/search?skill=Java");
  await axios.post("http://localhost:8085/api/applications", appData);
  await axios.post("http://localhost:8087/api/messages", msgData);
  ```

* **WITH Gateway (Clean Single Base URL):**
  ```javascript
  const api = axios.create({ baseURL: "http://localhost:8080" });

  await api.post("/api/auth/login", loginData);
  await api.get("/api/jobs/search?skill=Java");
  await api.post("/api/applications", appData);
  await api.post("/api/messages", msgData);
  ```

#### 3. Exact Cons If You Do NOT Use an API Gateway
1. **6x CORS Nightmares:** Browsers block React (`localhost:3000`) from calling `8081`–`8087` unless you configure CORS in ALL 6 Spring Boot projects.
2. **Duplicated Security or Exposed Services:** Either `8082`–`8087` stay unauthenticated, or you copy-paste JWT filters into 6 services and break internal OpenFeign calls.
3. **Zero Client Load Balancing:** If you spin up a 2nd `job-service` on `8094`, frontend calls hardcoded to `8084` never benefit from it.
4. **Larger Attack Surface:** Exposing 6 open ports gives hackers/DDoS 6 doors to attack instead of 1 hardened gate.
5. **Scattered Debugging:** Tracing a user's failed flow requires checking 6 separate console logs instead of 1 central Gateway request log.

#### 4. The Honest Trade-Off (Con of Using a Gateway)
* Adds ~1–2 ms network hop per call and becomes a **Single Point of Failure (SPOF)** if only 1 Gateway instance runs—which is why production clouds run **2+ Gateway replicas** behind a Cloud Load Balancer!

---

### Q6: If we already have Eureka as the "Phonebook," why can't the frontend load-balance without an API Gateway?
* **Because Browsers / React / Mobile Apps CANNOT read Eureka's Phonebook!**
* **Two completely different callers:**
  1. **Backend-to-Backend (Java OpenFeign + `api-gateway`):** Have `spring-cloud-starter-netflix-eureka-client` + `Spring Cloud LoadBalancer` installed inside Java, so they CAN look up `"job-service"` in Eureka (`[8084, 8094, 8095]`) and round-robin balance automatically.
  2. **Frontend / Browser / Mobile App (Chrome, React, iOS, Postman):** Only understand plain `http://` URLs! If React runs `axios.get("lb://job-service/api/jobs")` or `http://job-service/api/jobs`, Chrome immediately fails (`ERR_NAME_NOT_RESOLVED`).
* **The Bridge:** `api-gateway` (`8080`) **IS** a Java Eureka Client! React calls one fixed plain HTTP address (`http://localhost:8080/api/jobs`), and the Gateway looks up Eureka (`lb://job-service`) behind the scenes to load-balance across every active instance (`8084`, `8094`, `8095`).

---

### Q7: If Instance 1 (`8084`) is at 70% load and Instance 2 (`8094`) is at 0% load, does Eureka route traffic to `8094` automatically?
* **Direct Call from Bruno / Swagger (`http://localhost:8084` without Gateway):**
  * **NO!** Eureka is strictly a passive directory—it never intercepts HTTP traffic! If you hammer `http://localhost:8084` directly from Swagger or Bruno, **100% of requests go ONLY to `8084`**, while `8094` stays at 0% load!
* **Calls via OpenFeign (Service-to-Service) or `api-gateway` (`lb://`):**
  * Eureka itself only tracks **`UP` vs `DOWN`** (30-second heartbeats)—it **does not measure CPU % (`70%` vs `0%`)**.
  * **Spring Cloud LoadBalancer's default algorithm is `RoundRobinLoadBalancer`**, meaning it alternates blindly (`8084` $\rightarrow$ `8094` $\rightarrow$ `8084` $\rightarrow$ `8094`), sending 50% to each—even if `8084` is already at 70% CPU!
  * Only if `8084` crashes/misses heartbeats (`DOWN`) does Eureka drop `8084` and send 100% to `8094`. *(Routing based on active load/connections requires specialized **Least-Connections** / **Adaptive** balancers like NGINX, Envoy, or Kubernetes Service Mesh).*

### Q8: How Does Rate Limiting Actually Work Internally? (Algorithm, IP Tracking, Code Complexity & Real Example)

Students often think Rate Limiting requires a massive infrastructure setup—in reality, the **core idea is just 3 small building blocks**:

#### 1. How It Identifies "Who" Is Calling (No Login Required!)
Every HTTP request arriving at Tomcat on port `8080` carries network connection metadata in **`HttpServletRequest`**:
1. **Extract Client Identifier (`resolveClientKey(request)`):**
   * First check the `X-Forwarded-For` header (when behind AWS ALB / NGINX in production, the proxy writes the real browser IP there).
   * Otherwise read **`request.getRemoteAddr()`** directly from the TCP socket (e.g., `103.5.1.2` on the internet, or `127.0.0.1` on localhost).
   * Why IP instead of JWT? Attackers hammering `POST /api/auth/login` or scraping public `GET /api/jobs` do **not** have a JWT yet! *(Optional enhancement on authenticated routes: once JWT passes, you can key by `"USER:" + userId` so 50 coworkers sharing one office Wi-Fi IP each get their own quota!)*
2. **Pair Key + Route Tier:**
   * Example: `"LOGIN:" + clientIp` (strict limit, e.g., **5 burst / ~5 per minute**) vs `"API:" + clientIp` (generous limit, e.g., **20 burst / 10 per second**).

#### 2. How It Tracks & Refills Requests (Token Bucket Algorithm)
Think of a physical bucket assigned per `clientKey` inside `api-gateway`:
* **Capacity (`burstCapacity`):** Max tokens the bucket can ever hold (say **5 tokens** for `/api/auth/login`).
* **Refill Rate (`refillPerSecond`):** Steady drip refilling empty space over time (say **1 token every 10 seconds**).
* **Every HTTP Request Costs 1 Token:**
  1. Look up `clientKey`'s bucket.
  2. Calculate elapsed time since `lastRefillTime`, top up tokens (capped at `burstCapacity`).
  3. If `tokens >= 1`: subtract `1` token $\rightarrow$ let the request continue to `JwtAuthenticationFilter` / downstream microservice!
  4. If `tokens == 0`: **BLOCK immediately at port `8080`** $\rightarrow$ return **`HTTP 429 Too Many Requests`** + `Retry-After` header. **`auth-service` (`8081`) and `auth_db` MySQL are never even woken up!**

#### 3. Where Do the Counters Live & How Complex Is the Code?
* **Single-Gateway Setup (Local Capstone / Pure Java — ~35 Lines!):**
  * Everything lives inside **one Servlet `OncePerRequestFilter`** (`RateLimitFilter.java`) that runs **before** `JwtAuthenticationFilter`.
  * Counters are stored in a thread-safe Java **`ConcurrentHashMap<String, TokenBucket>`** in `api-gateway`'s RAM—**zero external database or Redis installation needed** and **nanosecond lookup speed**!
  * *(Production memory note: idle buckets are periodically evicted or capped using a tiny TTL cache like Caffeine so millions of one-time IPs don't fill RAM forever).*
* **Multi-Gateway Cloud Setup (Why Production Uses Redis):**
  * If you scale `api-gateway` itself into **3 copies** (`8080`, `8090`, `8100`), 3 separate Java `ConcurrentHashMap`s wouldn't share counts (`Bot` could get 5 attempts on each copy = 15!).
  * In that multi-replica cloud setup, Gateway instances communicate with **one shared Redis server** (ultra-fast in-memory store), keeping the *exact same* Token Bucket math—only swapping local `Map` lookup for an atomic Redis check (e.g., via Bucket4j-Redis or a Redis Lua script).

```java
// Simplified Token Bucket Filter inside Gateway Server MVC (~25 lines conceptual):
private final Map<String, TokenBucket> buckets = new ConcurrentHashMap<>();

@Override
protected void doFilterInternal(HttpServletRequest request,
                                HttpServletResponse response,
                                FilterChain chain) throws ServletException, IOException {
    String clientIp = extractClientIp(request); // X-Forwarded-For or request.getRemoteAddr()
    String bucketKey = request.getRequestURI().startsWith("/api/auth/login")
            ? "LOGIN:" + clientIp
            : "API:" + clientIp;

    TokenBucket bucket = buckets.computeIfAbsent(bucketKey, k -> createBucketFor(bucketKey));

    if (!bucket.tryConsumeOne()) {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value()); // 429
        response.setHeader("Retry-After", "10");
        writeJsonError(response, 429, "Rate limit exceeded. Too many requests—please retry shortly.");
        return;
    }

    chain.doFilter(request, response);
}
```

#### 4. Concrete Real-World Walkthrough (Browser User vs. Brute-Force Bot)
Suppose `/api/auth/login` allows **`capacity = 5`**, **`refill = 1 token / 10 sec`**:

| Time | Who Sends Request? | `bucketKey` | Tokens Before $\rightarrow$ After | Gateway Action & Response | Downstream `auth-service` (`8081`) Hit? |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `00:00.0` | **Attacker Bot** (`45.12.9.8`) tries `admin / 1234` | `LOGIN:45.12.9.8` | `5` $\rightarrow$ **`4`** | Forwarded $\rightarrow$ `401 Invalid credentials` | Yes (1st check) |
| `00:00.1` | **Attacker Bot** (`45.12.9.8`) tries `admin / pass` | `LOGIN:45.12.9.8` | `4` $\rightarrow$ **`3`** | Forwarded $\rightarrow$ `401 Invalid credentials` | Yes |
| `00:00.2` | **Normal User Alice** (`103.5.1.2`) logs in via React UI | `LOGIN:103.5.1.2` | `5` $\rightarrow$ **`4`** *(Separate bucket!)* | Forwarded $\rightarrow$ **`200 OK` + JWT!** | **Zero impact on Alice!** |
| `00:00.3` | **Attacker Bot** tries 3 more passwords rapidly | `LOGIN:45.12.9.8` | `3` $\rightarrow$ `2` $\rightarrow$ `1` $\rightarrow$ **`0`** | Forwarded (`401`) — Bucket now EMPTY! | Yes (exhausted) |
| `00:00.4` | **Attacker Bot** sends Request #6 (`00:00.4`s) | `LOGIN:45.12.9.8` | **`0`** *(Refill needs 10s!)* | **BLOCKED AT GATE! `429 Too Many Requests`** (`Retry-After: 10`) | **NO! Protected!** |
| `00:00.5`..`00:09.9` | **Attacker Bot** fires 500 more automated requests | `LOGIN:45.12.9.8` | **`0`** | **All 500 instantly rejected with `429`** at `8080`! | **MySQL & BCrypt stay 100% idle!** |

Notice two huge wins:
1. **Alice (`103.5.1.2`) is completely unaffected** by the attacker (`45.12.9.8`) because buckets are isolated per `clientKey`!
2. **CPU-heavy BCrypt password hashing + MySQL queries on `auth-service` never run** once the bot hits `0` tokens—the attacker only bounces off `api-gateway`'s fast RAM check!

---

## Next Step
Take your time reading through this updated **Spring Cloud Gateway Server MVC** theory guide! Once everything here—Gateway Server MVC (`OncePerRequestFilter`), `lb://` Eureka routing, centralized JWT + RBAC, and Token Bucket Rate Limiting—feels clear, say **"ready for Gate 1 guide"** so we can create **`STEP_7_API_GATEWAY_GUIDE.md`** to lock down exact routes, RBAC rules, rate limit numbers, CORS, and error contracts before generating any code!
