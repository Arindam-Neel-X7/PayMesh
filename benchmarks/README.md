# PayMesh Benchmark Suite

## Purpose

The published module contains four PayMesh-specific Java runners. Historical comparisons with the separately maintained reference application are documented in [the benchmark report](../docs/BENCHMARK_REPORT.md); reference runners are not distributed here. The historical suite used Jackson Databind 2.17.2; the published suite uses 2.23.0.

## Requirements

- Java 21
- Apache Maven or Maven Wrapper
- Docker
- PostgreSQL 17
- PayMesh application
- Isolated `paymesh_benchmark` database

## Safety Requirements

Use simulated accounts only. Never run payment benchmarks against production, development or personal financial databases.

The PayMesh application must listen on `127.0.0.1:8081` and use the isolated benchmark database.

The reference application runs separately on `127.0.0.1:8080`.

## Database Initialization

Apply PayMesh Flyway migrations V1, V2 and V3 to a fresh benchmark database.

Execute `scripts/initialize_benchmark_database.sql` against that empty database.

The initialization script creates four accounts with deterministic UUIDs, zero account versions and INR 9,000 in total simulated funds.

## Benchmark Execution Order

The financial workloads must execute in the following order because their opening-state assertions depend on earlier workloads.

| Step | Workload | Mode | Repetitions | Closing Alice/Bob Version |
|---|---|---|---:|---:|
| 1 | Database initialization | Initial | 1 | 0 |
| 2 | Read performance | Standard | 5 | 0 |
| 3 | Sequential settlement | Smoke | 1 | 2 |
| 4 | Sequential settlement | Measured | 5 | 552 |
| 5 | Duplicate concurrency | Smoke | 1 | 553 |
| 6 | Duplicate concurrency | Full | 1 | 588 |
| 7 | Transaction reliability | Smoke | 1 | 591 |
| 8 | Transaction reliability | Full | 1 | 684 |
| 9 | JVM read profiling | Standard | As required | 684 |
| 10 | Application startup | Standard | 5 | 684 |
| 11 | Durability payment | Manual | 1 | 685 |

Read-only workloads do not change the financial state.

## Benchmark Commands

Execute the following commands from the benchmark Maven project directory.

### Read Performance

```cmd
mvn compile exec:java "-Dexec.mainClass=com.paymesh.benchmark.PayMeshReadBenchmark" "-Dpaymesh.clients=1,5,10,25,50,100" "-Dpaymesh.requests=1000" "-Dpaymesh.warmup=100"
```

### Sequential Settlement Smoke Test

```cmd
mvn compile exec:java "-Dexec.mainClass=com.paymesh.benchmark.PayMeshPaymentBenchmark" "-Dpaymesh.mode=smoke"
```

### Sequential Settlement Measured Workload

```cmd
mvn compile exec:java "-Dexec.mainClass=com.paymesh.benchmark.PayMeshPaymentBenchmark" "-Dpaymesh.mode=measured"
```

Execute the measured workload exactly five times for the historical reproduction sequence.

### Duplicate Concurrency Smoke Test

```cmd
mvn compile exec:java "-Dexec.mainClass=com.paymesh.benchmark.PayMeshConcurrencyBenchmark" "-Dpaymesh.mode=smoke"
```

### Full Duplicate Concurrency Benchmark

```cmd
mvn compile exec:java "-Dexec.mainClass=com.paymesh.benchmark.PayMeshConcurrencyBenchmark" "-Dpaymesh.mode=full"
```

### Transaction Reliability Smoke Test

```cmd
mvn compile exec:java "-Dexec.mainClass=com.paymesh.benchmark.PayMeshTransactionReliabilityBenchmark" "-Dpaymesh.mode=smoke"
```

### Full Transaction Reliability Benchmark

```cmd
mvn compile exec:java "-Dexec.mainClass=com.paymesh.benchmark.PayMeshTransactionReliabilityBenchmark" "-Dpaymesh.mode=full"
```

On Windows, run from the repository root using `mvnw.cmd -f benchmarks/pom.xml` in place of `mvn` in the commands above. The wrapper is located at the repository root, not inside the benchmark module.

The `paymesh.output` system property can specify a separate output directory for each experiment.

## Expected Financial Checkpoints

| Checkpoint | Settled | Rejected | Ledger Entries |
|---|---:|---:|---:|
| Initialization | 0 | 0 | 0 |
| Settlement smoke | 2 | 0 | 4 |
| Sequential settlement completed | 552 | 0 | 1,104 |
| Concurrency completed | 588 | 0 | 1,176 |
| Reliability smoke completed | 591 | 0 | 1,182 |
| Reliability completed | 684 | 15 | 1,368 |
| Durability completed | 685 | 15 | 1,370 |

Total simulated funds must remain INR 9,000 throughout.

## Reproducibility Limitations

The current benchmark suite follows a state-dependent experimental sequence. Individual payment workloads are not independently repeatable from arbitrary database states.

If an experiment fails, preserve its evidence and inspect the database before retrying. Do not blindly repeat financial workloads or reset a populated database.

The measured latency and throughput depend on hardware, JVM configuration, database configuration and background system activity.
