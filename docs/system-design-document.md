# Watway — Smart EV Charging Network
## System Design Document | COMP301 Software Architecture | Fall 2026

**Team:** Can, Ece Alankaya and Sude. **Integration branch:** `integration/watway`.
**Scope:** a university software architecture project, not a commercial charging or payment system.

## 1. Problem and requirements

EV drivers need a single interface to discover charging points, reserve a time interval without conflicting bookings, start and stop simulated charging, and review and pay the resulting bill. Separate services must collaborate while protecting each user's data and tolerating temporary dependency outages. The project demonstrates independently owned data, synchronous REST, asynchronous messaging, authentication, testability and repeatable deployment.

| Requirement | Implemented design |
|---|---|
| Account access | Register, sign in, obtain a signed JWT, retrieve current user |
| Station discovery | List three seeded stations; filter by location, connector and technical availability; inspect individual charging points |
| Reservation | Check actual slot availability, create without overlapping bookings, cancel, expire and view own history |
| Charging | Validate an owned reservation, start inside its time window, stop and calculate simulated energy, view session history |
| Billing | Receive a completion event, calculate one bill per session, provide billing history and simulated payment |
| Reliability | Idempotent mutations, durable pending work, ownership checks, retryable integration and event deduplication |
| Operations | Docker Compose, Flyway, health endpoints, JUnit/Mockito, PostgreSQL integration tests, frontend tests and GitHub Actions |

## 2. Component architecture

The React SPA is the only user-facing client. All public business requests pass through the API Gateway. Four business microservices run as independent Spring Boot applications with an additional Gateway/Auth application.

```mermaid
flowchart LR
    U["EV driver"] --> F["React / Vite SPA"]
    F -->|"REST / JWT"| G["API Gateway + Auth :8080"]
    G -->|"REST"| S["Station :8081"]
    G -->|"REST / JWT"| R["Reservation :8082"]
    G -->|"REST / JWT"| C["Charging :8083"]
    G -->|"REST / JWT"| B["Billing :8084"]
    R -->|"Internal REST / service key"| S
    C -->|"Internal REST / service key; JWT for validate/start"| R
    C -->|"Completion event via outbox"| Q["RabbitMQ"]
    Q -->|"Asynchronous delivery"| B
    G --- GD[("Auth DB")]
    S --- SD[("Station DB")]
    R --- RD[("Reservation DB")]
    C --- CD[("Charging DB")]
    B --- BD[("Billing DB")]
```

In the verified local deployment, Docker Compose creates the five applications, five PostgreSQL instances and RabbitMQ (11 containers). The frontend runs via local Node/Vite at port 5173. Application host ports are bound to loopback. Databases and broker are on the Compose network. This is an isolated local integration environment, not a public production service.

## 3. Responsibilities and boundaries

| Component | Responsibility | Source | Primary team scope |
|---|---|---|---|
| API Gateway/Auth | User registration/login, password hashing, token issuance, public routing, blocking internal paths | `api-gateway/` | Can |
| Station | Station catalogue, coordinates, connector/power/status/tariff data and filter validation | `station-service/` | Can |
| Reservation | UTC time windows, technical checks, overlap prevention, ownership, expiration and session association | `reservation-service/` | Ece |
| Charging | Session lifecycle, energy simulation, reservation coordination, recovery and transactional outbox | `charging-service/` | Sude |
| Billing | Event consumption and deduplication, precise bill calculation, simulated payment and billing history | `billing-service/` | Sude |
| React frontend | Auth, overview, station/reservation/charging/billing screens, routing and API transport | `frontend/` | Shared; Ece integrated common frontend |
| Integration/test/deployment | Compose, full workflow, cross-service testing, CI, documentation and demonstration | Root, `scripts/`, `docs/` | All members review and demonstrate |

Station owns **technical** availability, not the booking calendar. Reservation owns the time allocation and active occupancy; Charging owns measured/simulated session state. Billing never reads Charging's database. IDs referencing another service are scalar identifiers, not cross-database foreign keys.

## 4. Public API specification

