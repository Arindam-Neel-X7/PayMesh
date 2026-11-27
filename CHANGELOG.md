# Changelog

All notable PayMesh development milestones are documented here.

## [0.4.1] - Documentation patch

- Added PayMesh banner and four benchmark charts sourced from published aggregate CSVs.
- Restored Markdown headings, lists, tables, code samples and Mermaid source.
- Clarified benchmark scope and recorded the repository secret scan.
- No settlement engine, dependency, schema or historical benchmark data changes.

## [0.4.0] - 2026-11-27

### Added

- Comparative read and payment settlement benchmark documentation.
- Concurrent idempotency benchmark with up to 500 clients.
- Concurrent transaction reliability evaluation.
- JVM CPU, memory and garbage collection profiling.
- Startup time and application footprint analysis.
- Application crash recovery and PostgreSQL restart durability evaluation.
- Deterministic benchmark fixture initialization.
- Reproducible benchmark execution sequence.
- Architecture, API, benchmark, security and roadmap documentation.

### Changed

- Benchmark suite version updated to 1.1.0.
- Default benchmark runner changed to the read-only PayMesh workload.
- Git ignore rules strengthened to exclude sensitive experimental artifacts.

### Measured Outcomes

- 4655 duplicate requests handled across 4690 concurrent-workload submissions.
- Affordable concurrent-payment settlement rate of 100%, compared with 25.56% in the reference experiment.
- All 18 PayMesh transaction reliability batches passed.
- 200000 sustained read requests completed without reported failures.
- 2074 financial records preserved through the tested recovery scenarios.

### Security

- Upgraded benchmark Jackson Databind from 2.17.2 to 2.23.0.
- Remediated four detected dependency vulnerabilities.
- Verified zero detected vulnerabilities in both Maven modules
  using OWASP Dependency-Check 13.0.0.

- Retained a CVSS failure threshold of 7.0 without suppressing
  detected vulnerabilities.

### License

- Released the independent PayMesh implementation under the MIT License.

## [0.3.0] - Atomic Settlement

26 November 2026

Git tag: v0.3.0-atomic-settlement

- Implemented atomic payment settlement.
- Added deterministic account locking.
- Added persistent request identity and hash validation.
- Integrated double-entry accounting.
- Implemented payment retrieval and history APIs.
- Added idempotency, financial integrity and concurrency tests.
- Recorded 106 passing automated tests and 15 SQL constraint checks.

## [0.2.0] - Payment Persistence

Git tag: v0.2.0-payment-persistence

- Introduced payment transaction and ledger schemas.
- Implemented database-level financial constraints.
- Added payment and ledger persistence services.
- Added PostgreSQL integration tests.

## [0.1.0] - Account Foundation

Git tag: v0.1.0-account-foundation

- Initialized the independent PayMesh application.
- Integrated PostgreSQL and Flyway.
- Implemented account management REST APIs.
- Introduced account validation and integration tests.
