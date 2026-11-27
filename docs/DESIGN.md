# Design Note

## Architecture
REST ingestion is separated from the scheduled processor and query/reporting layer. H2/JPA provides lightweight durable local state. The input adapter can later be replaced by a queue consumer without changing transaction business logic.

## Idempotency
- `requestId` uniquely identifies an API submission; duplicate request IDs return HTTP 409. `(accountId, sequenceNumber)` is unique at the database layer so two requests cannot compete for the same position in an account's ordered stream.
- `transactionId` identifies the business operation. A later request with the same transaction ID is stored as `DUPLICATE`. A durable `business_transaction_keys` row is created independently and pessimistically locked during ingestion, serializing concurrent submissions for the same ID even when they target different accounts. The worker also locks this key before checking/posting the ledger.
- `ledger_entries.transactionId` is unique, providing a final persistence-level guard against double posting.

## Ordering
Sequence-based processing is used per account. The cursor starts at 1 and only the exact expected sequence is eligible. Higher sequence values wait. The cursor advances after a successful or terminally failed event. A request already classified as a business duplicate is also consumed at its expected sequence, preventing it from blocking later events. This assumes a contiguous, monotonic sequence per account and requires operational reconciliation for permanently missing sequence numbers.

## Retry and failure
A boolean test hook simulates a transient failure once. The record is moved to `RETRY_PENDING` and retried on the next worker cycle. Attempts are bounded by configuration; exhausted work becomes `FAILED`. The ledger is not written on a failed attempt.

## Consistency
Balance, ledger, request status and cursor advancement are in the same database transaction. The coordinator is deliberately non-transactional; it delegates each account step to a separate Spring-managed `TransactionWorker` bean so each step commits independently. Account cursor initialization uses a separate `REQUIRES_NEW` service transaction so concurrent first submissions can safely contend on the cursor primary key. The worker obtains a pessimistic write lock on the account cursor before reading the expected sequence, then locks the business transaction key and an existing balance row before changing it. This serializes same-account processing and same-business-id posting, and prevents partial local state updates. Active account discovery and stale recovery are keyset-paged to bound memory; a failure in one account does not stop independent accounts from being attempted. Recovery uses the same cursor-then-transaction lock order and rechecks the stale predicate after acquiring locks. The unique ledger transaction ID remains the final persistence guard against double posting. External side effects are intentionally not performed in this assessment implementation.

## Observability
Application logs identify transaction IDs, account IDs, sequence and retry attempt. `/api/v1/summary` provides status counts; account query provides balance and next expected sequence. Actuator health is available at `/actuator/health` and the backwards-compatible `/api/v1/health` alias; Micrometer counters are exposed through `/actuator/metrics` and `/actuator/prometheus` when enabled.

## Trade-offs and production readiness
The local worker uses database row locks for same-account serialization, but it is not a fully distributed queue. The assessment revision includes PostgreSQL Testcontainers concurrency tests, but these must be executed in CI before claiming database validation. A durable `account_work_leases` row provides owner, expiry, renewal before each processing step and takeover after expiry. The cursor lock remains the final correctness mutex if a lease expires during a long step. The lease is not a fairness guarantee or a `SKIP LOCKED` queue. Production still requires multi-instance crash/reclaim validation, DLQ/replay, access control, migrations and robust business rules for reversals and currency/overdraft policy.

## AI-assisted development
AI tools can accelerate scaffolding and test generation, but all code must be built, tested and reviewed by the candidate. Be prepared to explain idempotency keys, unique constraints, transaction boundaries, sequence gaps and retry safety.