Base URL for the local demo: `http://localhost:8080`. Auth registration/login and public station GETs do not require a token; other listed operations require an authenticated bearer JWT. JSON is used for bodies and responses. IDs are positive integers, timestamps are ISO-8601 UTC instants, and prices retain their currency.

| Method | Path | Purpose / successful status |
|---|---|---|
| POST | /api/auth/register | Email/password → user; 201 |
| POST | /api/auth/login | Email/password → accessToken, tokenType, expiresIn; 200 |
| GET | /api/auth/me | Current user ID/email/role; 200 |
| GET | /api/stations | Optional location, connectorType, available filters; 200 |
| GET | /api/stations/{id} | Station details including points; 200 |
| GET | /api/stations/{id}/charging-points | Points at station; 200 |
| GET | /api/charging-points/{id} | Point, connectorType, powerKw, status, available, pricePerKwh, currency; 200 |
| GET | /api/reservations/availability | chargingPointId, startTime, endTime; 200 (availability/reason) |
| POST | /api/reservations | chargingPointId, startTime, endTime; 201 |
| GET | /api/reservations/me | Own reservation history; 200 |
| GET | /api/reservations/{id} | Own reservation; 200 |
| PATCH | /api/reservations/{id}/cancel | Cancel eligible reservation; 200 |
| POST | /api/charging-sessions/start | reservationId; 201 ACTIVE or 202 STARTING |
| PATCH | /api/charging-sessions/{id}/stop | Stop; 200 COMPLETED or 202 STOPPING |
| GET | /api/charging-sessions/me | Own sessions; 200 |
| GET | /api/charging-sessions/{id} | Own session; 200 |
| GET | /api/bills/me | Own bills; 200 |
| GET | /api/bills/{id} | Own bill; 200 |
| GET | /api/bills/by-session/{sessionId} | Bill for session; 200 or 404 while absent |
| POST | /api/bills/{id}/pay | Simulated payment; 200 PAID |

Create reservation, start, stop and pay require a UUID `Idempotency-Key`. A successful replay returns the saved result for the same user/operation/key and compatible request. A different request with an incompatible reused key is rejected (409). Charging's 202 responses include Location for polling and Retry-After. Errors include invalid input (400), unauthenticated (401), unauthorized ownership/internal access (403), missing resource (404), state/overlap conflicts (409), unavailable dependencies (503) and unexpected failures (500), as applicable to each endpoint.

Example public reservation request (choose future times when running):

```json
{
  "chargingPointId": 105,
  "startTime": "2026-12-17T14:00:00Z",
  "endTime": "2026-12-17T14:30:00Z"
}
```

### API contracts

- [Gateway Auth OpenAPI](../contracts/openapi/gateway-auth.json) (static contract matching AuthController).
- Station: http://localhost:8081/v3/api-docs and http://localhost:8081/swagger-ui/index.html
- Reservation: http://localhost:8082/v3/api-docs and http://localhost:8082/swagger-ui/index.html
- [Charging OpenAPI](../contracts/openapi/charging-service.json) and http://localhost:8083/swagger-ui/index.html
- [Billing OpenAPI](../contracts/openapi/billing-service.json) and http://localhost:8084/swagger-ui/index.html
- [Reservation integration contract](reservation-integration-guide.md), [Charging/Billing contract](charging-billing.md)

Swagger access is local; internal operations shown there are not public Gateway routes.

## 5. Internal communication

| Caller → owner | Method/path | Contract and purpose |
|---|---|---|
| Reservation → Station | GET /internal/charging-points/{id} | X-Service-Key; obtains technical availability, power and rate |
| Charging → Reservation | GET /api/reservations/{id}/validate | Key + owner JWT; preflight, not a claim |
| Charging → Reservation | PATCH /api/reservations/{id}/start | Key + owner JWT; chargingSessionId; claim a matching session |
| Charging → Reservation | PATCH /api/reservations/{id}/complete | Key; chargingSessionId; complete matching active reservation |
| Charging → Reservation | PATCH /internal/reservations/{id}/start-resolution | Key; chargingSessionId; recover uncertain start as CLAIMED or ABORTED |
| Charging → Billing | RabbitMQ ChargingSessionCompleted v1 | Persistent event UUID, session/reservation/user/station/point IDs, times, duration, energy, rate and currency |

