package com.example.transactions.service;

import com.example.transactions.dto.TransactionResponse;
import com.example.transactions.model.*;
import com.example.transactions.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import java.util.*;

@Service
public class TransactionQueryService {
    private final TransactionRecordRepository transactions;
    private final AccountBalanceRepository balances;
    private final LedgerEntryRepository ledger;
    private final SequenceCursorRepository cursors;

    public TransactionQueryService(TransactionRecordRepository transactions, AccountBalanceRepository balances,
            LedgerEntryRepository ledger, SequenceCursorRepository cursors) {
        this.transactions = transactions; this.balances = balances; this.ledger = ledger; this.cursors = cursors;
    }

    public List<TransactionResponse> allTransactions() {
        return transactions.findAllByOrderByCreatedAtAsc().stream().map(TransactionResponse::from).toList();
    }

    /** Bounded read path for clients that need to browse large transaction histories. */
    public Page<TransactionResponse> transactionsPage(int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.max(1, Math.min(size, 200));
        Pageable pageable = PageRequest.of(safePage, safeSize);
        return transactions.findAllByOrderByCreatedAtAscIdAsc(pageable).map(TransactionResponse::from);
    }
    public Optional<TransactionResponse> transaction(String transactionId) {
        return transactions.findFirstByTransactionIdOrderByCreatedAtAsc(transactionId)
            .map(TransactionResponse::from);
    }
    public Map<String, Long> summary() {
        Map<String, Long> result = new LinkedHashMap<>();
        for (TransactionStatus status : TransactionStatus.values()) {
            result.put(status.name(), 0L);
        }
        for (Object[] row : transactions.countGroupedByStatus()) {
            result.put(((TransactionStatus) row[0]).name(), (Long) row[1]);
        }
        result.put("TOTAL", (long) transactions.count());
        return result;
    }
    public Object account(String accountId) {
        AccountBalance balance = balances.findById(accountId).orElse(null);
        SequenceCursor cursor = cursors.findById(accountId).orElse(null);
        return Map.of(
            "accountId", accountId,
            "balance", balance == null ? "0.0000" : balance.getBalance(),
            "currency", balance == null ? "" : balance.getCurrency(),
            "nextExpectedSequence", cursor == null ? 1 : cursor.getNextSequence(),
            "ledgerEntries", ledger.countByAccountId(accountId)
        );
    }
}
