package com.example.transactions.controller;

import com.example.transactions.dto.*;
import com.example.transactions.service.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.data.domain.Page;
import org.springframework.boot.actuate.health.HealthEndpoint;
import java.util.*;

@RestController
@RequestMapping("/api/v1")
public class TransactionController {
    private final TransactionIngestionService ingestion;
    private final TransactionQueryService query;
    private final BackgroundTransactionProcessor processor;
    private final HealthEndpoint healthEndpoint;

    public TransactionController(TransactionIngestionService ingestion, TransactionQueryService query,
            BackgroundTransactionProcessor processor, HealthEndpoint healthEndpoint) {
        this.ingestion = ingestion;
        this.query = query;
        this.processor = processor;
        this.healthEndpoint = healthEndpoint;
    }

    @PostMapping("/transactions")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public TransactionResponse ingest(@Valid @RequestBody TransactionRequest request) {
        return ingestion.ingest(request);
    }

    @PostMapping("/processing/run")
    public Map<String, String> runNow() {
        processor.processAvailable();
        return Map.of("message", "Processing cycle triggered");
    }

    @GetMapping("/transactions")
    public List<TransactionResponse> all() { return query.allTransactions(); }

    /** Preferred bounded endpoint for transaction history; size is capped at 200. */
    @GetMapping("/transactions/page")
    public Page<TransactionResponse> page(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return query.transactionsPage(page, size);
    }

    @GetMapping("/transactions/{transactionId}")
    public TransactionResponse get(@PathVariable String transactionId) {
        return query.transaction(transactionId).orElseThrow(() ->
            new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found"));
    }

    /** Backwards-compatible health route backed by Actuator's real health contributors. */
    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", healthEndpoint.health().getStatus().getCode());
    }

    @GetMapping("/summary")
    public Map<String, Long> summary() { return query.summary(); }

    @GetMapping("/accounts/{accountId}")
    public Object account(@PathVariable String accountId) { return query.account(accountId); }

}
