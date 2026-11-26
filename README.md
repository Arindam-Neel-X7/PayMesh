\# PayMesh



\### Reliability-focused payment settlement engine built with Java and PostgreSQL



PayMesh is an experimental payment backend designed to ensure consistent financial settlement under concurrent requests, duplicate submissions and application failures.



It implements atomic fund transfers, persistent idempotency, deterministic account locking, double-entry accounting and transaction recovery using Java 21, Spring Boot and PostgreSQL.



The project prioritizes financial correctness, reproducible benchmarking and transactional integrity.



> \*\*Project status:\*\* Experimental local prototype. PayMesh does not process real money, connect to banking networks or integrate with NPCI's UPI infrastructure.



\## Engineering Achievements



| Metric | Result |

|---|---:|

| Automated tests previously passed | 106 |

| Database constraint checks | 15/15 |

| Sustained read requests | 200,000 |

| Sustained read success rate | 100% |

| Maximum tested duplicate-payment concurrency | 500 clients |

| Concurrent duplicate-workload submissions | 4,690 |

| Verified idempotent replays | 4,655 |

| Duplicate debits observed | 0 |

| Transaction reliability workloads passed | 18/18 |

| Affordable concurrent payments settled | 90/90 |

| Financial records preserved during recovery | 2,074 |

| Financial discrepancy in tested workloads | INR 0.00 |



\## Key Features



\- Atomic payment settlement using PostgreSQL transactions.

\- Persistent idempotency using unique payment identities and SHA-256 request hashing.

\- Deterministic pessimistic account locking to manage concurrent balance updates.

\- Double-entry ledger with debit and credit balance tracking.

\- Persistent business rejection outcomes.

\- Prevention of conflicting payment identity reuse.

\- Account and transaction management REST APIs.

\- Financial integrity validation and concurrency integration tests.

\- Database schema management through Flyway.

\- Reproducible Java-based performance and reliability benchmarks.



\## System Architecture



```mermaid

flowchart TD

&#x20;   A\[REST Clients and Benchmark Suite] --> B\[Spring Boot REST API]

&#x20;   B --> C\[Account Controller]

&#x20;   B --> D\[Payment Controller]

&#x20;   C --> E\[Account Service]

&#x20;   D --> F\[Payment Settlement Service]

&#x20;   D --> G\[Payment Query Service]

&#x20;   F --> H\[Idempotency Service]

&#x20;   F --> I\[Deterministic Account Locking]

&#x20;   E --> J\[Persistence Layer]

&#x20;   F --> J

&#x20;   G --> J

&#x20;   H --> J

&#x20;   I --> J

&#x20;   J --> K\[(PostgreSQL 17)]

&#x20;   K --> L\[Accounts]

&#x20;   K --> M\[Payment Transactions]

&#x20;   K --> N\[Ledger Entries]

&#x20;   O\[Flyway Migrations] --> K

```



\## Technology Stack



| Component | Technology |

|---|---|

| Language | Java 21 |

| Application framework | Spring Boot |

| REST APIs | Spring Web |

| Persistence | Spring Data JPA, Hibernate, JDBC |

| Database | PostgreSQL 17 |

| Schema migrations | Flyway |

| Connection pooling | HikariCP |

| Build system | Maven |

| Containerization | Docker Compose |

| Testing | JUnit, Mockito, PostgreSQL integration tests |

| Profiling | Java Flight Recorder, JCMD, JSTAT |

| Benchmarking | Java HTTP Client, virtual threads, CSV reporting |



\## Transaction Settlement Lifecycle



1\. Validate the incoming payment request.

2\. Generate the canonical request hash.

3\. Check whether the payment identity already exists.

4\. Return the persisted outcome for an identical replay.

5\. Reject conflicting reuse of an existing payment identity.

6\. Acquire account locks in deterministic order.

7\. Validate account state and available funds.

8\. Update sender and receiver balances within one database transaction.

9\. Record matching debit and credit ledger entries.

10\. Persist the final payment outcome.



Failed settlement transactions roll back rather than leave partially applied financial updates.



\## Comparative Benchmark Results

![Concurrent settlement reliability](docs/assets/settlement_reliability.svg)

PayMesh was evaluated against a separately maintained reference application using comparable workload structures.



\### Transaction Correctness



| Metric | Reference application | PayMesh |

|---|---:|---:|

| Affordable payment settlements | 23/90 | 90/90 |

| Affordable settlement success rate | 25.56% | 100% |

| Passed reliability workloads | 0/18 | 18/18 |

| Missing payment records | 75 | 0 |

| False settlement confirmations | 7 | 0 |

| Duplicate debits | 0 | 0 |



PayMesh improved affordable concurrent-payment settlement success by 74.44 percentage points in the tested workloads.



Overall workload acceptance criteria differ between the two implementations. The affordable-payment settlement rate is the more directly comparable correctness metric.



\### Performance



| Metric | Reference application | PayMesh |

|---|---:|---:|

| Sequential settlement P95 | 22.94 ms | 45.13 ms |

| Instrumented sustained read throughput | 6,541.96 req/s | 1,313.40 req/s |

| Duplicate-request throughput at 500 clients | 4,148.76 req/s | 971.11 req/s |

| Mean application startup | 6.724 s | 6.305 s |

| Executable JAR footprint | 48.19 MiB | 53.87 MiB |



PayMesh currently trades higher processing latency for persistent financial records, explicit accounting and stronger correctness guarantees in the tested concurrent workloads.



The reference application uses in-memory H2 storage, while PayMesh uses PostgreSQL. The endpoints, framework configurations and internal processing responsibilities differ. These results are system-level comparisons, not isolated database performance measurements.



\### Resource Profiling



| Metric | PayMesh |

|---|---:|

| Instrumented read requests | 100,000 |

