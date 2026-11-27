package com.example.transactions.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "transaction_requests",
    uniqueConstraints = @UniqueConstraint(name = "uk_transaction_account_sequence",
        columnNames = {"account_id", "sequence_number"}),
    indexes = {
    @Index(name = "idx_txn_account_sequence_status", columnList = "account_id, sequence_number, status"),
    @Index(name = "idx_txn_status_updated", columnList = "status, updated_at"),
    @Index(name = "idx_txn_status_account", columnList = "status, account_id"),
    @Index(name = "idx_txn_transaction_id", columnList = "transaction_id"),
    @Index(name = "idx_txn_created_at", columnList = "created_at")
})
public class TransactionRecord {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String transactionId;
    @Column(nullable = false, unique = true)
    private String requestId;
    @Column(nullable = false)
    private String accountId;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private TransactionType transactionType;
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false)
    private long sequenceNumber;
    @Enumerated(EnumType.STRING) @Column(nullable = false)
    private TransactionStatus status;
    @Column(nullable = false)
    private int attempts;
    @Column(nullable = false)
    private boolean simulateTransientFailure;
    private String failureReason;
    @Column(nullable = false)
    private Instant createdAt;
    private Instant updatedAt;

    protected TransactionRecord() {}

    public TransactionRecord(String transactionId, String requestId, String accountId,
            TransactionType transactionType, BigDecimal amount, String currency,
            long sequenceNumber, boolean simulateTransientFailure) {
        this.transactionId = transactionId;
        this.requestId = requestId;
        this.accountId = accountId;
        this.transactionType = transactionType;
        this.amount = amount;
        this.currency = currency;
        this.sequenceNumber = sequenceNumber;
        this.simulateTransientFailure = simulateTransientFailure;
        this.status = TransactionStatus.RECEIVED;
        this.attempts = 0;
        this.createdAt = Instant.now();
        this.updatedAt = this.createdAt;
    }

    public void setStatus(TransactionStatus status) { this.status = status; this.updatedAt = Instant.now(); }
    public void setAttempts(int attempts) { this.attempts = attempts; this.updatedAt = Instant.now(); }
    public void setFailureReason(String reason) { this.failureReason = reason; this.updatedAt = Instant.now(); }
    public void clearSimulatedFailure() { this.simulateTransientFailure = false; this.updatedAt = Instant.now(); }

    public Long getId() { return id; }
    public String getTransactionId() { return transactionId; }
    public String getRequestId() { return requestId; }
    public String getAccountId() { return accountId; }
    public TransactionType getTransactionType() { return transactionType; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public long getSequenceNumber() { return sequenceNumber; }
    public TransactionStatus getStatus() { return status; }
    public int getAttempts() { return attempts; }
    public boolean isSimulateTransientFailure() { return simulateTransientFailure; }
    public String getFailureReason() { return failureReason; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
