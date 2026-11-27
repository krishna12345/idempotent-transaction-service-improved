# QA acceptance and regression matrix

Run the existing H2 suite with `./gradlew clean test` (or `gradle clean test` when Gradle is installed). PostgreSQL concurrency checks use Testcontainers and run automatically when Docker is available; otherwise JUnit reports them as skipped. Do not count skipped PostgreSQL tests as passing evidence.

| Area | Scenario | Expected invariant | Evidence |
|---|---|---|---|
| API validation | Missing required fields, invalid amount, invalid currency | 400; no transaction persisted | `TransactionApiIntegrationTests` |
| Idempotency | Repeat request ID | 409; one request record | `TransactionApiIntegrationTests` |
| Sequence uniqueness | Same account and sequence submitted twice | 409; one record at that sequence | `TransactionApiIntegrationTests` |
| Ordering | Submit sequence N+1 before N | N+1 is not posted ahead of N | `TransactionServiceApplicationTests` |
| Balance safety | Debit greater than available balance | Failed transaction; balance unchanged | `TransactionServiceApplicationTests` |
| Currency safety | Account currency differs from transaction currency | Failed transaction; no ledger row | `TransactionServiceApplicationTests` |
| Retry | Transient failure then retry | One successful ledger row; one balance effect | service and PostgreSQL tests |
| Stale recovery | Stale PROCESSING row | Requeued or terminally failed according to attempt limit | `TransactionServiceApplicationTests` |
| Concurrency | Two workers process one account | Ordered processing, one ledger row per transaction | H2 and PostgreSQL concurrency tests |
| Recovery race | Two workers recover same stale record | Only one recovery transition succeeds | `TransactionWorkerConcurrencyTests` |
| Account lease | Two owners claim the same account; expire the first lease | Second owner is denied before expiry and can claim after expiry | H2 and PostgreSQL lease tests |
| Query bounds | Request paginated history | Page size capped at 200 | API integration test / manual API check |
| Restart recovery | Restart service with pending work | Pending records remain durable and become eligible | Manual Docker/DB restart test required |
| Load | Concurrent ingestion and processing | Publish actual p50/p95/p99, throughput and errors | `loadtest/*.js` output required |

## Release gate

- No failed unit or API tests.
- PostgreSQL Testcontainers suite executed (not skipped) on a Docker-enabled runner.
- No duplicate ledger transaction IDs.
- Account balance equals the sum of committed ledger deltas for each test account.
- No sequence is processed before its predecessor.
- Load-test report includes commit SHA, Java version, database version, CPU/RAM, VUs, duration, dataset size and raw k6 summary.
- Any test not executed is explicitly marked **not verified**.


## Additional resilience and API regression cases (revision 3)

| Case | Setup | Expected assertion |
|---|---|---|
| Missing sequence gap | Submit sequence 2 before sequence 1 | Worker does not advance cursor or post sequence 2; after sequence 1 arrives both post in order |
| Duplicate business transaction | Submit same transactionId under a second request/account | Second request is marked DUPLICATE, creates no ledger entry, and does not block its next sequence |
| Retry cursor invariant | Submit a transiently failing sequence-1 credit | First attempt leaves cursor at 1; successful retry advances it to 2 and creates one ledger row |
| Health alias | Query `/api/v1/health` | Status is derived from Actuator health contributors, not a hard-coded UP response |
| Currency validation | Submit a non-three-letter currency | HTTP 400 ProblemDetail identifies the invalid field |
| Malformed JSON | Submit invalid JSON | HTTP 400 ProblemDetail with a stable malformed-request title |

The regression suite now contains 27 test methods by source count. Confirm the executed count in the generated JUnit XML; PostgreSQL Testcontainers tests are skipped when Docker is unavailable.
