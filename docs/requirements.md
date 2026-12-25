# paymentshub — Requirements

> Status: draft · Last updated: 2026-12-01
> See also: [Architecture](architecture.md) · [Decision log](adr/)

## 1. Purpose and problem

paymentshub takes a payment instruction from any channel and gets it safely to the right payment scheme, exactly once, with a full audit trail and a ledger that always agrees with the outside world.

In many banks the existing setup has these problems:

- **Duplicate payments.** A client retries after a timeout and the bank pays twice, because nothing recognises the retry.
- **Batch and overnight processing.** Payments are processed and reconciled in nightly batches, so errors surface the next day.
- **Legacy message formats.** SWIFT MT and proprietary formats carry less structured data than ISO 20022, which weakens screening and reconciliation.
- **No real-time status.** Clients phone support to ask where a payment is.
- **Tight coupling.** One monolith does validation, routing and posting, so a slow step or outage in one part stops everything.
- **Weak audit.** Status changes overwrite each other, so nobody can reconstruct what happened and when.

This is a portfolio system, built to practise how a real bank payments hub is designed. Schemes, sanctions lists and bank statements are simulated.

## 2. Scope

Version 1 covers **outbound account-to-account credit transfers over Faster Payments, CHAPS and SEPA Credit Transfer**. Anything else is a separate domain with its own rules, systems and teams.

| Area | In v1? | Why |
| --- | --- | --- |
| Credit transfers (FPS, CHAPS, SEPA) | Yes | Core of a bank payments hub; ISO 20022 native; most hiring demand |
| Single payments via API | Yes | Simplest channel; drives idempotency design |
| Bulk payments via pain.001 file | Yes | Real corporate need; tests partial failure handling |
| Returns and refunds | Yes | Every real payment flow needs reversal |
| Daily reconciliation (camt.053) | Yes | Proves the ledger matches reality |
| Inbound payments | Later | Same concepts in reverse; add once outbound works |
| International SWIFT payments | Later | Adds correspondent banks, FX and cut-offs |
| Cards (Visa, Mastercard) | No | Separate domain: authorisation, clearing, chargebacks, issuing and acquiring |
| Wallets (PayPal and similar) | No | A payment service provider sitting on top of cards and transfers, not a bank rail |
| Cheques | No | Legacy, image-based clearing, shrinking volumes |
| Direct debits (Bacs) | No | Pull payments with mandates; a different lifecycle |

## 3. Stakeholders and actors

| Actor | Type | What they need from paymentshub |
| --- | --- | --- |
| Corporate client system | External system | Submit payments by API or file, check status, never pay twice |
| Treasury user | Person (client side) | Upload bulk files, see per-item results |
| Operations analyst | Person (bank) | Investigate stuck, held or unmatched payments; see full history |
| Compliance officer | Person (bank) | Every payment screened; held payments reviewed before release |
| Finance controller | Person (bank) | Ledger always balanced and matching bank statements |
| On-call engineer | Person (bank) | Dashboards and alerts on flow health |
| Payment schemes (FPS, CHAPS, SEPA) | External system (simulated) | Correctly formatted pacs.008 messages; responses with pacs.002 |
| Identity provider (Keycloak) | Internal system | Issues tokens; paymentshub only validates them |

## 4. Glossary

| Term | Meaning |
| --- | --- |
| Debtor | The party paying; their account is debited |
| Creditor | The party being paid; their account is credited |
| Credit transfer | A push payment initiated by the debtor |
| Scheme (rail) | The network that moves money between banks: Faster Payments, CHAPS, SEPA |
| Faster Payments (FPS) | UK real-time scheme for lower-value payments |
| CHAPS | UK same-day scheme for high-value payments, settled through the Bank of England |
| SEPA Credit Transfer | Euro payments across the SEPA area |
| ISO 20022 | The global XML message standard for payments |
| pain.001 | Customer-to-bank payment instruction (what a client sends us) |
| pacs.008 | Bank-to-bank credit transfer (what we send to the scheme) |
| pacs.002 | Payment status report (accepted or rejected, with reason) |
| pacs.004 | Payment return |
| camt.053 | End-of-day bank statement, used for reconciliation |
| End-to-end ID | Reference set by the debtor that travels unchanged through every hop |
| Idempotency key | Client-supplied key that makes a retried request safe |
| Nostro / settlement account | The bank's own account used to settle with the scheme |
| Reconciliation break | A mismatch between our ledger and the statement |
| Sanctions screening | Checking parties against government sanctions lists |

## 5. Domain model

The model follows the ISO 20022 pain.001 nesting: a **file** holds **instructions**, an instruction holds **payments**, and the payment is the unit that is screened, routed, sent and settled.

```mermaid
classDiagram
    direction LR
    class PaymentFile {
        messageId
        fileName
        itemCount
        status
    }
    class PaymentInstruction {
        debtorAccount
        requestedExecutionDate
    }
    class Payment {
        id
        idempotencyKey
        endToEndId
        debtor details
        creditor details
        amount
        currency
        reference
        status
        version
    }
    class StatusHistory {
        fromStatus
        toStatus
        reason
        timestamp
    }
    class SchemeMessage {
        messageType
        direction
        rawXml
        receivedAt
    }
    class ScreeningResult {
        checksRun
        outcome
        reasonCode
    }
    class ReturnOrRefund {
        amount
        reason
        status
    }
    PaymentFile "1" --> "1..*" PaymentInstruction
    PaymentInstruction "1" --> "1..*" Payment
    Payment "1" --> "*" StatusHistory
    Payment "1" --> "*" SchemeMessage
    Payment "1" --> "0..1" ScreeningResult
    Payment "1" --> "*" ReturnOrRefund
```

The ledger and reconciliation live in their own services and react to payment events; they are not tables in this schema.

