# Idempotent Background Transaction Processing Service

Spring Boot + Gradle implementation of the FDE L2 assessment.

## Requirements
- JDK 17 or newer
- Internet access on first build so Gradle can download dependencies
- IntelliJ IDEA / Eclipse / VS Code (optional)

## Run locally
1. Extract the project ZIP.
2. Open the project folder in IntelliJ IDEA and import it as a Gradle project.
3. Ensure the project uses JDK 17.
4. Run `com.example.transactions.TransactionServiceApplication`, or from a terminal run:
   - Windows: `gradle bootRun` (or `gradlew.bat bootRun` after generating the wrapper)
   - macOS/Linux: `gradle bootRun` (or `./gradlew bootRun` after generating the wrapper)
5. Service URL: `http://localhost:8080`
6. H2 console: `http://localhost:8080/h2-console`
   - JDBC URL: `jdbc:h2:file:./data/transactiondb`
   - User: `sa`, password: blank

> The source bundle includes Gradle wrapper configuration. If your IDE does not generate the wrapper automatically, run `gradle wrapper` once from the project root (with Gradle installed), then use `./gradlew bootRun`.

## Test
- Import `postman/Idempotent-Transaction-Service.postman_collection.json` into Postman.
- Run the requests in order.
- The worker also polls automatically every second; `POST /api/v1/processing/run` triggers a processing cycle immediately.
- Run automated tests with `gradle test`.

## API
| Method | Endpoint | Purpose |
|---|---|---|
| POST | `/api/v1/transactions` | Accept transaction (HTTP 202) |
| POST | `/api/v1/processing/run` | Trigger processing cycle (includes stale-record recovery) |
| GET | `/api/v1/transactions` | List all requests (unpaged compatibility endpoint) |
| GET | `/api/v1/transactions/page?page=0&size=50` | Paginated transaction history (recommended) |
| GET | `/api/v1/transactions/{transactionId}` | Get transaction |
| GET | `/api/v1/summary` | Counts by status |
| GET | `/api/v1/accounts/{accountId}` | Balance and next expected sequence |
| GET | `/api/v1/health` | Health check |

## Design decisions and assessment mapping
- **Idempotency:** `requestId` is unique in the request table. A repeated `transactionId` is recorded as `DUPLICATE`; it is never applied to the ledger again. Ledger transaction IDs are unique as a persistence-level safety barrier. Each `(accountId, sequenceNumber)` pair is also unique, and a sequence collision returns HTTP 409.
- **Ordering:** sequence numbers are contiguous and start at 1 per account. The worker only processes the account's `nextExpectedSequence`. A future sequence waits until the gap is filled. Failed terminal records advance the cursor so one bad event does not block the account forever.
- **Retry:** `simulateTransientFailure=true` causes one transient failure, then the next processing cycle retries the record. Attempts are bounded by `app.worker.max-attempts`.
- **Consistency:** balance update, ledger insert, status update and cursor advance execute in one Spring transaction per account step. The coordinator itself is not transactional, so a large worker cycle does not hold one transaction open across many accounts. A separate Spring-managed worker service obtains a pessimistic write lock on the account sequence cursor and, when present, the account balance row before applying a transaction. This serializes same-account processing across concurrent worker calls when the cursor row exists.
- **Isolation:** invalid API payloads are rejected by Bean Validation. A bad transaction is isolated from other accounts.
- **Persistence:** local file-backed H2 survives application restarts. This is a lightweight assessment choice, not a production database recommendation. The schema now enforces one request per account sequence; if upgrading an old local database, resolve any existing duplicate `(account_id, sequence_number)` rows before Hibernate applies the new unique constraint.

## Example request
```json
{
  "transactionId": "TXN-1001",
  "requestId": "REQ-1001",
  "accountId": "ACC-100",
  "transactionType": "CREDIT",
  "amount": 100.00,
  "currency": "INR",
  "sequenceNumber": 1,
  "simulateTransientFailure": false
}
```

## Reliability and query improvements in this revision
- Added a composite index for status/account/sequence worker lookups, plus indexes for transaction ID and creation time.
- The worker now asks the database for distinct eligible account IDs instead of loading every eligible request just to build the account list.
- Account cursors are initialized during ingestion and locked with `PESSIMISTIC_WRITE` during processing. Existing account-balance rows are also locked before updates.
- The worker checks for stale `PROCESSING` records older than `app.worker.processing-timeout-ms` (default 60 seconds); records below the attempt limit are requeued, while exhausted records become `FAILED` and advance the cursor when they are the expected sequence.
- Transaction detail lookup now uses a database query by transaction ID.
- Summary counts are calculated with one database `GROUP BY` query instead of repeatedly loading the full request table.
- Account ledger-entry totals use a database `COUNT` query instead of loading all ledger rows.