The [versioned JSON schema](../contracts/events/charging-session-completed.v1.schema.json) and [example event](../contracts/examples/charging-session-completed.v1.json) are the message contract. Changing an incompatible event requires a new version and coordinated consumer changes.

## 6. Main communication sequence

```mermaid
sequenceDiagram
    actor D as Driver
    participant G as Gateway
    participant S as Station
    participant R as Reservation
    participant C as Charging
    participant Q as RabbitMQ
    participant B as Billing
    D->>G: Login / JWT and browse stations
    G->>S: GET stations
    S-->>G: Station catalogue
    D->>G: Check and create reservation
    G->>R: JWT + idempotency key for create
    R->>S: Technical availability / tariff
    S-->>R: Station point data
    R-->>G: CONFIRMED
    D->>G: Start within booked time range
    G->>C: Start session
    C->>R: Validate and claim
    R-->>C: IN_USE / grant
    C-->>G: ACTIVE
    D->>G: Stop session
    G->>C: Stop session
    C->>R: Complete matching reservation
    R-->>C: COMPLETED
    Note over C: Complete session and persist outbox
    C-)Q: Publish completion event (retry until confirmed)
    Q-)B: Consume event
    Note over B: Create bill once, commit before acknowledgement
    D->>G: Poll bill by session
    G->>B: Find owned bill
    B-->>G: UNPAID
    D->>G: Simulate payment
    G->>B: Pay with idempotency key
    B-->>G: PAID
```

## 7. Database ownership and schema

Each backend runs its own PostgreSQL database; Flyway versioned SQL is the authoritative schema. No shared database joins are needed.

| Database | Tables and significant keys/constraints |
|---|---|
| Auth | users: PK id, unique email, password_hash, role, created_at |
| Station | stations: id, name, city, address, coordinates, image_key; charging_points: id, station_id local FK, connector_type, power_kw, status, price_per_kwh, currency |
| Reservation | reservations: id, user/station/point IDs, start/end, status, rate/power snapshot, charging_session_id, timestamps/version; point_reservation_locks: PK charging_point_id; aborted_start_attempts: reservation/session composite PK; idempotency_records: unique user/operation/key and request hash, response snapshot |
| Charging | charging_sessions: id, reservation/user/station/point IDs, status, start/end/duration/energy, tariff snapshot, recovery/lease fields; idempotency_records: user/operation/key PK and session FK; outbox_events: event_id UUID, unique session_id, JSON payload, pending/published/retry/lease fields |
| Billing | bills: id, unique session_id, user/reservation IDs, energy/rate/amount/currency/status, paid_at/version; payments: one unique bill FK; processed_events: event UUID and session FK; payment_requests: unique user/key and bill FK |

```mermaid
erDiagram
    STATIONS ||--o{ CHARGING_POINTS : owns
    RESERVATIONS o|--o{ RESERVATION_IDEMPOTENCY : references
    RESERVATIONS ||--o{ ABORTED_START_ATTEMPTS : records
    CHARGING_SESSIONS ||--o{ CHARGING_IDEMPOTENCY : records
    CHARGING_SESSIONS ||--o| OUTBOX_EVENTS : emits
    BILLS ||--o| PAYMENTS : receives
    BILLS ||--o{ PROCESSED_EVENTS : deduplicates
    BILLS ||--o{ PAYMENT_REQUESTS : records
```

These relationships are all within their respective service databases; prefixed idempotency names distinguish the two separate tables. Users and point lock rows are independent entities. The reservation schema uses PostgreSQL `btree_gist`, an exclusion constraint on half-open `[start,end)` ranges for CONFIRMED/IN_USE, and a partial unique index for IN_USE per point. Point-level locking and request idempotency cover concurrent requests. Charging permits at most one non-FAILED session per reservation; Billing's unique session and payment constraints prevent duplicate charges.

## 8. Behaviour and design decisions