| Entity | Key fields | Arrives in |
| --- | --- | --- |
| Payment | id, idempotency key, end-to-end id, debtor and creditor details, amount, currency, reference, status, version | v1 |
| Status history | payment id, from status, to status, reason, timestamp | v1 |
| Scheme message | payment id, message type, direction, raw XML, received at | Routing issue |
| Screening result | payment id, checks run, outcome, reason code | Screening issue |
| Return / refund | original payment id, amount, reason, status | Returns issue |
| Payment instruction | debtor account, requested execution date | Bulk issue |
| Payment file | message id, file name, item count, status | Bulk issue |

## 6. Payment lifecycle

A payment moves through eight states, and only the transitions shown are legal; anything else is rejected and never saved.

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

HELD and UNKNOWN are waiting states that must be resolved: a person releases or confirms a HELD payment, and a status inquiry to the scheme resolves an UNKNOWN one. **An UNKNOWN payment is never resent**, because it may already have gone through. REJECTED is terminal and always carries a reason code.

## 7. Data flow

The API does one atomic write; from then on, each service reacts to events on Kafka and publishes its own outcome back. See [Architecture](architecture.md#data-flow) for the diagram.

1. Client sends a payment by API or pain.001 file.
2. Payment API validates the request and checks the idempotency key.
3. Payment and outbox row are written to Postgres in one transaction (status RECEIVED).
4. Outbox relay publishes the event to Kafka (`payments.events`, keyed by debtor account).
5. Screening consumes it, runs checks and sanctions screening, and publishes VALIDATED, HELD or REJECTED.
6. Routing picks the scheme and sends pacs.008 to the scheme simulator (SENT).
7. pacs.002 comes back: SETTLED or REJECTED, or UNKNOWN on timeout.
8. Ledger consumes SETTLED and posts balanced double entries.
9. Notifications tell the client the status changed.
10. Daily, reconciliation matches the camt.053 statement against the ledger and raises breaks.

## 8. Functional requirements

Each requirement maps to a backlog issue, so every ticket traces back to a need.

| ID | Requirement | Backlog issue |
| --- | --- | --- |
| FR-1 | Store every payment durably with a versioned schema | Payment entity and Flyway schema |
| FR-2 | Accept a single payment by REST; a repeated idempotency key never creates a second payment | Payment API |
| FR-3 | Enforce the payment lifecycle; reject invalid state changes and record every transition | Payment state machine |
| FR-4 | Publish an event for every payment change, with none lost and none for rolled-back changes | Transactional outbox |
| FR-5 | Process each event once in effect; route poison messages to a dead letter topic | Idempotent consumers + DLT |
| FR-6 | Validate account details and limits; screen parties against a sanctions list; hold possible matches | Validation and screening |
| FR-7 | Route each payment to FPS, CHAPS or SEPA by currency and amount; send pacs.008 and process pacs.002 | Routing and rail adapter |
| FR-8 | Never resend a payment whose outcome is unknown; resolve it by status inquiry | Routing and rail adapter |
| FR-9 | Post every settled payment as a balanced double-entry journal; never edit postings | Double-entry ledger |
| FR-10 | Handle scheme returns (pacs.004) and client refunds; refunds never exceed the original amount | Returns and refunds |
| FR-11 | Accept bulk pain.001 files; one bad item does not fail the file; re-uploads are rejected | Bulk payments |
| FR-12 | Reconcile the ledger daily against camt.053 and raise breaks | Reconciliation |
| FR-13 | Let clients read the status and history of their own payments | Payment status API |
| FR-14 | Authenticate every call with OAuth2 tokens; enforce read and write scopes | Security |

## 9. Non-functional requirements

Targets are set for a portfolio system on a laptop; the point is to measure against them, not to match a real bank's volumes.

| ID | Area | Requirement |
| --- | --- | --- |
| NFR-1 | Correctness | No duplicate payments and no lost payments, under retries, redeliveries and crashes |
| NFR-2 | Money precision | Amounts stored as exact decimals (NUMERIC / BigDecimal), never floating point |
| NFR-3 | Auditability | Every state change, scheme message and ledger posting is kept and timestamped; nothing is overwritten |
| NFR-4 | Resilience | An outage in one service (e.g. Kafka, a scheme) delays payments but loses none; work resumes on recovery |
| NFR-5 | Performance | Target: API returns within 300 ms at p95 for a single payment on local hardware |
| NFR-6 | Scalability | Services scale horizontally; ordering is kept per debtor account via Kafka partition keys |
| NFR-7 | Security | OAuth2/JWT on every endpoint; least-privilege scopes; no secrets in the repo |
| NFR-8 | Observability | Metrics, structured logs with payment and correlation IDs, dashboards and alerts |
| NFR-9 | Testability | Integration tests run against real Postgres and Kafka via Testcontainers in CI |
| NFR-10 | Evolvability | Schema changes through Flyway migrations; event schemas versioned |

## 10. Assumptions, constraints and open questions

**Assumptions**

- Schemes, the sanctions list and bank statements are simulated.
- One bank, one settlement account per scheme.
- Debtor accounts are held at this bank; balances come from the ledger.

**Constraints**

- Java 21, Spring Boot, PostgreSQL, Kafka, Docker Compose locally, Kubernetes later.
- Built in evening sessions, so features ship in small, independent slices.

**Open questions**

- [ ] Store amounts as NUMERIC(19,2) or as integer minor units?
- [ ] Should the debtor's balance be checked before sending (funds check), and where?
- [ ] Cut-off times: what happens to a CHAPS payment submitted after the daily cut-off?
- [ ] One service with modules first, or separate deployable services from day one?
- [ ] Who can release a HELD payment, and does that need four-eyes approval?