## Database correctness and worker concurrency improvements
- The account-processing transaction boundary is now in `TransactionWorker`, a separate Spring bean. `BackgroundTransactionProcessor` only coordinates the cycle and does not wrap all account work in one transaction. Each account step commits or rolls back independently.
- Same-account worker calls serialize on the `account_sequence_cursor` row. First-time cursor creation uses a short `REQUIRES_NEW` initializer; a concurrent primary-key conflict is treated as another request having initialized the same account, rather than failing an otherwise valid ingestion. Balance mutation, ledger insertion, transaction status and cursor advancement remain atomic in the worker transaction.
- A business duplicate already marked `DUPLICATE` during ingestion is consumed when it reaches the head of the account sequence, so it cannot permanently block later sequence numbers.
- Stale recovery first takes the account cursor lock, then locks and rechecks the transaction row. This matches the processing lock order and avoids requeueing a record that stopped being stale while recovery waited for an active worker.
- Request ID uniqueness and per-account sequence uniqueness are enforced by database constraints, not just ingestion pre-checks. The service returns HTTP 409 for a detected sequence collision; a REST exception handler maps concurrent database constraint races to HTTP 409.
- The worker lookup index is ordered by `account_id, sequence_number, status` to align with its account/sequence lookup predicate, and a `status, updated_at` index supports stale-record scans. The ledger's unique transaction ID constraint remains the final double-posting barrier.
- Added a parallel-worker integration test that starts two worker calls together for the same account and verifies sequence order, final balance and exactly two ledger rows.

## Remaining production hardening
1. Run the concurrency suite against PostgreSQL (preferably Testcontainers) and validate lock behavior with multiple application instances. H2 is useful for local regression but does not prove production-database semantics.
2. The coordinator uses an expiring database-backed account lease (owner, expiry, renewal before each step, release and expiry takeover) to reduce duplicate work across instances. The account cursor lock remains the final same-account correctness guard. For very high scale, consider a database-specific `SKIP LOCKED` queue to improve fairness and reduce repeated account discovery.
3. Define business semantics for reversals, overdrafts, currencies and sequence reset/reconciliation.
4. Add authentication/authorization, rate limiting, request signing and secrets management.
5. Add Micrometer metrics, distributed tracing, dashboards and alerting.
6. Use an outbox for downstream side effects and a DLQ/replay workflow for exhausted records.
7. Add integration tests against the production database and concurrent multi-instance race-condition tests.

## AI-assisted development disclosure
AI assistance was used to accelerate project scaffolding, API and test drafting. The candidate should personally run the build and tests, inspect the transaction boundaries, validate edge cases, and be prepared to explain every design decision before submission.

## Bounded transaction history

For larger datasets, prefer the paginated endpoint rather than loading the complete history:

`GET /api/v1/transactions/page?page=0&size=50`

- `page` is zero-based and defaults to `0`.
- `size` defaults to `50`; values are constrained to the range `1..200`.
- The response is a Spring Data page containing `content`, `totalElements`, `totalPages`, and pagination metadata.
- The original `GET /api/v1/transactions` endpoint remains available for backward compatibility, but it loads the full result set and should be avoided for large histories.

## Additional API regression tests

`TransactionApiIntegrationTests` exercises the HTTP boundary for successful ingestion, paginated history, duplicate request ID conflict handling, and request validation. The suite contains 27 test methods across service, API, resilience and concurrency test classes. The H2 concurrency/resilience tests cover parallel same-account processing, concurrent first-time cursor initialization, competing stale-recovery attempts, sequence gaps, duplicate consumption, retry cursor invariants and lease expiry. PostgreSQL Testcontainers adds concurrent same-account workers, retry consistency, same-business-id submissions across accounts and lease ownership checks. `TransactionWorkerConcurrencyTests` exercises two simultaneous worker calls against the same account and checks that the cursor lock prevents double application and preserves sequence order. Run the full suite with `./gradlew clean test` (the included bootstrap launcher downloads Gradle 8.12 on first use when curl/wget and unzip are available), or with `gradle clean test` when Gradle is installed.

