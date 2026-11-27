package com.example.transactions.model;

import jakarta.persistence.*;

@Entity
@Table(name = "account_sequence_cursor")
public class SequenceCursor {
    @Id private String accountId;
    @Column(nullable = false) private long nextSequence = 1;
    protected SequenceCursor() {}
    public SequenceCursor(String accountId) { this.accountId = accountId; }
    public long getNextSequence() { return nextSequence; }
    public void advance() { nextSequence++; }
}
