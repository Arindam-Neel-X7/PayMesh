\# PayMesh System Architecture



\## 1. System Overview



PayMesh is a modular Java-based payment settlement backend designed to maintain financial consistency under concurrent requests, duplicate submissions and application failures.



The current implementation is a modular monolith backed by PostgreSQL. It does not require distributed microservices or external banking infrastructure.



\## 2. High-Level Architecture



```mermaid

flowchart TD

&#x20;   A\[REST Clients] --> B\[Spring Boot REST API]

&#x20;   C\[Java Benchmark Suite] --> B

&#x20;   B --> D\[Account Management]

&#x20;   B --> E\[Payment Management]

&#x20;   D --> F\[Account Service]

&#x20;   E --> G\[Settlement Service]

&#x20;   E --> H\[Payment Query Service]

&#x20;   G --> I\[Idempotency Service]

&#x20;   G --> J\[Account Lock Service]

&#x20;   F --> K\[Persistence Layer]

&#x20;   H --> K

&#x20;   I --> K

&#x20;   J --> K

&#x20;   G --> K

&#x20;   K --> L\[HikariCP]

&#x20;   L --> M\[(PostgreSQL 17)]

&#x20;   N\[Flyway] --> M

```



\## 3. Application Modules



| Module | Responsibility |

|---|---|

| account | Account creation, retrieval, validation and locking |

| payment | Payment submission, settlement, idempotency and queries |

| ledger | Financial debit and credit records |

| common | Shared exception handling |

| db/migration | Versioned database schema management |

| benchmarks | Performance and financial correctness validation |



\## 4. Database Architecture



```mermaid

erDiagram

&#x20;   ACCOUNTS ||--o{ PAYMENT\_TRANSACTIONS : sends

&#x20;   ACCOUNTS ||--o{ PAYMENT\_TRANSACTIONS : receives

&#x20;   ACCOUNTS ||--o{ LEDGER\_ENTRIES : owns

&#x20;   PAYMENT\_TRANSACTIONS ||--o{ LEDGER\_ENTRIES : generates

```



\### Accounts



Stores account UUIDs, unique virtual payment addresses, holder names, monetary balances, currency, account status, version counters and timestamps.



Database constraints prevent negative account balances.



\### Payment Transactions



Stores payment identities, canonical request hashes, sender and receiver references, amounts, transaction statuses, rejection codes and lifecycle timestamps.



A unique constraint on sender account identity and client payment identity provides persistent idempotency protection.



\### Ledger Entries



Stores the transaction reference, affected account, debit or credit classification, monetary amount and balance before and after settlement.



Each settled payment is expected to create exactly two matching ledger entries.



Individual row constraints enforce valid ledger arithmetic. Cross-row accounting consistency is enforced by the settlement service and verified through integration tests.



\## 5. Payment Settlement Lifecycle



```mermaid

flowchart TD

&#x20;   A\[Receive Payment] --> B\[Validate Request]

&#x20;   B --> C\[Calculate Canonical SHA-256 Hash]

&#x20;   C --> D{Existing Payment Identity?}

&#x20;   D -->|Yes| E{Matching Hash?}

&#x20;   E -->|Yes| F\[Return Persisted Outcome]

&#x20;   E -->|No| G\[HTTP 409 Conflict]

&#x20;   D -->|No| H\[Acquire Ordered Account Locks]

&#x20;   H --> I\[Recheck Payment Identity]

&#x20;   I --> J{Existing Payment?}

&#x20;   J -->|Yes| E

&#x20;   J -->|No| K\[Register Pending Payment]

&#x20;   K --> L{Valid Account State and Funds?}

&#x20;   L -->|No| M\[Persist Rejection]

&#x20;   L -->|Yes| N\[Update Both Account Balances]

&#x20;   N --> O\[Create Debit and Credit Entries]

&#x20;   O --> P\[Mark Payment Settled]

&#x20;   P --> Q\[Commit Transaction]

&#x20;   M --> Q

```



\## 6. Concurrency Control



PayMesh acquires pessimistic write locks on affected accounts in deterministic UUID order.



The ordering strategy reduces the risk of circular lock dependencies between competing transfers.



The settlement transaction uses READ COMMITTED isolation and a 15-second transaction timeout.



Account versions provide additional update verification.



A settlement failure rolls back the transaction rather than deliberately retaining partial balance or ledger updates.



\## 7. Idempotency Design



Payment identity is scoped to the sender account and client-generated payment UUID.



A canonical SHA-256 hash represents the request details, including sender, receiver, amount and currency.



An identical replay returns the previously persisted transaction outcome.



Reuse of the same identity with different payment details produces an idempotency conflict.



The identity and outcome survive application restarts because they are stored in PostgreSQL.



\## 8. Database Migrations



| Migration | Purpose |

|---|---|

| V1 | Account schema |

| V2 | Payment transaction schema and idempotency constraints |

| V3 | Double-entry ledger schema and financial constraints |



\## 9. Deployment Architecture



The experimental environment uses Java 21, Spring Boot, PostgreSQL 17, Docker Compose, Flyway and HikariCP.



The application is bound to localhost on port 8081. PostgreSQL is exposed locally on port 5433.



Development, automated testing and benchmark workloads use separate databases.



\## 10. Architectural Limitations



The current implementation does not include production-grade identity management, offline device-to-device transport, cryptographic payment signatures, distributed consensus or automatic pending-payment recovery.



These capabilities remain future development objectives.



The current architecture must be treated as an experimental settlement backend, not a production banking system.