## Performance test approach

Before making throughput claims, run a repeatable workload against the target database and record: transaction count, concurrent clients, ingestion throughput, processing throughput, p50/p95/p99 API latency, worker cycle duration, database CPU, and error/duplicate counts. Include at least 1k, 10k, and 100k transaction runs and compare the paginated history endpoint with the legacy full-history endpoint. H2 results are useful for local regression only; production performance must be measured against the intended production database.

## Assessment hardening additions (revision 2)

This revision adds executable PostgreSQL-specific concurrency coverage, a Docker Compose PostgreSQL service, a CI workflow, k6 workload scripts, and a QA acceptance matrix. These additions improve the evidence available to reviewers; they do **not** establish an 8/10 evaluator score by themselves.

### Run against PostgreSQL locally

1. Start PostgreSQL:

   ```bash
   docker compose -f docker-compose.postgres.yml up -d
   ```

2. Run the application using the PostgreSQL profile (from a machine with Gradle 8.12 installed):

   ```bash
   DB_URL=jdbc:postgresql://localhost:5432/transactions \
   DB_USERNAME=transactions DB_PASSWORD=transactions \
   gradle bootRun --args='--spring.profiles.active=postgres'
   ```

3. Run the complete automated suite:

   ```bash
   gradle clean test
   ```

The PostgreSQL Testcontainers test class starts an isolated PostgreSQL 16 container. It is automatically skipped when Docker is unavailable. A skipped test is not a passing PostgreSQL validation; CI should run on a Docker-enabled Linux runner and retain the test report.

### Load testing with k6

Start the application with an isolated test database before running load tests. Do not point the scripts at production.

```bash
# Ingestion: default 10 virtual users for 60 seconds
k6 run loadtest/ingestion.js

# Customize workload
VUS=25 DURATION=120s BASE_URL=http://localhost:8080 k6 run loadtest/ingestion.js

# Processing trigger endpoint
VUS=5 DURATION=30s k6 run loadtest/processing.js
```

The scripts include example latency/error thresholds. Treat them as initial local guardrails, not service-level objectives. Tune them only after recording the test machine, database, dataset, concurrency and baseline. Preserve the raw k6 summary with each assessment submission. Ingestion and processing tests should be run separately against a reset dataset so that one run does not contaminate the next.

### CI

`.github/workflows/ci.yml` installs Java 17 and Gradle 8.12, then runs `gradle clean test` on pushes and pull requests. The CI runner provides Docker for Testcontainers. Keep the generated JUnit reports as build artifacts when adapting this workflow for a hosted pipeline.

### Known limitations that remain

- The included `gradlew` and `gradlew.bat` are self-bootstrapping launchers, not the official Gradle Wrapper JAR/scripts. They download Gradle 8.12 on first use. For a conventional wrapper, run `gradle wrapper --gradle-version 8.12` in a Gradle-enabled environment and replace these launchers with the generated wrapper files.
- PostgreSQL tests validate database locking and lease ownership with concurrent threads in one application context. They do not fully prove multi-process or multi-host failover; add a multi-instance deployment test before production.
- Hibernate `ddl-auto: update` is retained for assessment convenience. Use Flyway/Liquibase migrations and a reviewed production schema before deployment.
- The k6 scripts are test drivers only. No throughput or latency results are included because no load test has been executed in this environment.
- Actuator health, Micrometer counters and Prometheus exposition are enabled. Counters are low-cardinality and intentionally do not tag transaction/account identifiers.
- Eligible account discovery and stale recovery use keyset pagination (`app.worker.account-batch-size`) to bound coordinator memory. Account leases reduce duplicate work but are not a fairness guarantee or a `SKIP LOCKED` queue.
- The existing `/api/v1/transactions` endpoint returns the complete history. Prefer `/api/v1/transactions/page` for bounded reads; consider deprecating or bounding the legacy endpoint.
- H2 and PostgreSQL are not behaviorally identical. PostgreSQL Testcontainers results should be treated as the database-specific concurrency evidence.

### Evidence to attach to an assessment

Attach: (1) CI run URL and JUnit XML, (2) PostgreSQL Testcontainers report showing the tests actually executed, (3) k6 raw summary for ingestion and processing, (4) database balance-versus-ledger reconciliation output, and (5) a short bottleneck analysis. Never replace missing measurements with estimates.
