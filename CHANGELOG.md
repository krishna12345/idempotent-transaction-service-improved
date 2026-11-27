# Changelog

## Assessment hardening revision 2

- Added PostgreSQL JDBC runtime dependency and PostgreSQL Spring profile.
- Added PostgreSQL 16 Testcontainers concurrency/retry integration tests; they skip automatically when Docker is unavailable.
- Added Docker Compose configuration for local PostgreSQL.
- Added GitHub Actions CI workflow using Java 17 and Gradle 8.12.
- Added k6 ingestion and processing workload scripts with configurable VUs/duration and example thresholds.
- Added QA acceptance/regression matrix and explicit release evidence requirements.
- Documented remaining limitations: placeholder Gradle wrapper scripts, no distributed account lease protocol, no executed load-test results, and legacy unbounded history endpoint.

## Assessment hardening revision 1

- Added DB indexes supporting worker eligibility/order, history and stale recovery.
- Added paginated transaction history endpoint.
- Added stale PROCESSING recovery and short transactional worker steps.
- Added cursor and balance pessimistic locking, sequence uniqueness and conflict handling.
- Added service, API and concurrency regression tests.


## Revision 3 – assessment hardening

- Added durable business-transaction key rows and pessimistic locking so concurrent submissions of the same business transaction id are deterministically classified as one original plus duplicates across accounts.
- Added a regression test for out-of-order sequence arrival, duplicate consumption, and retry cursor invariants.
- Added PostgreSQL coverage for concurrent same-business-id submissions across separate accounts.
- Changed active-account discovery to keyset-paged batches and added a supporting `(status, account_id)` index.
- Added Actuator-backed health, Micrometer counters published after commit, and Prometheus endpoint exposure.
- Added field-specific validation and malformed-JSON ProblemDetail responses.
- Replaced the placeholder Gradle scripts with self-bootstrapping Gradle 8.12 launchers (not the official Wrapper JAR/scripts).
- Expanded CI to build the bootable JAR and upload JUnit reports.
- Added an assessment evidence document defining assumptions, performance protocol, and remaining limitations.
- Added keyset-paged stale-record recovery and per-account/per-record exception isolation so a poison account does not stop unrelated work.
- Added an expiring database-backed account work lease with owner identity, renewal before each account step, release on completion and takeover after expiry; the account cursor lock remains the final same-account correctness guard.
- Added lease ownership regression coverage.
