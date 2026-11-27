package com.example.transactions.service;

import com.example.transactions.model.TransactionStatus;
import com.example.transactions.repository.TransactionRecordRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Coordinates work only; each account step/recovery runs in its own TransactionWorker transaction. */
@Component
public class BackgroundTransactionProcessor {
    private static final Logger log = LoggerFactory.getLogger(BackgroundTransactionProcessor.class);
    private static final List<TransactionStatus> ELIGIBLE =
        List.of(TransactionStatus.RECEIVED, TransactionStatus.RETRY_PENDING, TransactionStatus.DUPLICATE);

    private final TransactionRecordRepository transactions;
    private final TransactionWorker worker;
    private final long processingTimeoutMs;
    private final int accountBatchSize;
    private final AccountWorkLeaseService leases;
    private final String workerId = UUID.randomUUID().toString();

    public BackgroundTransactionProcessor(TransactionRecordRepository transactions, TransactionWorker worker,
            @Value("${app.worker.processing-timeout-ms:60000}") long processingTimeoutMs,
            @Value("${app.worker.account-batch-size:250}") int accountBatchSize,
            AccountWorkLeaseService leases) {
        this.transactions = transactions;
        this.worker = worker;
        this.processingTimeoutMs = processingTimeoutMs;
        this.accountBatchSize = Math.max(1, accountBatchSize);
        this.leases = leases;
    }

    @Scheduled(fixedDelayString = "${app.worker.fixed-delay-ms:1000}")
    public void scheduledRun() {
        try {
            processAvailable();
        } catch (Exception ex) {
            log.error("Background processing cycle failed", ex);
        }
    }

    /** No transaction surrounds the full cycle: commits happen after each account step. */
    public void processAvailable() {
        recoverStuckProcessing(Instant.now().minusMillis(processingTimeoutMs));
        // Keyset pagination keeps memory bounded even when the active-account population grows.
        // The cursor row lock in TransactionWorker is the cross-instance serialization point.
        String afterAccountId = "";
        while (true) {
            List<String> accounts = transactions.findNextEligibleAccountIds(ELIGIBLE, afterAccountId,
                org.springframework.data.domain.PageRequest.of(0, accountBatchSize));
            if (accounts.isEmpty()) break;
            for (String account : accounts) {
                boolean acquired = false;
                try {
                    acquired = leases.tryAcquire(account, workerId);
                    if (!acquired) continue;
                    boolean progressed;
                    do {
                        // Renew before each short database transaction. If another instance has
                        // taken over an expired lease, stop claiming further sequence steps.
                        if (!leases.renew(account, workerId)) break;
                        progressed = worker.processNextForAccount(account);
                    } while (progressed);
                } catch (Exception accountFailure) {
                    // Isolate a poison/failing account so independent accounts can still make progress.
                    log.error("Account processing failed; it will be retried in a later cycle accountId={}",
                        account, accountFailure);
                } finally {
                    if (acquired) {
                        try {
                            leases.release(account, workerId);
                        } catch (Exception releaseFailure) {
                            // Expiry is the fallback release path if the database is temporarily unavailable.
                            log.warn("Could not release account lease; it will expire accountId={}",
                                account, releaseFailure);
                        }
                    }
                }
            }
            afterAccountId = accounts.get(accounts.size() - 1);
            if (accounts.size() < accountBatchSize) break;
        }
    }

    public int recoverStuckProcessing(Instant cutoff) {
        int recovered = 0;
        long afterId = 0;
        while (true) {
            List<Long> staleIds = transactions.findNextStaleIds(TransactionStatus.PROCESSING, cutoff,
                afterId, org.springframework.data.domain.PageRequest.of(0, accountBatchSize));
            if (staleIds.isEmpty()) break;
            for (Long id : staleIds) {
                try {
                    if (worker.recoverStuckRecord(id, cutoff)) recovered++;
                } catch (Exception recoveryFailure) {
                    log.error("Stale transaction recovery failed recordId={}; it will be reconsidered later",
                        id, recoveryFailure);
                }
            }
            afterId = staleIds.get(staleIds.size() - 1);
            if (staleIds.size() < accountBatchSize) break;
        }
        return recovered;
    }
}
