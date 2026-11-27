package com.example.transactions.service;

import com.example.transactions.dto.*;
import com.example.transactions.model.*;
import com.example.transactions.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.util.Locale;

@Service
public class TransactionIngestionService {
    private final TransactionRecordRepository transactions;
    private final SequenceCursorRepository cursors;
    private final AccountCursorInitializer cursorInitializer;
    private final TransactionMetrics metrics;
    private final BusinessTransactionKeyRepository businessKeys;
    private final BusinessTransactionKeyInitializer businessKeyInitializer;

    public TransactionIngestionService(TransactionRecordRepository transactions, SequenceCursorRepository cursors,
            AccountCursorInitializer cursorInitializer, TransactionMetrics metrics,
            BusinessTransactionKeyRepository businessKeys,
            BusinessTransactionKeyInitializer businessKeyInitializer) {
        this.transactions = transactions;
        this.cursors = cursors;
        this.cursorInitializer = cursorInitializer;
        this.metrics = metrics;
        this.businessKeys = businessKeys;
        this.businessKeyInitializer = businessKeyInitializer;
    }

    @Transactional
    public TransactionResponse ingest(TransactionRequest request) {
        if (transactions.findByRequestId(request.requestId()).isPresent()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "requestId has already been submitted");
        }
        if (transactions.existsByAccountIdAndSequenceNumber(request.accountId(), request.sequenceNumber())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                "sequenceNumber has already been submitted for this account");
        }
        // The cursor is a database-backed mutex. Initialize it in an independent transaction so
        // concurrent first submissions can race on the primary key without poisoning this request.
        try {
            cursorInitializer.ensureExists(request.accountId());
        } catch (DataIntegrityViolationException concurrentCreate) {
            // Another request created the cursor after our existence check. Only suppress the
            // conflict when the expected row is now present; propagate unrelated constraint errors.
            if (!cursors.existsById(request.accountId())) throw concurrentCreate;
        }
        try {
            businessKeyInitializer.ensureExists(request.transactionId());
        } catch (DataIntegrityViolationException concurrentCreate) {
            if (!businessKeys.existsById(request.transactionId())) throw concurrentCreate;
        }
        // Serialize same-business-id submissions so the duplicate decision is race-safe.
        businessKeys.findByIdForUpdate(request.transactionId()).orElseThrow();
        TransactionRecord record = new TransactionRecord(
            request.transactionId(), request.requestId(), request.accountId(),
            request.transactionType(), request.amount(), request.currency().toUpperCase(Locale.ROOT),
            request.sequenceNumber(), request.simulateTransientFailure());
        if (transactions.existsByTransactionId(request.transactionId())) {
            record.setStatus(TransactionStatus.DUPLICATE);
            record.setFailureReason("Business transactionId was already submitted");
        }
        TransactionResponse response = TransactionResponse.from(transactions.save(record));
        metrics.accepted();
        return response;
    }
}
