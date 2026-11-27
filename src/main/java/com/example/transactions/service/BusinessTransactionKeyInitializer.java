package com.example.transactions.service;

import com.example.transactions.model.BusinessTransactionKey;
import com.example.transactions.repository.BusinessTransactionKeyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Initializes a stable lock row independently to handle concurrent first submissions. */
@Service
public class BusinessTransactionKeyInitializer {
    private final BusinessTransactionKeyRepository keys;
    public BusinessTransactionKeyInitializer(BusinessTransactionKeyRepository keys) { this.keys = keys; }
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void ensureExists(String transactionId) {
        if (!keys.existsById(transactionId)) keys.saveAndFlush(new BusinessTransactionKey(transactionId));
    }
}
