\# Transaction Durability and Recovery Report



\## 1. Objective



Verify that acknowledged and committed payment outcomes survive abrupt application termination and a controlled PostgreSQL restart without additional financial effects.



\## 2. Experimental Configuration



The application used PostgreSQL 17 with a persistent Docker volume named `paymesh\_postgres\_data`.



The following database durability settings were observed as enabled:



| Setting | Value |

|---|---|

| fsync | on |

| synchronous\_commit | on |

| full\_page\_writes | on |



\## 3. Application Crash Experiment



A synthetic INR 1.00 payment was submitted and independently verified in PostgreSQL.



The application JVM was forcibly terminated using Windows taskkill.



The application became unavailable while PostgreSQL remained operational.



The application was subsequently restarted in a fresh JVM process.



| Check | Outcome |

|---|---|

| Committed payment recovery | PASS |

| Debit and credit ledger recovery | PASS |

| Original payment replay | HTTP 200, original transaction |

| Conflicting payment replay | HTTP 409 |

| Rejected payment replay | Original rejection retained |

| Financial state comparison | No differences |



\## 4. PostgreSQL Restart Experiment



The PayMesh application was stopped before restarting the PostgreSQL container.



An updated database archive was created and checked for readability.



The PostgreSQL container was restarted using a controlled Docker restart.



The persistent data volume remained attached.



Following the database restart, PayMesh successfully reconnected and returned the original payment and ledger records.



All replay scenarios were repeated successfully.



\## 5. Final Financial State



| Record category | Before recovery | After recovery |

|---|---:|---:|

| Account records | 4 | 4 |

| Settled payments | 685 | 685 |

| Rejected payments | 15 | 15 |

| Total payments | 700 | 700 |

| Debit entries | 685 | 685 |

| Credit entries | 685 | 685 |

| Total ledger entries | 1370 | 1370 |

| Total financial records | 2074 | 2074 |

| Total simulated funds | INR 9000.00 | INR 9000.00 |



\## 6. Financial Export Verification



All account, payment and ledger records were exported in deterministic identifier order.



The original committed-state export contained 849907 bytes.



Its SHA-256 checksum matched the post-crash and post-database-restart exports.



Binary comparisons also reported no differences following the final replay experiments.



Development database financial exports remained unchanged across the PostgreSQL restart.



\## 7. Result



No loss of committed financial records or additional duplicate debits was observed during the tested recovery scenarios.



\## 8. Limitations



The application termination experiment occurred after the test payment had been committed.



The PostgreSQL experiment was a controlled restart rather than forced database process termination.



The backup archive was checked for readability, but a complete experimental restoration was not performed.



These results do not establish recovery guarantees for hardware failure, sudden power loss, transactions interrupted during settlement or geographically distributed systems.
