# Event Ledger

A production-ready distributed financial transaction event processing system built with Java 17 and Spring Boot 3.2.

## Architecture

```
Browser / Client
      │
      ▼
┌─────────────────────┐
│  Event Gateway API  │  :8080  (public-facing)
│                     │
│  - Validates events │
│  - Enforces idempot.│
│  - Stores locally   │
│  - Circuit breaker  │
│  - Metrics + Trace  │
└────────┬────────────┘
         │  REST (sync)
         ▼
┌─────────────────────┐
│  Account Service    │  :8081  (internal)
│                     │
│  - Manages balances │
│  - Transaction hist.│
│  - Idempotency check│
│  - Metrics + Trace  │
└─────────────────────┘
```

**Each service has its own H2 in-memory database and runs as an independent process.**

---

## Prerequisites

- Java 17+
- Maven 3.8+
- Docker + Docker Compose (optional)
- `curl` (for testing)

---

## Running the Services

### Option 1 — Docker Compose (Recommended)

```bash
docker-compose up --build
```

Both services start automatically. Account Service starts first; Gateway waits for it to be healthy.

### Option 2 — Manual (Two Terminals)

**Terminal 1 — Account Service:**
```bash
cd account-service
mvn spring-boot:run
# Starts on http://localhost:8081
```

**Terminal 2 — Event Gateway:**
```bash
cd event-gateway
mvn spring-boot:run
# Starts on http://localhost:8080
```

---

## Running Tests

```bash
# Gateway tests
cd event-gateway
mvn test

# Account Service tests
cd account-service
mvn test
```

---

## API Reference

### Event Gateway — port 8080

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/events` | Submit a transaction event |
| `GET` | `/events/{id}` | Get event by ID |
| `GET` | `/events?account={id}` | List events for account (chronological) |
| `GET` | `/health` | Health check |
| `GET` | `/actuator/health` | Detailed health + DB status |
| `GET` | `/actuator/metrics` | All metrics |
| `GET` | `/actuator/prometheus` | Prometheus-format metrics |
| `GET` | `/actuator/circuitbreakers` | Circuit breaker state |

### Account Service — port 8081

| Method | Endpoint | Description |
|--------|----------|-------------|
| `POST` | `/accounts/{id}/transactions` | Apply a transaction |
| `GET` | `/accounts/{id}/balance` | Get current balance |
| `GET` | `/accounts/{id}` | Get account details + history |
| `GET` | `/health` | Health check |
| `GET` | `/actuator/prometheus` | Prometheus-format metrics |

### Example Request

```bash
curl -X POST http://localhost:8080/events \
  -H "Content-Type: application/json" \
  -d '{
    "eventId": "evt-001",
    "accountId": "acct-123",
    "type": "CREDIT",
    "amount": 500.00,
    "currency": "USD",
    "eventTimestamp": "2026-05-15T14:02:11Z",
    "metadata": { "source": "mainframe-batch", "batchId": "B-9042" }
  }'
```

---

## Key Design Decisions

### Resiliency Pattern: Circuit Breaker + Retry with Exponential Backoff

I implemented **both Circuit Breaker and Retry** on the Gateway → Account Service call using Resilience4j:

**Why Circuit Breaker?**
- Prevents cascading failures. If Account Service is down, the Gateway stops calling it after 3 failures (50% failure rate over 5 calls), avoiding thread exhaustion.
- Auto-recovers after 10 seconds (half-open state allows test calls through).
- Client receives a clean `503 Service Unavailable` immediately rather than waiting for a timeout.

**Why Retry with Exponential Backoff?**
- Handles transient failures (network blip, brief timeout) transparently.
- 2 retry attempts with 500ms initial wait, doubling each time (500ms → 1000ms).
- Only retries on `ResourceAccessException` and `HttpServerErrorException`, not on 4xx errors.
- Combined with the circuit breaker, retries only fire when the circuit is closed.

**Configuration:**
```yaml
resilience4j:
  circuitbreaker:
    instances:
      accountService:
        slidingWindowSize: 5
        minimumNumberOfCalls: 3
        failureRateThreshold: 50        # Opens at 50% failure rate
        waitDurationInOpenState: 10s    # Waits 10s before testing recovery
  retry:
    instances:
      accountService:
        maxAttempts: 2
        waitDuration: 500ms
        enableExponentialBackoff: true
        exponentialBackoffMultiplier: 2
```

### Graceful Degradation

- `GET /events/{id}` and `GET /events?account=...` serve from the Gateway's local H2 database — they never touch Account Service and always work.
- `POST /events` returns `503` when Account Service is unavailable, with a clear error message.

### Distributed Tracing

- Every incoming request to the Gateway gets a `X-Trace-Id` (from the client or auto-generated as a UUID).
- The trace ID is set in `MDC` (Mapped Diagnostic Context) so every log line in that request thread includes it automatically.
- The trace ID is forwarded to Account Service as an HTTP header.
- Both services output structured JSON logs with `traceId`, `service`, `level`, and `timestamp`.

### Observability

**Structured JSON Logging** (Logstash encoder):
```json
{"timestamp":"2026-06-17T10:00:00Z","level":"INFO","service":"event-gateway","traceId":"abc-123","message":"Event persisted: eventId=evt-001"}
```

**Custom Metrics** (Micrometer → Prometheus):

| Metric | Description |
|--------|-------------|
| `gateway.events.submitted` | Total events received |
| `gateway.events.duplicate` | Duplicate events detected |
| `gateway.events.error` | Errors during submission |
| `gateway.events.processing.duration` | Processing latency histogram |
| `gateway.account_service.calls` | Total Account Service calls |
| `gateway.account_service.failures` | Account Service failures |
| `account.transactions.applied` | Transactions applied |
| `account.transactions.duplicate` | Duplicate transactions skipped |

Access Prometheus metrics: `GET http://localhost:8080/actuator/prometheus`

---

## Idempotency

The same `eventId` can be submitted multiple times — only the first is processed. Enforced at **both** the Gateway (before calling Account Service) and the Account Service (before writing to DB), ensuring exactly-once semantics even under concurrent delivery.

## Out-of-Order Events

Events are stored with their original `eventTimestamp`. The list endpoint returns them sorted by `eventTimestamp ASC`. The balance is computed as `SUM(CREDITs) - SUM(DEBITs)` — a commutative operation — so it's always correct regardless of arrival order.

---

## Commit History

This repository uses meaningful commits reflecting the development process:
1. `init: project structure for event-gateway and account-service`
2. `feat: core event submission and idempotency`
3. `feat: out-of-order handling and balance computation`
4. `feat: distributed tracing with X-Trace-Id propagation`
5. `feat: circuit breaker and retry with exponential backoff`
6. `feat: prometheus metrics and structured JSON logging`
7. `feat: graceful degradation and health endpoints`
8. `test: integration tests for all requirements`
9. `chore: docker compose and README`
