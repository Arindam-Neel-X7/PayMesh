<div align="center">

<img src="docs/assets/paymesh_banner.svg" alt="PayMesh: Reliable settlement. Measurable integrity." width="100%">

A reliability-focused payment settlement engine built with Java, Spring Boot and PostgreSQL.

[![Java](https://img.shields.io/badge/Java-21-E76F00?style=for-the-badge&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-4.2.0-6DB33F?style=for-the-badge&logo=springboot&logoColor=white)](https://spring.io/projects/spring-boot)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-17-4169E1?style=for-the-badge&logo=postgresql&logoColor=white)](https://www.postgresql.org/)
[![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?style=for-the-badge&logo=docker&logoColor=white)](https://www.docker.com/)

[![Release](https://img.shields.io/badge/Release-v0.4.1-0D9488?style=flat-square)](https://github.com/Arindam-Neel-X7/PayMesh/releases/tag/v0.4.1)
[![Tests](https://img.shields.io/badge/Validated_Tests-106-success?style=flat-square)](docs/BENCHMARK_REPORT.md)
[![License](https://img.shields.io/badge/License-MIT-blue?style=flat-square)](LICENSE)
[![Status](https://img.shields.io/badge/Status-Experimental-orange?style=flat-square)](docs/ROADMAP.md)

[Architecture](#system-architecture) •
[Benchmarks](#benchmark-results) •
[Quick Start](#quick-start) •
[API Reference](#rest-api) •
[Documentation](#documentation)

</div>

---

## Overview

PayMesh is an independently implemented payment settlement backend designed to preserve financial correctness under concurrent transactions, duplicate requests and application failures.

The project explores a fundamental payment engineering problem:

**How can a payment backend maintain consistent account balances, prevent duplicate financial effects and preserve committed transaction outcomes under concurrent workloads and system restarts?**

PayMesh addresses this through atomic PostgreSQL transactions, deterministic account locking, persistent idempotency and double-entry accounting.

> [!IMPORTANT]
> PayMesh is an experimental research and engineering prototype. It uses simulated funds and does not connect to UPI, NPCI or real banking infrastructure.

---

## Engineering Highlights

<div align="center">

<table>
<tr>
<td align="center" width="33%">
<h2>230K</h2>
Measured read requests
</td>
<td align="center" width="33%">
<h2>500</h2>
Concurrent duplicate-request clients
</td>
<td align="center" width="33%">
<h2>4,655</h2>
Verified idempotent replays
</td>
</tr>
<tr>
<td align="center">
<h2>106</h2>
Automated tests
</td>
<td align="center">
<h2>2,074</h2>
Financial records preserved
</td>
<td align="center">
<h2>0</h2>
Observed duplicate debits
</td>
</tr>
</table>

</div>

| Validation | Recorded result |
|---|---:|
| SQL constraint checks | 15/15 |
| Measured read success rate | 100% |
| Duplicate-workload submissions | 4,690 |
| Transaction reliability batches | 18/18 passed |
| Affordable concurrent payments | 90/90 settled |
| Financial discrepancy | INR 0.00 |
| Committed records lost during recovery tests | 0 |

All measurements refer to documented local synthetic workloads.

---

## Core Features

| Capability | Implementation |
|---|---|
| **Atomic Settlement** | Balance updates, ledger entries and transaction outcomes within one database transaction |
| **Persistent Idempotency** | Sender-scoped payment identities and SHA-256 request hashing |
| **Concurrency Control** | Deterministically ordered pessimistic account locks |
| **Double-Entry Accounting** | Matching debit and credit records with balance tracking |
| **Financial Integrity** | Non-negative balances and database-level financial constraints |
| **Persistent Rejections** | Durable business rejection outcomes |
| **Conflict Detection** | HTTP 409 for conflicting payment identity reuse |
| **Durability Validation** | Forced JVM termination and controlled PostgreSQL restart experiments |
| **Reproducible Benchmarking** | Java HTTP clients, virtual threads and deterministic fixtures |
| **Database Management** | Version-controlled Flyway migrations |

---

## System Architecture

```mermaid
flowchart TD
    A["REST Clients / Benchmark Suite"] --> B["Spring Boot REST API"]

    B --> C["Account Controller"]
    B --> D["Payment Controller"]

    C --> E["Account Service"]
    D --> F["Payment Settlement Service"]
    D --> G["Payment Query Service"]

    F --> H["Persistent Idempotency"]
    F --> I["Deterministic Account Locking"]

    E --> J["Spring Data JPA / JDBC"]
    F --> J
    G --> J
    H --> J
    I --> J

    J --> K["HikariCP Connection Pool"]
    K --> L[("PostgreSQL 17")]

    L --> M["Accounts"]
    L --> N["Payment Transactions"]
    L --> O["Double-Entry Ledger"]

    P["Flyway Migrations"] --> L

    classDef primary fill:#0f766e,color:#ffffff,stroke:#14b8a6
    classDef storage fill:#1e40af,color:#ffffff,stroke:#60a5fa
    classDef entry fill:#334155,color:#ffffff,stroke:#94a3b8

    class B,F primary
    class L,M,N,O storage
    class A,C,D,E,G,H,I,J,K,P entry
```

For implementation details, see the [Architecture Guide](docs/ARCHITECTURE.md).

### Payment Settlement Lifecycle

```mermaid
flowchart TD
    A["Receive Payment Request"] --> B["Validate Request and Calculate Hash"]
    B --> C{"Existing Payment Identity?"}

    C -->|Yes| D{"Matching Request Hash?"}
    D -->|Yes| E["Return Persisted Outcome"]
    D -->|No| F["HTTP 409 Conflict"]

    C -->|No| G["Acquire Ordered Account Locks"]
    G --> H["Recheck Payment Identity"]
    H --> I{"Identity Already Exists?"}

    I -->|Yes| D
    I -->|No| J["Register Payment"]

    J --> K{"Valid Accounts and Sufficient Funds?"}

    K -->|No| L["Persist Rejected Outcome"]
    K -->|Yes| M["Update Account Balances"]

    M --> N["Write Debit and Credit Entries"]
    N --> O["Mark Payment Settled"]

    L --> P["Commit Transaction"]
    O --> P

    classDef success fill:#0f766e,color:#ffffff,stroke:#14b8a6
    classDef rejected fill:#991b1b,color:#ffffff,stroke:#ef4444

    class E,O,P success
    class F,L rejected
```

Unexpected settlement failures roll back the database transaction instead of leaving partial financial updates.

### Database Relationships

```mermaid
erDiagram
    ACCOUNTS ||--o{ PAYMENT_TRANSACTIONS : sends
    ACCOUNTS ||--o{ PAYMENT_TRANSACTIONS : receives
    ACCOUNTS ||--o{ LEDGER_ENTRIES : owns
    PAYMENT_TRANSACTIONS ||--o{ LEDGER_ENTRIES : generates
```

---

## Technology Stack

| Layer | Technologies |
|---|---|
| Backend | Java 21, Spring Boot 4.2.0 |
| API | Spring Web MVC, REST, Bean Validation |
| Persistence | Spring Data JPA, Hibernate, JDBC |
| Database | PostgreSQL 17 |
| Connection Pool | HikariCP |
| Migrations | Flyway |
| Build | Maven |
| Infrastructure | Docker Compose |
| Testing | JUnit, Mockito, PostgreSQL integration tests |
| Benchmarking | Java HTTP Client, virtual threads, Jackson |
| Profiling | Java Flight Recorder, JCMD, JSTAT |
| Security Analysis | OWASP Dependency-Check, Gitleaks |

---

## Benchmark Results

### Concurrent Payment Reliability

<div align="center">

<img src="docs/assets/settlement_reliability.svg" alt="Concurrent payment settlement reliability comparison" width="850">

</div>

| Metric | Reference Application | PayMesh |
|---|---:|---:|
| Affordable payments settled | 23/90 | **90/90** |
| Affordable settlement success | 25.56% | **100%** |
| Reliability batches passed | 0/18 | **18/18** |
| Missing payment records | 75 | **0** |
| False settlement confirmations | 7 | **0** |
| Financial discrepancy | INR 0.00 | INR 0.00 |

PayMesh improved affordable concurrent-payment settlement success by **74.44 percentage points** in the tested workloads.

Overall batch acceptance criteria differ between implementations.

### Read Performance

![Read Throughput](docs/assets/read_throughput.svg)

![Read Latency](docs/assets/read_latency.svg)

| Concurrent Clients | Mean Throughput (req/s) | P95 Latency | P99 Latency |
|---:|---:|---:|---:|
| 1 | 151.45 | 8.85 ms | 11.00 ms |
| 5 | 697.41 | 9.54 ms | 13.36 ms |
| 10 | 1,262.91 | 10.85 ms | 15.93 ms |
| 25 | 1,463.14 | 24.04 ms | 30.01 ms |
| 50 | 1,304.95 | 65.44 ms | 94.17 ms |
| 100 | 1,472.82 | 89.03 ms | 133.91 ms |

Five repetitions per concurrency level, with 30,000 measured requests in total.

Two additional sustained workloads processed 200,000 measured read requests without reported failures.

### Concurrent Idempotency

![Duplicate Throughput](docs/assets/duplicate_throughput.svg)

![Duplicate Latency](docs/assets/duplicate_latency.svg)

| Metric | Result |
|---|---:|
| Maximum tested concurrency | 500 clients |
| Total submissions | 4,690 |
| Unique settlements | 35 |
| Verified idempotent replays | 4,655 |
| Duplicate debits | 0 |
| Workload batches passed | 35/35 |

### Performance Trade-offs

| Metric | Reference | PayMesh |
|---|---:|---:|
| Sequential settlement P95 | 22.94 ms | 45.13 ms |
| Instrumented sustained read throughput | 6,541.96 req/s | 1,313.40 req/s |
| Duplicate-request throughput at 500 clients | 4,148.76 req/s | 971.11 req/s |
| Mean startup time | 6.724 s | 6.305 s |
| Executable JAR footprint | 48.19 MiB | 53.87 MiB |

The current PayMesh implementation prioritizes persistent financial records and concurrent transaction correctness over maximum throughput.

> [!NOTE]
> The reference application uses in-memory H2 storage, whereas PayMesh uses persistent PostgreSQL. Endpoint responsibilities, framework configurations and acceptance criteria differ. These are system-level comparisons, not isolated database performance measurements.

### JVM Resource Profiling

| Metric | Recorded result |
|---|---:|
| Active-load mean JVM CPU utilization | 29.99% |
| Average idle JVM working set | 257.91 MiB |
| Peak profiled JVM resident memory | 367.77 MiB |
| Longest recorded GC pause | 11.20 ms |
| Full garbage collections | 0 |

Detailed results: [Benchmark Report](docs/BENCHMARK_REPORT.md) · [Methodology](docs/BENCHMARK_METHODOLOGY.md) · [Published CSV Data](benchmarks/results/published/)

---

## Durability and Recovery

PayMesh was evaluated through forced application termination and a controlled PostgreSQL container restart.

```mermaid
flowchart LR
    A["Committed Payment"] --> B["Forced JVM Termination"]
    B --> C["Application Restart"]
    C --> D["Verify Persisted State"]
    D --> E["Controlled PostgreSQL Restart"]
    E --> F["Replay and Ledger Verification"]

    classDef success fill:#0f766e,color:#ffffff,stroke:#14b8a6
    class A,D,F success
```

| Financial record | Before | After |
|---|---:|---:|
| Accounts | 4 | 4 |
| Settled payments | 685 | 685 |
| Rejected payments | 15 | 15 |
| Ledger entries | 1,370 | 1,370 |
| Total financial records | 2,074 | 2,074 |
| Total simulated funds | INR 9,000 | INR 9,000 |

Deterministically ordered financial exports remained byte-for-byte identical after the tested recovery and replay scenarios.

The tests concern previously committed records. Hardware failure, power loss and transactions interrupted midway through settlement remain outside the validated scope.

Read the [Durability Report](docs/DURABILITY_REPORT.md).

---

## Quick Start

### Prerequisites

- Java Development Kit 21
- Docker Desktop with Docker Compose
- Git
- Maven Wrapper included in the repository

### 1. Clone the repository

```bash
git clone https://github.com/Arindam-Neel-X7/PayMesh.git
cd PayMesh
```

### 2. Configure the local environment

On Windows:

```cmd
copy .env.example .env
notepad .env
```

On Linux or macOS:

```bash
cp .env.example .env
```

Configure the database name, username, password and port in `.env`.

Replace the example password before starting PostgreSQL.

Never commit the actual `.env` file.

### 3. Start PostgreSQL

```bash
docker compose up -d
docker compose ps
```

Wait until the database container is healthy before continuing.

### 4. Build the application

Windows:

```cmd
mvnw.cmd clean package -DskipTests
```

Linux or macOS:

```bash
./mvnw clean package -DskipTests
```

### 5. Start PayMesh

Windows:

```cmd
mvnw.cmd spring-boot:run
```

Linux or macOS:

```bash
./mvnw spring-boot:run
```

Flyway applies the required database migrations.

### 6. Verify application health

```bash
curl http://127.0.0.1:8081/actuator/health
```

Expected response:

```json
{
  "status": "UP"
}
```

| Service | Local Address |
|---|---|
| PayMesh API | http://127.0.0.1:8081 |
| PostgreSQL | 127.0.0.1:5433 |

Payment endpoints are disabled by default. Enable them explicitly only for isolated local demonstrations using synthetic accounts.

---

## REST API

| Method | Endpoint | Description |
|---|---|---|
| GET | `/actuator/health` | Application health |
| GET | `/api/accounts` | List accounts |
| POST | `/api/accounts` | Create an account |
| POST | `/api/payments` | Submit a payment |
| GET | `/api/payments/{transactionId}` | Retrieve payment |
| GET | `/api/payments/{transactionId}/ledger` | Retrieve transaction ledger |
| GET | `/api/accounts/{accountId}/payments` | Retrieve payment history |
| GET | `/api/accounts/{accountId}/ledger` | Retrieve account ledger |

### Payment Request Example

```json
{
  "clientPaymentId": "11111111-1111-4111-8111-111111111111",
  "senderAccountId": "a2ae8da1-b1d0-4c1f-a069-6b6e5936d93b",
  "receiverAccountId": "b8b2fd7d-efc0-4675-b85e-e103fc6adba3",
  "amount": 1.00,
  "currency": "INR"
}
```

The account identifiers above belong to deterministic benchmark fixtures.

### Idempotency Behaviour

| Request | Expected Outcome |
|---|---|
| New valid payment | Process settlement |
| Identical payment replay | Return existing outcome |
| Same payment identity with modified details | HTTP 409 Conflict |
| Insufficient funds | Persist rejected outcome |

Clients must inspect the response body's payment status. An HTTP 200 response can represent a recorded business rejection.

See the [API Reference](docs/API_REFERENCE.md).

---

## Testing and Reproducibility

The application includes 106 automated tests covering:

- Account management and validation
- Payment request validation and hashing
- Persistent idempotency
- Atomic settlement
- Payment and ledger persistence
- REST API contracts
- Concurrent settlement correctness
- Financial integrity and transaction rollback

An additional 15 SQL constraint checks were executed.

Configure an isolated test database before running:

```cmd
mvnw.cmd clean test
```

### Benchmark Suite

The public benchmark module includes four Java workloads:

| Benchmark | Purpose |
|---|---|
| PayMeshReadBenchmark | Read throughput and latency |
| PayMeshPaymentBenchmark | Sequential settlement |
| PayMeshConcurrencyBenchmark | Concurrent duplicate submissions |
| PayMeshTransactionReliabilityBenchmark | Concurrent financial correctness |

Compile the benchmark module:

```cmd
mvnw.cmd -f benchmarks/pom.xml clean compile
```

Follow the [Benchmark Reproduction Guide](benchmarks/README.md) before executing financial workloads.

Do not run payment benchmarks against development or previously populated benchmark databases.

Historical performance measurements used Jackson 2.17.2. The publication benchmark module uses Jackson 2.23.0 following security remediation.

---

## Security

| Security Validation | Recorded Result |
|---|---|
| Application dependency scan | 0 detected vulnerabilities |
| Benchmark vulnerabilities | 4 remediated, 0 detected after upgrade |
| Suppressed vulnerability findings | 0 |
| Git history secret scan | No leaks detected |
| Staged release secret scan | No leaks detected |

Dependency analysis was performed using OWASP Dependency-Check 13.0.0 on 27 November 2026. Secret detection used Gitleaks v8.30.1.

These results do not constitute production security certification.

See the [Security Audit](docs/SECURITY_AUDIT.md) and [Security Policy](SECURITY.md).

---

## Repository Structure

```text
PayMesh/
├── src/
│   ├── main/
│   │   ├── java/com/paymesh/
│   │   │   ├── account/
│   │   │   ├── payment/
│   │   │   ├── ledger/
│   │   │   └── common/
│   │   └── resources/
│   │       └── db/migration/
│   └── test/
├── benchmarks/
│   ├── src/
│   ├── scripts/
│   ├── results/published/
│   ├── pom.xml
│   └── README.md
├── docs/
│   ├── assets/
│   ├── ARCHITECTURE.md
│   ├── API_REFERENCE.md
│   ├── BENCHMARK_REPORT.md
│   ├── BENCHMARK_METHODOLOGY.md
│   ├── DURABILITY_REPORT.md
│   ├── SECURITY_AUDIT.md
│   └── ROADMAP.md
├── scripts/
├── compose.yaml
├── pom.xml
├── .env.example
├── CHANGELOG.md
├── SECURITY.md
├── LICENSE
└── README.md
```

---

## Documentation

| Document | Description |
|---|---|
| [System Architecture](docs/ARCHITECTURE.md) | Design, settlement lifecycle and database architecture |
| [API Reference](docs/API_REFERENCE.md) | Endpoints and transaction contracts |
| [Benchmark Report](docs/BENCHMARK_REPORT.md) | Performance and reliability results |
| [Benchmark Methodology](docs/BENCHMARK_METHODOLOGY.md) | Experimental design and limitations |
| [Benchmark Suite](benchmarks/README.md) | Reproduction instructions |
| [Benchmark Evidence](benchmarks/results/published/) | Curated aggregate measurements |
| [Durability Report](docs/DURABILITY_REPORT.md) | Crash and restart validation |
| [Security Audit](docs/SECURITY_AUDIT.md) | Vulnerability remediation and secret detection |
| [Security Policy](SECURITY.md) | Safe operation and security limitations |
| [Development Roadmap](docs/ROADMAP.md) | Future development objectives |
| [Changelog](CHANGELOG.md) | Version history |

---

## Development Roadmap

### Completed

- [x] Independent Java application foundation
- [x] Account management and database integration
- [x] Payment and ledger persistence
- [x] Atomic settlement and persistent idempotency
- [x] Concurrent financial integrity validation
- [x] Performance benchmarking and JVM profiling
- [x] Crash recovery and durability experiments
- [x] Dependency vulnerability remediation
- [x] Public v0.4.0 release

### Planned

- [ ] Authentication and sender authorization
- [ ] Cryptographically signed payment requests
- [ ] Offline payment transport and synchronization
- [ ] Pending-payment recovery policy
- [ ] Database and JVM performance optimization
- [ ] Observability and continuous integration
- [ ] Expanded failure-injection testing
- [ ] Payment demonstration client

---

## Version History

| Version | Milestone |
|---|---|
| v0.1.0 | Account foundation |
| v0.2.0 | Payment and ledger persistence |
| v0.3.0 | Atomic settlement and idempotency |
| v0.4.0 | Benchmarking, durability, reproducibility and security |
| v0.4.1 | Documentation and benchmark visualization patch |

[View Releases](https://github.com/Arindam-Neel-X7/PayMesh/releases)

---

## Project Background

PayMesh is an independent implementation informed by experiments with the publicly accessible [UPI_Without_Internet](https://github.com/perryvegehan/UPI_Without_Internet) reference project.

Reference commit:

`7fb81c04c3e40b1f4625a387c30b8b5330d05478`

The reference application is maintained separately and is not distributed as part of PayMesh.

---

## License

Distributed under the [MIT License](LICENSE).

Copyright (c) 2026 Arindam Karmakar.

Third-party dependencies retain their respective licenses.

---

<div align="center">

**PayMesh**

Engineering financial correctness, one transaction at a time.

[Repository](https://github.com/Arindam-Neel-X7/PayMesh) •
[Releases](https://github.com/Arindam-Neel-X7/PayMesh/releases) •
[Report an Issue](https://github.com/Arindam-Neel-X7/PayMesh/issues)

If you find this project useful, consider starring the repository.

</div>
