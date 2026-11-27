package com.example.transactions;

import com.example.transactions.dto.TransactionRequest;
import com.example.transactions.model.TransactionStatus;
import com.example.transactions.model.TransactionType;
import com.example.transactions.repository.AccountBalanceRepository;
import com.example.transactions.repository.LedgerEntryRepository;
import com.example.transactions.repository.SequenceCursorRepository;
import com.example.transactions.service.AccountWorkLeaseService;
import org.springframework.jdbc.core.JdbcTemplate;
import java.sql.Timestamp;
import java.time.Instant;
import com.example.transactions.repository.TransactionRecordRepository;
import com.example.transactions.service.TransactionIngestionService;
import com.example.transactions.service.TransactionWorker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/** Regression coverage for queue ordering, duplicate consumption and recovery invariants. */
@SpringBootTest
@Transactional
class TransactionResilienceTests {
    @Autowired TransactionIngestionService ingestion;
    @Autowired TransactionWorker worker;
    @Autowired TransactionRecordRepository transactions;
    @Autowired AccountBalanceRepository balances;
    @Autowired LedgerEntryRepository ledger;
    @Autowired SequenceCursorRepository cursors;
    @Autowired AccountWorkLeaseService leases;
    @Autowired JdbcTemplate jdbc;

    @Test
    void laterSequenceWaitsUntilMissingEarlierSequenceArrives() {
        String suffix = "-gap-" + System.nanoTime();
        String account = "GAP" + suffix;
        ingestion.ingest(request("GAP-T2" + suffix, "GAP-R2" + suffix, account, 2, "7"));

        assertThat(worker.processNextForAccount(account)).isFalse();
        assertThat(ledger.countByAccountId(account)).isZero();
        assertThat(cursors.findById(account).orElseThrow().getNextSequence()).isEqualTo(1);

        ingestion.ingest(request("GAP-T1" + suffix, "GAP-R1" + suffix, account, 1, "5"));
        assertThat(worker.processNextForAccount(account)).isTrue();
        assertThat(worker.processNextForAccount(account)).isTrue();
        assertThat(balances.findById(account).orElseThrow().getBalance()).isEqualByComparingTo("12");
        assertThat(ledger.countByAccountId(account)).isEqualTo(2);
        assertThat(cursors.findById(account).orElseThrow().getNextSequence()).isEqualTo(3);
    }

    @Test
    void duplicateBusinessTransactionIsConsumedWithoutBlockingNextSequence() {
        String suffix = "-duplicate-" + System.nanoTime();
        String firstAccount = "DUP-A" + suffix;
        String secondAccount = "DUP-B" + suffix;
        ingestion.ingest(request("SAME-TXN" + suffix, "SAME-REQ-1" + suffix, firstAccount, 1, "10"));
        ingestion.ingest(request("SAME-TXN" + suffix, "SAME-REQ-2" + suffix, secondAccount, 1, "10"));
        ingestion.ingest(request("NEXT-TXN" + suffix, "NEXT-REQ" + suffix, secondAccount, 2, "4"));

        assertThat(worker.processNextForAccount(firstAccount)).isTrue();
        assertThat(worker.processNextForAccount(secondAccount)).isTrue();
        assertThat(worker.processNextForAccount(secondAccount)).isTrue();

        assertThat(transactions.findByRequestId("SAME-REQ-2" + suffix).orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.DUPLICATE);
        assertThat(transactions.findByRequestId("NEXT-REQ" + suffix).orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.PROCESSED);
        assertThat(balances.findById(secondAccount).orElseThrow().getBalance()).isEqualByComparingTo("4");
        assertThat(ledger.countByAccountId(secondAccount)).isEqualTo(1);
    }

    @Test
    void transientFailureDoesNotAdvanceCursorUntilRetrySucceeds() {
        String suffix = "-retry-cursor-" + System.nanoTime();
        String account = "RETRY-CURSOR" + suffix;
        ingestion.ingest(new TransactionRequest("RETRY-TXN" + suffix, "RETRY-REQ" + suffix,
            account, TransactionType.CREDIT, new BigDecimal("3.25"), "INR", 1, true));

        assertThat(worker.processNextForAccount(account)).isFalse();
        assertThat(cursors.findById(account).orElseThrow().getNextSequence()).isEqualTo(1);
        assertThat(worker.processNextForAccount(account)).isTrue();
        assertThat(cursors.findById(account).orElseThrow().getNextSequence()).isEqualTo(2);
        assertThat(ledger.countByAccountId(account)).isEqualTo(1);
    }


    @Test
    void accountLeaseAllowsOnlyOneOwnerAndCanBeTakenOverAfterExpiry() {
        String account = "LEASE-" + System.nanoTime();
        assertThat(leases.tryAcquire(account, "worker-A")).isTrue();
        assertThat(leases.tryAcquire(account, "worker-B")).isFalse();
        assertThat(leases.renew(account, "worker-A")).isTrue();
        jdbc.update("update account_work_leases set lease_until = ? where account_id = ?",
            Timestamp.from(Instant.now().minusSeconds(10)), account);
        assertThat(leases.tryAcquire(account, "worker-B")).isTrue();
        leases.release(account, "worker-B");
    }

    private TransactionRequest request(String txn, String request, String account,
            long sequence, String amount) {
        return new TransactionRequest(txn, request, account, TransactionType.CREDIT,
            new BigDecimal(amount), "INR", sequence, false);
    }
}
