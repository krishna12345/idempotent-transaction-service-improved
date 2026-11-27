package com.example.transactions.dto;

import com.example.transactions.model.TransactionRecord;
import com.example.transactions.model.TransactionStatus;
import java.time.Instant;
import java.math.BigDecimal;

public record TransactionResponse(String transactionId, String requestId, String accountId,
        long sequenceNumber, TransactionStatus status, int attempts, BigDecimal amount,
        String currency, String failureReason, Instant createdAt) {
    public static TransactionResponse from(TransactionRecord r) {
        return new TransactionResponse(r.getTransactionId(), r.getRequestId(), r.getAccountId(),
            r.getSequenceNumber(), r.getStatus(), r.getAttempts(), r.getAmount(), r.getCurrency(),
            r.getFailureReason(), r.getCreatedAt());
    }
}
