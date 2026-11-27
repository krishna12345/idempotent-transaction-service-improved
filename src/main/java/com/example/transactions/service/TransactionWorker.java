package com.example.transactions.service;

import com.example.transactions.model.*;
import com.example.transactions.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Executes one account step per database transaction. The cursor row is the account-level mutex. */
@Service
public class TransactionWorker {
    private static final Logger log = LoggerFactory.getLogger(TransactionWorker.class);
    private static final List<TransactionStatus> ELIGIBLE =
        List.of(TransactionStatus.RECEIVED, TransactionStatus.RETRY_PENDING, TransactionStatus.DUPLICATE);

    private final TransactionRecordRepository transactions;
    private final AccountBalanceRepository balances;
    private final LedgerEntryRepository ledger;
    private final SequenceCursorRepository cursors;
    private final int maxAttempts;
    private final AccountCursorInitializer cursorInitializer;
    private final TransactionMetrics metrics;
    private final BusinessTransactionKeyRepository businessKeys;
    private final BusinessTransactionKeyInitializer businessKeyInitializer;

    public TransactionWorker(TransactionRecordRepository transactions,
            AccountBalanceRepository balances, LedgerEntryRepository ledger,
            SequenceCursorRepository cursors,
            AccountCursorInitializer cursorInitializer,
            TransactionMetrics metrics,
            BusinessTransactionKeyRepository businessKeys,
            BusinessTransactionKeyInitializer businessKeyInitializer,
            @Value("${app.worker.max-attempts:3}") int maxAttempts) {
        this.transactions = transactions;
        this.balances = balances;
        this.ledger = ledger;
        this.cursors = cursors;
        this.cursorInitializer = cursorInitializer;
        this.metrics = metrics;
        this.businessKeys = businessKeys;
        this.businessKeyInitializer = businessKeyInitializer;
        this.maxAttempts = maxAttempts;
    }

    /** Returns true only when this call consumed/terminally handled the expected sequence. */
    @Transactional
    public boolean processNextForAccount(String accountId) {
        ensureCursorExists(accountId);
        SequenceCursor cursor = cursors.findByIdForUpdate(accountId).orElseThrow();
        long expected = cursor.getNextSequence();
        Optional<TransactionRecord> candidate = transactions
            .findFirstByAccountIdAndSequenceNumberAndStatusInOrderByCreatedAtAsc(accountId, expected, ELIGIBLE);
        if (candidate.isEmpty()) return false;

        TransactionRecord record = candidate.get();
        // Ingestion can identify a duplicate before it reaches the head of the account queue.
        // Consume its sequence here so a terminal duplicate cannot block later transactions.
        if (record.getStatus() == TransactionStatus.DUPLICATE) {
            cursor.advance();
            metrics.duplicate();
            return true;
        }
        record.setStatus(TransactionStatus.PROCESSING);
        record.setAttempts(record.getAttempts() + 1);

        if (record.isSimulateTransientFailure()) {
            record.clearSimulatedFailure();
            record.setFailureReason("Simulated transient failure; safe to retry");
            record.setStatus(record.getAttempts() >= maxAttempts
                ? TransactionStatus.FAILED : TransactionStatus.RETRY_PENDING);
            if (record.getStatus() == TransactionStatus.FAILED) {
                cursor.advance();
                metrics.failed();
                return true;
            }
            metrics.retry();
            return false;
        }

        // The durable key row serializes the same business transaction id even across accounts.
        ensureBusinessKeyExists(record.getTransactionId());
        businessKeys.findByIdForUpdate(record.getTransactionId()).orElseThrow();
        // Ledger's unique transaction_id constraint remains the final exactly-once guard.
        if (ledger.existsByTransactionId(record.getTransactionId())) {
            record.setStatus(TransactionStatus.DUPLICATE);
            record.setFailureReason("Ledger entry already exists");
            cursor.advance();
            metrics.duplicate();
            return true;
        }

        AccountBalance balance = balances.findByIdForUpdate(accountId)
            .orElseGet(() -> new AccountBalance(accountId, record.getCurrency()));
        if (!balance.getCurrency().equals(record.getCurrency())) {
            record.setStatus(TransactionStatus.FAILED);
            record.setFailureReason("Currency mismatch for account");
            cursor.advance();
            metrics.failed();
            return true;
        }

        BigDecimal delta = switch (record.getTransactionType()) {
            case CREDIT, REVERSAL -> record.getAmount();
            case DEBIT -> record.getAmount().negate();
        };
        if (balance.getBalance().add(delta).compareTo(BigDecimal.ZERO) < 0) {
            record.setStatus(TransactionStatus.FAILED);
            record.setFailureReason("Insufficient funds");
            cursor.advance();
            metrics.failed();
            return true;
        }

        balance.apply(delta);
        balances.save(balance);
        ledger.save(new LedgerEntry(record.getTransactionId(), accountId, delta, record.getCurrency()));
        record.setStatus(TransactionStatus.PROCESSED);
        record.setFailureReason(null);
        cursor.advance();
        metrics.processed();
        log.info("Transaction processed transactionId={} accountId={} sequence={}",
            record.getTransactionId(), accountId, record.getSequenceNumber());
        return true;
    }

    /** Lock order matches processing (cursor, then transaction) to reduce deadlock risk. */
    @Transactional
    public boolean recoverStuckRecord(Long recordId, Instant cutoff) {
        String accountId = transactions.findAccountIdById(recordId).orElse(null);
        if (accountId == null) return false;
        ensureCursorExists(accountId);
        SequenceCursor cursor = cursors.findByIdForUpdate(accountId).orElseThrow();
        TransactionRecord record = transactions.findByIdForUpdate(recordId).orElse(null);
        if (record == null || record.getStatus() != TransactionStatus.PROCESSING
                || record.getUpdatedAt() == null || !record.getUpdatedAt().isBefore(cutoff)) {
            return false;
        }
        if (record.getAttempts() >= maxAttempts) {
            record.setStatus(TransactionStatus.FAILED);
            record.setFailureReason("Processing lease expired after maximum attempts");
            if (cursor.getNextSequence() == record.getSequenceNumber()) cursor.advance();
            metrics.failed();
        } else {
            record.setStatus(TransactionStatus.RETRY_PENDING);
            metrics.recovered();
            record.setFailureReason("Recovered stale PROCESSING record; eligible for retry");
        }
        log.warn("Recovered stale processing transactionId={} status={}",
            record.getTransactionId(), record.getStatus());
        return true;
    }
    /** Cursor creation is isolated so a concurrent first-writer PK race does not poison this unit of work. */
    private void ensureCursorExists(String accountId) {
        try {
            cursorInitializer.ensureExists(accountId);
        } catch (DataIntegrityViolationException concurrentCreate) {
            if (!cursors.existsById(accountId)) throw concurrentCreate;
        }
    }
    private void ensureBusinessKeyExists(String transactionId) {
        try {
            businessKeyInitializer.ensureExists(transactionId);
        } catch (DataIntegrityViolationException concurrentCreate) {
            if (!businessKeys.existsById(transactionId)) throw concurrentCreate;
        }
    }
}