| Request failures | 0 |

| Mean JVM CPU utilization during active load | 29.99% |

| Average idle JVM working set | 257.91 MiB |

| Reported peak profiled JVM resident memory | 367.77 MiB |

| Longest recorded GC pause | 11.20 ms |

| Full garbage collections during profiling | 0 |



Resource measurements are specific to the experimental machine and JVM configuration.



\## Durability and Recovery



PayMesh was evaluated through forced JVM termination, application restart and a controlled PostgreSQL container restart.



The recovery experiments preserved:



\- 700 payment records, including 685 settlements and 15 rejections.

\- 1,370 debit and credit ledger entries.

\- Four synthetic account records.

\- INR 9,000 in total simulated funds.



Deterministically ordered financial exports remained byte-for-byte identical following the recovery and replay experiments.



Previously settled payments returned the original transaction identity. Modified payment requests using the same identity returned HTTP 409. Previously rejected payments retained their original business outcome.



These experiments verify preservation of committed records under the tested conditions. They do not establish guarantees against hardware failure, sudden power loss or interruption midway through settlement.



\## Getting Started



\### Prerequisites



\- Java 21

\- Docker with Docker Compose

\- Git

\- Maven Wrapper or Apache Maven



\### Database Configuration



Create a local `.env` file from `.env.example`.



On Windows:



```cmd

copy .env.example .env

```



Replace the example database password with a strong local password. Configure the application to use the same password through its environment configuration.



Do not commit `.env` or expose credentials in screenshots or logs.



\### Start PostgreSQL



```cmd

docker compose up -d

```



Verify that the PostgreSQL container is healthy:



```cmd

docker compose ps

```



\### Build the Application



```cmd

mvnw.cmd clean package -DskipTests

```



\### Run the Application



After configuring the database connection and password:



```cmd

mvnw.cmd spring-boot:run

```



Verify application health:



```cmd

curl.exe http://127.0.0.1:8081/actuator/health

```



The payment API is disabled by default. Enable it explicitly only for isolated local demonstrations using synthetic accounts.



\## REST API Overview



| Method | Endpoint | Purpose |

|---|---|---|

| GET | `/actuator/health` | Application health |

| GET | `/api/accounts` | List accounts |

| POST | `/api/accounts` | Create an account |

| POST | `/api/payments` | Submit a simulated payment |

| GET | `/api/payments/{transactionId}` | Retrieve a payment |

| GET | `/api/payments/{transactionId}/ledger` | Retrieve transaction ledger |

| GET | `/api/accounts/{accountId}/payments` | Retrieve account payments |

| GET | `/api/accounts/{accountId}/ledger` | Retrieve account ledger |



Payment outcomes must be interpreted using the response body. A successfully processed business rejection can return HTTP 200 with a REJECTED payment status.



\## Testing and Reproducibility



The application includes unit tests and PostgreSQL integration tests covering payment validation, request hashing, idempotency, settlement, accounting and concurrent transaction correctness.



Configure the isolated test database before executing:



```cmd

mvnw.cmd clean test

```



The benchmark suite includes deterministic synthetic account initialization, sequential payment measurements, concurrent duplicate-payment workloads and concurrent transaction reliability experiments.



The corrected benchmark suite was compiled and its financial workload sequence reproduced in a separate PostgreSQL environment.



Historical performance measurements and publication validation results are maintained separately.



\## Current Limitations



\- No real UPI or banking network integration.

\- No implemented offline mesh transport.

\- No production-grade authentication or authorization.

\- No distributed settlement or multi-node consensus.

\- No automated recovery policy for persisted pending transactions.

\- Performance optimization remains future work.

\- Durability testing is limited to the documented failure scenarios.



PayMesh must not be exposed as a production financial service.



\## Project Background



PayMesh was developed as an independent implementation exploring reliable payment settlement, informed by experiments with the publicly accessible UPI\_Without\_Internet reference project.



Reference project:



https://github.com/perryvegehan/UPI\_Without\_Internet



The reference application is maintained separately. Its benchmark results are included for comparative evaluation, subject to the documented methodological differences.



\## Future Development



\- Authentication and authorization.

\- Offline payment transport and synchronization.

\- Cryptographic payment verification.

\- Pending transaction recovery.

\- Performance and database optimization.

\- Observability and continuous integration.

\- Expanded failure-injection testing.


## Technical Documentation

| Document | Description |
|---|---|
| [Architecture](docs/ARCHITECTURE.md) | System design and transaction lifecycle |
| [API Reference](docs/API_REFERENCE.md) | REST endpoints and payment contracts |
| [Benchmark Report](docs/BENCHMARK_REPORT.md) | Comparative experimental results |
| [Benchmark Methodology](docs/BENCHMARK_METHODOLOGY.md) | Workloads and experimental limitations |
| [Durability Report](docs/DURABILITY_REPORT.md) | Recovery and persistent idempotency |
| [Benchmark Suite](benchmarks/README.md) | Reproduction instructions |
| [Benchmark Evidence](benchmarks/results/published/) | Curated aggregate measurements |
| [Security Policy](SECURITY.md) | Security controls and limitations |
| [Roadmap](docs/ROADMAP.md) | Future development |
| [Changelog](CHANGELOG.md) | Version history |
| [Security Audit](docs/SECURITY_AUDIT.md) | Dependency analysis and vulnerability remediation |



## License

PayMesh is licensed under the [MIT License](LICENSE).

Copyright (c) 2026 Arindam Karmakar.

This license applies to the independently implemented PayMesh
source code and documentation. Third-party dependencies retain
their respective licenses.

The separately maintained reference application is not included
in this license grant.


\## Disclaimer



This repository is intended for educational, experimental and research purposes. All benchmark accounts, transactions and financial amounts are simulated.