- **Time:** Reservations use future UTC instants; end must follow start, slot length at most two hours and start at most 14 days ahead. Half-open slots allow back-to-back bookings. An unused confirmed slot can expire; an owned confirmed reservation can be cancelled as permitted by its state. Start requires the owner and the current reservation window.
- **Lifecycle:** Reservation CONFIRMED → IN_USE → COMPLETED; CONFIRMED may also become CANCELLED/EXPIRED. Charging STARTING → ACTIVE → STOPPING → COMPLETED with FAILED for failed starts. Billing UNPAID → PAID.
- **Financial simulation:** Session energy is power (kW) × duration (seconds) / 3600, rounded to three decimal places HALF_UP. The rate/power snapshot avoids later catalogue changes changing the agreed rate. Bill = energy × rate, rounded to two decimal places HALF_UP. No real bank/payment provider or physical device is used.
- **Synchronous vs asynchronous:** REST is used where the immediate business decision matters (availability, validation, claim). RabbitMQ separates billing from completion: a session can complete while a broker is down; the bill is eventually created after delivery. The frontend polls an as-yet absent bill rather than assuming it exists.
- **Reliability:** An uncertain start is resolved with the matching session ID; aborted claims cannot be silently reactivated. STARTING/STOPPING and outbox work are durable and retried. Completion and the related outbox insert are atomic in Charging's database. Publisher confirmation and event identifiers support retry; Billing acknowledges after a successful transaction and deduplicates events, including preventing a second bill/payment. This is at-least-once delivery with idempotent processing, not guaranteed exactly-once network delivery. An outage recovery was verified end-to-end.
- **Security:** Auth stores BCrypt password hashes; RS256 JWTs have issuer comp301-gateway, audience comp301-api, numeric user subject and a one-hour expiry. Services validate the relevant credentials; user IDs come from JWT instead of trusting request bodies. Internal operations require scoped service keys, and the Gateway rejects internal paths and removes client-supplied service-key headers. RSA private key stays at Gateway; generated environment values are excluded from Git. Local HTTP is not production TLS.
- **Maintainability:** Each service has its own Maven build, migrations, Dockerfile and tests. The public frontend can use MSW in development but real-system acceptance uses the real API mode. The full local Compose stack and separate test databases avoid depending on teammates' running machines.

## 9. Verification, deployment and limitations

On 16 December 2026, the local regression baseline was 72 backend and 15 frontend tests (87/87), with production frontend build and npm audit successful at that time. The normal real-service end-to-end scenario and RabbitMQ outage/recovery also passed separately. GitHub Actions Watway CI run #4 (commit `57cbf28`) succeeded after replacing the CI-only Maven-wrapper download with the runner's installed Maven. Local Maven Wrapper remains the default. [GitHub Actions run #5 (commit e418a70)](https://github.com/ece-alankaya/smart-ev-charging-network/actions/runs/49867911343) passed on 16 December 2026, including the two additional Station business-rule unit tests. Its regression total was 89/89 (74 backend and 15 frontend tests); all backend suites reported zero failures, errors and skips. Frontend production build and npm audit also passed. The earlier 87/87 local baseline and two local system scenarios remain separate evidence.

See [system test report](system-test-report.md), [integration runbook](integration-runbook.md), [deployment guide](deployment.md) and [demo guide](final-demo-guide.md).

Deployment uses the verified local fallback permitted in the course project description; no paid infrastructure was provisioned and there is no hosted public demo URL. A public Git repository is not a deployed web application. Remaining limitations: simulated station status, energy and payment; seeded catalogue; local environment only; no production load/security assessment, external hardware, real payments or verified hosted scale/failover. No claim of production readiness is made.

## 10. Submission and responsible AI

Course references: COMP301 Smart EV Charging Network Semester Project Description (Fall 2026), sections 9–14. The team must review final source, tests, architecture and demo explanations before submission. The README records significant OpenAI/ChatGPT and ImageGen assistance with debugging, design/test suggestions, code and documentation preparation, and station illustrations. The verified results are based on the supplied local/CI outputs, including successful execution of the added Station tests in CI run #5. Each member must be able to explain their work, integration and trade-offs. Confirm actual contribution records and issue/project-board evidence with the team before final submission.
