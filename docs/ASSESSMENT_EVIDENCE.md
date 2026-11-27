# Assessment evidence and workload assumptions

## Scope and assumptions

This assessment implementation assumes a single logical ledger per account, account sequence numbers begin at 1 and are contiguous, one currency is configured per account, and a business `transactionId` may be submitted more than once but only the first occurrence may post. A repeated request id is an HTTP conflict; a repeated business transaction id is accepted as a terminal duplicate so its account sequence can be consumed. Confirm these assumptions against the assessor's original case-study wording before submission.

## What the implementation demonstrates

- A unique request id and unique `(account_id, sequence_number)` constraint protect ingestion invariants under concurrent requests.
- A database row lock on `account_sequence_cursor` serializes workers for the same account across application instances sharing the same database. An expiring `account_work_leases` row adds owner, expiry, renewal-before-each-step and crash takeover so instances avoid duplicate account work. A durable business-transaction key row serializes concurrent submissions/postings of the same `transactionId` across different accounts. A separate account can progress independently.
- One transaction covers a single account sequence step, including balance update, ledger insert, status update and cursor advance. A database rollback therefore reverts these writes together.
- Ledger transaction id uniqueness is the final duplicate-posting guard.
- Stale `PROCESSING` records are rechecked under row locks before retry/failure transition.
- Eligible-account discovery and stale-record recovery use keyset pagination to avoid materializing all active accounts or stale ids in memory. A failure in one account is isolated so unrelated accounts continue processing.
- `/api/v1/transactions/page` is the bounded history API. `/api/v1/transactions` remains for backward compatibility and is not recommended for large histories.
- Actuator health and Micrometer counters provide operational visibility. `/actuator/prometheus` can be scraped by Prometheus.

## Local performance experiment protocol

Run against a clean PostgreSQL database, not a developer's working dataset. Record the CPU model/count, RAM, OS, JVM version/heap, PostgreSQL version/configuration, connection-pool size, dataset size and k6 version. Run each profile at least three times and report median results.

| Profile | Transactions (target) | VUs | Duration |
|---|---:|---:|---:|
| Smoke | 1,000 | 5 | 60s |
| Baseline | 10,000 | 20 | 120s |
| Stress | 100,000 | 50 | 300s |

Capture ingestion and processing separately. Report throughput, p50/p95/p99 latency, HTTP failure rate, worker cycle duration, database CPU/memory, JVM heap/GC, and final ledger/balance reconciliation. These are proposed workload sizes, not measured outcomes or service-level objectives.

## Required evidence before claiming an 8/10

1. `./gradlew clean test bootJar` succeeds and the JUnit XML shows all expected tests executed.
2. PostgreSQL Testcontainers tests execute (not skipped) on a Docker-enabled runner.
3. A CI run is attached with test reports.
4. k6 summaries for all three workload profiles are attached with environment details.
5. Ledger/balance reconciliation returns no unexplained discrepancy.
6. Multi-instance lease expiry/takeover is exercised against PostgreSQL, not only H2.
7. Any skipped test, failed threshold, or limitation is disclosed.

## Known limitations

The account lease includes owner, expiry, renewal before each account step and expiry takeover. It reduces duplicate work but does not guarantee fairness like a PostgreSQL `SKIP LOCKED` queue. The cursor row lock remains the final correctness guard if a lease expires during a long step. Validate multi-process/multi-host crash and reclaim behavior before production. Hibernate schema auto-update is retained for this assessment; use versioned migrations before production.
