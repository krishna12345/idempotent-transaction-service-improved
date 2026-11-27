package com.example.transactions.service;

import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Low-cardinality counters; updates are published only after the database transaction commits. */
@Component
public class TransactionMetrics {
    private final MeterRegistry registry;
    public TransactionMetrics(MeterRegistry registry) { this.registry = registry; }
    public void accepted() { incrementAfterCommit("transactions.ingested"); }
    public void processed() { incrementAfterCommit("transactions.processed"); }
    public void failed() { incrementAfterCommit("transactions.failed"); }
    public void duplicate() { incrementAfterCommit("transactions.duplicate"); }
    public void retry() { incrementAfterCommit("transactions.retry_scheduled"); }
    public void recovered() { incrementAfterCommit("transactions.recovered"); }

    private void incrementAfterCommit(String name) {
        Runnable increment = () -> registry.counter(name).increment();
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { increment.run(); }
            });
        } else {
            increment.run();
        }
    }
}
