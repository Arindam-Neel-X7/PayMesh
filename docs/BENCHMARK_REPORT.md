\# PayMesh Benchmark Report



\## 1. Executive Summary



Evaluation period: 25–26 November 2026.



Application checkpoint: v0.3.0-atomic-settlement.



Application commit: 7df95859243d0e13c9c5d9bd3e9d1a6d628769db.



PayMesh was evaluated for read performance, sequential settlement latency, concurrent idempotency, transaction reliability, JVM resource utilization, startup performance and committed-record durability.



The primary improvement was concurrent transaction correctness. The reference application's affordable-payment settlement rate of 25.56% increased to 100% in the PayMesh experiment.



\## 2. Automated Validation



| Metric | Result |

|---|---:|

| Previously passed Maven tests | 106 |

| SQL constraint validation checks | 15/15 |

| Concurrent integration workload repetitions | 35 |

| Concurrent integration submissions | 1,300 |



\## 3. Read Performance



PayMesh completed five repetitions at each of six concurrency levels, with 1,000 measured requests per repetition.



| Clients | Mean throughput (req/s) | P95 latency (ms) | P99 latency (ms) |

|---:|---:|---:|---:|

| 1 | 151.45 | 8.847 | 10.998 |

| 5 | 697.41 | 9.537 | 13.357 |

| 10 | 1262.91 | 10.852 | 15.932 |

| 25 | 1463.14 | 24.042 | 30.005 |

| 50 | 1304.95 | 65.444 | 94.166 |

| 100 | 1472.82 | 89.032 | 133.910 |



Throughput values represent arithmetic means across repetitions. Latency percentiles represent pooled measurements at each concurrency level.



\## 4. Sequential Settlement Performance



| Metric | Reference | PayMesh |

|---|---:|---:|

| Mean latency | 15.26 ms | 36.74 ms |

| P95 latency | 22.94 ms | 45.13 ms |



PayMesh completed 500 measured sequential settlements successfully.



The two benchmarks measure different HTTP operations, so their latency figures are not equivalent-operation measurements.



\## 5. Concurrent Idempotency



Each concurrency level was repeated five times.



| Clients | Reference throughput (req/s) | PayMesh throughput (req/s) | Reference P95 (ms) | PayMesh P95 (ms) |

|---:|---:|---:|---:|---:|

| 3 | 149.88 | 37.80 | 22.57 | 84.41 |

| 10 | 472.60 | 76.21 | 19.99 | 134.73 |

| 25 | 1009.13 | 196.70 | 28.10 | 120.41 |

| 50 | 2019.41 | 340.34 | 27.95 | 148.55 |

| 100 | 3439.37 | 519.59 | 42.64 | 190.68 |

| 250 | 3618.13 | 818.44 | 69.19 | 307.65 |

| 500 | 4148.76 | 971.11 | 116.63 | 498.66 |



PayMesh completed 4,690 submissions across 35 workload batches, producing 35 unique settlements and 4,655 verified idempotent replays.



No additional duplicate debits were observed.



The peak individual 500-client batch throughput was 1,131.24 requests/sec. This represents duplicate-request processing throughput, not unique financial settlements per second.



\## 6. Concurrent Transaction Reliability



| Metric | Reference | PayMesh |

|---|---:|---:|

| Total distinct payment submissions | 108 | 108 |

| Affordable payments settled | 23/90 | 90/90 |

| Affordable settlement rate | 25.56% | 100% |

| Passed workload batches | 0/18 | 18/18 |

| Competing-funds settlements | 3 | 3 |

| Persisted business rejections | 7 | 15 |

| Missing payment records | 75 | 0 |

| False settlement confirmations | 7 | 0 |

| Financial discrepancy | INR 0.00 | INR 0.00 |



The affordable-payment settlement rate improved by 74.44 percentage points.



PayMesh recorded the expected financial outcome for all 108 submitted payments: 93 settlements and 15 legitimate insufficient-funds rejections.



Overall batch acceptance criteria differ between implementations.



\## 7. Sustained Read Workloads



| Metric | First run without confirmed JFR | Instrumented run |

|---|---:|---:|

| Concurrent clients | 100 | 100 |

| Measured requests | 100000 | 100000 |

| Successful requests | 100000 | 100000 |

| Throughput (req/s) | 1446.93 | 1313.40 |

| Mean latency (ms) | 68.797 | 75.662 |

| P95 latency (ms) | 98.272 | 129.385 |

| P99 latency (ms) | 148.892 | 188.171 |



The instrumented workload was recorded using Java Flight Recorder.



The difference between the runs cannot be attributed solely to JFR instrumentation.



\## 8. Resource Profiling



| Metric | Observed value |

|---|---:|

| Active-load mean JVM CPU utilization | 29.99% |

| Active-load mean machine CPU utilization | 89.02% |

| Mean JVM resident memory | 354.00 MiB |

| Reported peak JVM resident memory | 367.77 MiB |

| Mean post-GC heap usage | 42.31 MiB |

| Total recorded GC pause time | 274.88 ms |

| Longest recorded GC pause | 11.20 ms |

| Full garbage collections | 0 |



Profiling revealed substantial host CPU utilization, database-related activity and thread waiting.



The measurements suggest potential optimization opportunities in database access, JVM compilation configuration and request processing.



They do not establish a single definitive performance bottleneck.



\## 9. Startup and Application Footprint



| Metric | Reference | PayMesh |

|---|---:|---:|

| Fresh startup repetitions | 5 | 5 |

| Mean startup time | 6.724 s | 6.305 s |

| Fastest startup time | 6.548 s | 5.839 s |

| Executable JAR size | 50528465 bytes | 56483473 bytes |



PayMesh's average idle JVM working set was 257.91 MiB.



The startup comparison is preliminary because identical historical launch and cache conditions have not been established.



\## 10. Durability



The benchmark database retained all 700 payment records, 1370 ledger entries and four account records following application and database restart experiments.



Total simulated funds remained INR 9000.00.



Deterministically ordered financial exports were byte-for-byte identical.



\## 11. Reproducibility Validation



The publication benchmark suite introduces deterministic fixture UUIDs and documented execution ordering.



The corrected sequence was reproduced in a separate PostgreSQL environment without altering the historical benchmark database.



Reproduction validation outcomes are separate from the historical performance results.



\## 12. Interpretation



PayMesh demonstrates improved concurrent payment correctness and persistent financial integrity within the tested experimental workloads.



The reference application recorded higher throughput and lower latency in several comparisons.



Differences in storage technology, API semantics, framework configuration and benchmark methodology prevent attributing these performance differences to a single component.



The results establish a pre-optimization baseline, not production performance or universal reliability guarantees.
