\# Benchmark Methodology and Limitations



\## Reference Application



The reference application uses an in-memory H2 database and a simulated mesh-based payment ingestion workflow.



PayMesh uses persistent PostgreSQL storage, atomic settlement, database-backed idempotency and double-entry accounting.



The comparison measures two different application implementations rather than isolating the performance of individual database engines.



\## Sequential Settlement Timing



The reference benchmark measures the mesh flush settlement endpoint after packet creation and gossip propagation.



The PayMesh benchmark measures the atomic payment submission endpoint.



Both measure client-observed HTTP request duration, but their internal processing responsibilities differ.



\## Concurrent Duplicate Requests



The reference application identifies duplicate encrypted packets and returns DUPLICATE\_DROPPED.



PayMesh identifies duplicate payment identities and returns the previously persisted transaction outcome.



Both approaches are evaluated for prevention of duplicate financial debits, although their response semantics differ.



\## Transaction Reliability



The reference benchmark can classify an INVALID response without a persisted transaction as response-consistent.



PayMesh requires every distinct submitted payment to have a verified persisted outcome.



Consequently, overall batch acceptance criteria are not identical.



The directly comparable affordable-payment settlement results were:



| Metric | Reference | PayMesh |

|---|---:|---:|

| Affordable payment submissions | 90 | 90 |

| Successful settlements | 23 | 90 |

| Settlement success rate | 25.56% | 100% |



These results represent the observed experimental workloads and do not establish universal production reliability.



\## Read Performance



Read workloads use comparable client counts and request volumes. Response schemas, persistence mechanisms and framework configurations differ.



Latency statistics exclude unsuccessful read requests. Warm-up requests are excluded from measured results.



\## Profiling



Java Flight Recorder introduces measurement overhead. Differences between instrumented and non-instrumented experiments cannot be attributed exclusively to instrumentation.



JVM memory measurements do not include the entire PostgreSQL and Docker resource footprint.



\## Durability



The durability experiments verify preservation of committed financial records following forced application termination and a controlled PostgreSQL container restart.



They do not establish durability under hardware failure, sudden power loss, distributed infrastructure failures or interruption midway through settlement.



\## Historical Evidence



Original benchmark implementations and experimental outputs are preserved separately.



Publication-oriented changes to initialization and documentation do not retroactively modify historical measurements.



All financial amounts and account identities are synthetic.
