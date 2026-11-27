package com.example.transactions.service;

import com.example.transactions.repository.AccountWorkLeaseRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

/** Database-backed lease with owner, expiry, renewal and crash takeover. */
@Service
public class AccountWorkLeaseService {
    private final AccountWorkLeaseRepository leases;
    private final AccountWorkLeaseInitializer initializer;
    private final long leaseMillis;

    public AccountWorkLeaseService(AccountWorkLeaseRepository leases, AccountWorkLeaseInitializer initializer,
            @Value("${app.worker.account-lease-ms:120000}") long leaseMillis) {
        this.leases = leases;
        this.initializer = initializer;
        this.leaseMillis = Math.max(5000, leaseMillis);
    }

    @Transactional
    public boolean tryAcquire(String accountId, String ownerId) {
        ensureExists(accountId);
        Instant now = Instant.now();
        return leases.tryAcquire(accountId, ownerId, now, now.plusMillis(leaseMillis)) == 1;
    }

    @Transactional
    public boolean renew(String accountId, String ownerId) {
        Instant now = Instant.now();
        return leases.renew(accountId, ownerId, now, now.plusMillis(leaseMillis)) == 1;
    }

    @Transactional
    public void release(String accountId, String ownerId) {
        leases.release(accountId, ownerId);
    }

    private void ensureExists(String accountId) {
        try {
            initializer.ensureExists(accountId);
        } catch (DataIntegrityViolationException concurrentCreate) {
            if (!leases.existsById(accountId)) throw concurrentCreate;
        }
    }
}
