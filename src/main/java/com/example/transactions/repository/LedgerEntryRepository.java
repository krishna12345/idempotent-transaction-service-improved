package com.example.transactions.repository;

import com.example.transactions.model.LedgerEntry;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {
    boolean existsByTransactionId(String transactionId);
    long countByAccountId(String accountId);
}
