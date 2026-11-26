\# Benchmark Methodology



\## 1. Experimental Environment



| Parameter | Configuration |

|---|---|

| Operating environment | Windows with Docker Desktop and WSL2 |

| Java | OpenJDK 21.0.13.1 |

| PayMesh framework | Spring Boot 4.2.0 |

| PayMesh database | PostgreSQL 17 |

| Reference database | H2 in-memory |

| PostgreSQL CPU allocation | 2 CPUs |

| PostgreSQL memory limit | 512 MiB |

| HikariCP maximum pool size | 10 |

| PayMesh address | 127.0.0.1:8081 |

| Reference address | 127.0.0.1:8080 |

| Profiling garbage collector | G1GC |



The application, database container and benchmark clients shared a local host.



Host resource contention and background workloads may affect measurements.



\## 2. Workload Definitions



| Experiment | Workload |

|---|---|

| Read throughput | 1, 5, 10, 25, 50 and 100 clients |

| Read repetitions | Five per concurrency level |

| Read warm-up | 100 requests per level per repetition |

| Measured reads | 1000 requests per level per repetition |

| Sequential settlements | Five repetitions of 100 measured payments |

| Settlement warm-up | 10 payments per repetition |

| Duplicate concurrency | 3, 10, 25, 50, 100, 250 and 500 clients |

| Duplicate repetitions | Five batches per level |

| Transaction reliability | 108 distinct requests across 18 batches |

| Sustained profiling | 100 clients and 100000 measured reads |

| Profiling warm-up | 5000 requests |

| Startup | Five fresh JVM launches |



\## 3. Measurement Procedures



Request latency is measured using System.nanoTime().



Concurrent workers synchronize their starting point using CountDownLatch.



Latency percentiles use the nearest-rank method.



Warm-up measurements are excluded from formal performance statistics.



Throughput is calculated as the measured request count divided by elapsed workload time.



Read latency statistics exclude unsuccessful requests.



\## 4. Financial Correctness Verification



Payment benchmarks verify relevant combinations of:



\- HTTP response status.

\- Payment lifecycle status.

\- Client payment and transaction identities.

\- Persisted transaction outcomes.

\- Account balances and versions.

\- Matching debit and credit ledger entries.

\- Fund conservation.

\- Duplicate financial effects.

\- Correct business rejection codes.



A legitimate insufficient-funds rejection is considered a correct business outcome.



\## 5. Reproduction Procedure



The public PayMesh benchmark suite is located under `benchmarks/`.



Follow its README for deterministic fixture initialization and the required state-dependent execution order.



The original experimental environment must remain separate from any reproduction environment.



Benchmarking must use an isolated `paymesh\_benchmark` database and synthetic financial accounts.



\## 6. Comparative Methodological Limitations



The reference and PayMesh implementations differ in several respects:



\- In-memory versus persistent relational storage.

\- Payment submission and settlement endpoint responsibilities.

\- Duplicate detection and replay response semantics.

\- Framework versions and JVM configuration.

\- Opening account balances and database sizes.

\- Overall transaction reliability acceptance criteria.



Therefore, comparative results characterize the tested systems rather than independently measuring individual architectural components.



\## 7. Profiling Limitations



JFR introduces instrumentation overhead.



Recording intervals include some startup, warm-up and idle activity outside the measured workload.



JVM resident memory does not represent the complete database, Docker or host memory footprint.



PostgreSQL container memory snapshots do not establish peak database memory consumption.



\## 8. Evidence Management

Original benchmark sources and experimental evidence are preserved in a separate local workspace.

Publication-oriented fixture corrections do not modify historical results.

Raw database archives, private financial exports, environment credentials and unsanitized JVM recordings are excluded from the public repository.

The published aggregate results are intended to support transparent engineering evaluation and reproducibility.


## 9. Publication Dependency Remediation

Historical benchmark measurements used Jackson Databind 2.17.2.

The published benchmark module uses Jackson Databind 2.23.0
following dependency vulnerability remediation.

Post-upgrade compatibility smoke tests are separate from the
original performance measurements.
