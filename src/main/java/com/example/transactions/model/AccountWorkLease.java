package com.example.transactions.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

/** Expiring account-level work claim shared by all service instances using the same database. */
@Entity
@Table(name = "account_work_leases")
public class AccountWorkLease {
    @Id
    @Column(length = 100)
    private String accountId;
    @Column(length = 100)
    private String ownerId;
    private Instant leaseUntil;
    protected AccountWorkLease() {}
    public AccountWorkLease(String accountId) { this.accountId = accountId; }
}
