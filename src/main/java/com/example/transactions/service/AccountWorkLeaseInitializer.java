package com.example.transactions.service;

import com.example.transactions.model.AccountWorkLease;
import com.example.transactions.repository.AccountWorkLeaseRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountWorkLeaseInitializer {
    private final AccountWorkLeaseRepository leases;
    public AccountWorkLeaseInitializer(AccountWorkLeaseRepository leases) { this.leases = leases; }
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void ensureExists(String accountId) {
        if (!leases.existsById(accountId)) leases.saveAndFlush(new AccountWorkLease(accountId));
    }
}
