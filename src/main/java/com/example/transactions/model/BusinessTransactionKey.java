package com.example.transactions.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Durable lock row that serializes concurrent submissions/postings of the same business transaction id. */
@Entity
@Table(name = "business_transaction_keys")
public class BusinessTransactionKey {
    @Id
    @Column(length = 100)
    private String transactionId;
    protected BusinessTransactionKey() {}
    public BusinessTransactionKey(String transactionId) { this.transactionId = transactionId; }
}
