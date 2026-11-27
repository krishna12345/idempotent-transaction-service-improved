package com.example.transactions.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "ledger_entries", uniqueConstraints = @UniqueConstraint(name = "uk_ledger_transaction", columnNames = "transactionId"))
public class LedgerEntry {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, unique = true)
    private String transactionId;
    @Column(nullable = false)
    private String accountId;
    @Column(nullable = false, precision = 19, scale = 4)
    private BigDecimal amount;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    protected LedgerEntry() {}
    public LedgerEntry(String transactionId, String accountId, BigDecimal amount, String currency) {
        this.transactionId = transactionId; this.accountId = accountId; this.amount = amount; this.currency = currency;
    }
    public Long getId() { return id; }
    public String getTransactionId() { return transactionId; }
    public String getAccountId() { return accountId; }
    public BigDecimal getAmount() { return amount; }
    public String getCurrency() { return currency; }
    public Instant getCreatedAt() { return createdAt; }
}
