# PayMesh System Architecture

## 1. System Overview

PayMesh is a modular Java-based payment settlement backend designed to maintain financial consistency under concurrent requests, duplicate submissions and application failures.

The current implementation is a modular monolith backed by PostgreSQL. It does not require distributed microservices or external banking infrastructure.

## 2. High-Level Architecture

```mermaid
flowchart TD
    A[REST Clients] --> B[Spring Boot REST API]
    C[Java Benchmark Suite] --> B
    B --> D[Account Management]
    B --> E[Payment Management]
    D --> F[Account Service]
    E --> G[Settlement Service]
    E --> H[Payment Query Service]
    G --> I[Idempotency Service]
    G --> J[Account Lock Service]
    F --> K[Persistence Layer]
    H --> K
    I --> K
    J --> K
    G --> K
    K --> L[HikariCP]
    L --> M[(PostgreSQL 17)]
    N[Flyway] --> M
```

## 3. Application Modules

| Module | Responsibility |
|---|---|
| account | Account creation, retrieval, validation and locking |
| payment | Payment submission, settlement, idempotency and queries |
| ledger | Financial debit and credit records |
| common | Shared exception handling |
| db/migration | Versioned database schema management |
| benchmarks | Performance and financial correctness validation |

## 4. Database Architecture

```mermaid
erDiagram
    ACCOUNTS ||--o{ PAYMENT_TRANSACTIONS : sends
    ACCOUNTS ||--o{ PAYMENT_TRANSACTIONS : receives
    ACCOUNTS ||--o{ LEDGER_ENTRIES : owns
    PAYMENT_TRANSACTIONS ||--o{ LEDGER_ENTRIES : generates
```

### Accounts

Stores account UUIDs, unique virtual payment addresses, holder names, monetary balances, currency, account status, version counters and timestamps.

Database constraints prevent negative account balances.

### Payment Transactions

Stores payment identities, canonical request hashes, sender and receiver references, amounts, transaction statuses, rejection codes and lifecycle timestamps.

A unique constraint on sender account identity and client payment identity provides persistent idempotency protection.

### Ledger Entries

Stores the transaction reference, affected account, debit or credit classification, monetary amount and balance before and after settlement.

Each settled payment is expected to create exactly two matching ledger entries.

Individual row constraints enforce valid ledger arithmetic. Cross-row accounting consistency is enforced by the settlement service and verified through integration tests.

## 5. Payment Settlement Lifecycle

```mermaid
flowchart TD
    A[Receive Payment] --> B[Validate Request]
    B --> C[Calculate Canonical SHA-256 Hash]
    C --> D{Existing Payment Identity?}
    D -->|Yes| E{Matching Hash?}
    E -->|Yes| F[Return Persisted Outcome]
    E -->|No| G[HTTP 409 Conflict]
    D -->|No| H[Acquire Ordered Account Locks]
    H --> I[Recheck Payment Identity]
    I --> J{Existing Payment?}
    J -->|Yes| E
    J -->|No| K[Register Pending Payment]
    K --> L{Valid Account State and Funds?}
    L -->|No| M[Persist Rejection]
    L -->|Yes| N[Update Both Account Balances]
    N --> O[Create Debit and Credit Entries]
    O --> P[Mark Payment Settled]
    P --> Q[Commit Transaction]
    M --> Q
```

## 6. Concurrency Control

PayMesh acquires pessimistic write locks on affected accounts in deterministic UUID order.

The ordering strategy reduces the risk of circular lock dependencies between competing transfers.

The settlement transaction uses READ COMMITTED isolation and a 15-second transaction timeout.

Account versions provide additional update verification.

A settlement failure rolls back the transaction rather than deliberately retaining partial balance or ledger updates.

## 7. Idempotency Design

Payment identity is scoped to the sender account and client-generated payment UUID.

A canonical SHA-256 hash represents the request details, including sender, receiver, amount and currency.

An identical replay returns the previously persisted transaction outcome.

Reuse of the same identity with different payment details produces an idempotency conflict.

The identity and outcome survive application restarts because they are stored in PostgreSQL.

## 8. Database Migrations

| Migration | Purpose |
|---|---|
| V1 | Account schema |
| V2 | Payment transaction schema and idempotency constraints |
| V3 | Double-entry ledger schema and financial constraints |

## 9. Deployment Architecture

The experimental environment uses Java 21, Spring Boot, PostgreSQL 17, Docker Compose, Flyway and HikariCP.

The application is bound to localhost on port 8081. PostgreSQL is exposed locally on port 5433.

Development, automated testing and benchmark workloads use separate databases.

## 10. Architectural Limitations

The current implementation does not include production-grade identity management, offline device-to-device transport, cryptographic payment signatures, distributed consensus or automatic pending-payment recovery.

These capabilities remain future development objectives.

The current architecture must be treated as an experimental settlement backend, not a production banking system.
