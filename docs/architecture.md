# paymentshub — Architecture

> Status: draft · Last updated: 2026-12-01
> See also: [Requirements](requirements.md) · [Decision log](adr/)

## 1. Overview

paymentshub is an event-driven system. The Payment API does one atomic write (payment + outbox row); every later step is a service that consumes events from Kafka and publishes its own outcome back. Schemes, the sanctions list and bank statements are simulated.

```mermaid
flowchart LR
    client["Client<br/>API call or pain.001 file"]
    idp["Keycloak<br/>identity provider"]

    subgraph hub["paymentshub"]
        api["Payment API<br/>REST, validation, idempotency"]
        db[("Postgres<br/>payments, outbox,<br/>status history")]
        relay["Outbox relay"]
        kafka{{"Kafka<br/>payments.events"}}
        screening["Screening<br/>rules + sanctions"]
        routing["Routing + rail adapter<br/>pacs.008 / pacs.002"]
        ledger["Ledger<br/>double entry"]
        notify["Notifications"]
        recon["Reconciliation<br/>daily camt.053"]
        dlt{{"Dead letter topic"}}
    end

    scheme["Scheme simulator<br/>FPS, CHAPS, SEPA"]
    obs["Prometheus + Grafana"]

    client -->|"JWT"| api
    idp -. "issues tokens" .-> client
    api --> db
    db --> relay
    relay --> kafka
    kafka <--> screening
    kafka <--> routing
    kafka --> ledger
    kafka --> notify
    routing <--> scheme
    scheme -->|"camt.053"| recon
    ledger --> recon
    kafka -. "poison messages" .-> dlt
    hub -. "metrics" .-> obs
```

## 2. Components

| Component | Responsibility | Owns data | Talks to |
| --- | --- | --- | --- |
| Payment API | Accept payments, validate requests, enforce idempotency, serve status | payments, status history, outbox | Postgres |
| Outbox relay | Publish unsent outbox rows to Kafka, mark them sent | outbox (published flag) | Postgres, Kafka |
| Screening | Field checks, limits, sanctions screening; outcome VALIDATED / HELD / REJECTED | screening results | Kafka |
| Routing + rail adapter | Pick scheme, build pacs.008, process pacs.002, status inquiry on timeout | scheme messages | Kafka, scheme simulator |
| Ledger | Post balanced double-entry journals for settled payments and returns | ledger accounts, journal entries, postings | Kafka |
| Notifications | Tell the client when a payment's status changes | none | Kafka |
| Reconciliation | Match camt.053 statement lines against ledger postings, raise breaks | reconciliation runs, breaks | Ledger, statement files |
| Scheme simulator | Mimic FPS, CHAPS, SEPA: accept, reject, delay or time out; produce camt.053 | none | Routing |
| Keycloak | Issue OAuth2 tokens; paymentshub only validates them | clients, scopes | Clients |

## 3. Data flow

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant API as Payment API
    participant DB as Postgres
    participant R as Outbox relay
    participant K as Kafka
    participant S as Screening
    participant RT as Routing + adapter
    participant SIM as Scheme simulator
    participant L as Ledger

    C->>API: POST /payments (Idempotency-Key)
    API->>DB: insert payment + outbox row (one transaction)
    API-->>C: 201 RECEIVED
    R->>DB: read unsent outbox rows
    R->>K: PaymentReceived
    K->>S: PaymentReceived
    S->>K: PaymentValidated (or Held / Rejected)
    K->>RT: PaymentValidated
    RT->>SIM: pacs.008
    SIM-->>RT: pacs.002 (accepted)
    RT->>K: PaymentSettled
    K->>L: PaymentSettled
    L->>L: post debit + credit (sum = 0)
```

If the scheme does not answer in time, routing marks the payment UNKNOWN and sends a status inquiry instead of resending. Daily, reconciliation matches the scheme's camt.053 statement against ledger postings.

## 4. Payment lifecycle

```mermaid
stateDiagram-v2
    [*] --> RECEIVED
    RECEIVED --> VALIDATED: passes checks
    RECEIVED --> HELD: possible sanctions hit
    RECEIVED --> REJECTED: fails checks
    HELD --> VALIDATED: released
    HELD --> REJECTED: confirmed hit
    VALIDATED --> SENT: routed, pacs.008
    SENT --> SETTLED: pacs.002 accepted
    SENT --> REJECTED: pacs.002 rejected
    SENT --> UNKNOWN: timeout
    UNKNOWN --> SETTLED: inquiry - settled
    UNKNOWN --> REJECTED: inquiry - rejected
    SETTLED --> RETURNED: pacs.004 return
    SETTLED --> [*]
    RETURNED --> [*]
    REJECTED --> [*]
```

## 5. Key design patterns

| Concern | Pattern | Why |
| --- | --- | --- |
| Client retries | Idempotency key + unique constraint | A retry returns the original result instead of paying twice |
| DB write + event publish | Transactional outbox | Writing to Postgres and Kafka can't be atomic; the outbox makes the event part of the DB transaction |
| Kafka redelivery | Idempotent consumers (`processed_events` table) | Kafka is at-least-once; processing must be once in effect |
| Ordering | Kafka key = debtor account | Events for one account stay in order on one partition |
| Bad messages | Retry with backoff, then dead letter topic | One poison message must not block a partition |
| Scheme timeout | UNKNOWN state + status inquiry | Resending a payment that may have gone through risks a duplicate |
| Concurrent updates | Optimistic locking (`@Version`) | Two updates to one payment can't silently overwrite each other |
| Money | NUMERIC / BigDecimal, append-only ledger | Exact amounts; corrections are new entries, never edits |
| Schema changes | Flyway migrations, Hibernate `validate` | The database schema is versioned and reviewed like code |

## 6. Technology

| Layer | Choice |
| --- | --- |
| Language / framework | Java 21, Spring Boot (Web, Data JPA, Validation, Kafka, Actuator, Security) |
| Database | PostgreSQL, Flyway migrations |
| Messaging | Apache Kafka (KRaft mode) |
| Security | OAuth2 resource server (JWT), Keycloak |
| API docs | springdoc-openapi (Swagger UI) |
| Testing | JUnit 5, Testcontainers (Postgres, Kafka) |
| Observability | Micrometer, Prometheus, Grafana, structured JSON logs |
| Local runtime | Docker Compose |
| CI | GitHub Actions |
| Later | Kubernetes, Terraform, Avro + schema registry, OpenTelemetry tracing |

## 7. Deployment

**Now (local):** one Spring Boot application plus Postgres, Kafka and (later) Keycloak, Prometheus and Grafana in Docker Compose.

**Later:** each component deployable on its own to Kubernetes, with readiness and liveness probes from Actuator, config from ConfigMaps and Secrets, and a CI/CD pipeline that builds, tests and deploys on merge.

## 8. Open architecture decisions

These will each get an ADR in [`docs/adr/`](adr/) when decided.

- [ ] Modular monolith first (one app, separate packages communicating through Kafka) or separate services from day one?
- [ ] NUMERIC(19,2) or integer minor units for amounts?
- [ ] Outbox relay: scheduled poller or change data capture (Debezium)?
- [ ] Event format: JSON now, or Avro + schema registry from the start?
- [ ] Ledger balances: derived from postings on read, or a stored running balance?
