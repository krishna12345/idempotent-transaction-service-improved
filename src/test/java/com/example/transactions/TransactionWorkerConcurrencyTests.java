package com.example.transactions;

import com.example.transactions.dto.TransactionRequest;
import com.example.transactions.model.TransactionType;
import com.example.transactions.model.TransactionStatus;
import com.example.transactions.model.TransactionRecord;
import com.example.transactions.repository.AccountBalanceRepository;
import com.example.transactions.repository.LedgerEntryRepository;
import com.example.transactions.repository.TransactionRecordRepository;
import com.example.transactions.service.TransactionIngestionService;
import com.example.transactions.service.TransactionWorker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.concurrent.*;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class TransactionWorkerConcurrencyTests {
    @Autowired TransactionIngestionService ingestion;
    @Autowired TransactionWorker worker;
    @Autowired AccountBalanceRepository balances;
    @Autowired LedgerEntryRepository ledger;
    @Autowired TransactionRecordRepository transactions;

    @Test
    void concurrentWorkersSerializeSameAccountAndPreserveSequence() throws Exception {
        String suffix = "-" + System.nanoTime();
        String account = "CONCURRENT" + suffix;
        ingestion.ingest(request("CREDIT-1" + suffix, "REQ-1" + suffix, account, 1, "10"));
        ingestion.ingest(request("CREDIT-2" + suffix, "REQ-2" + suffix, account, 2, "20"));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Callable<Boolean> task = () -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new TimeoutException("start signal not received");
                return worker.processNextForAccount(account);
            };
            Future<Boolean> first = pool.submit(task);
            Future<Boolean> second = pool.submit(task);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(first.get(10, TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(10, TimeUnit.SECONDS)).isTrue();
        } finally {
            pool.shutdownNow();
        }

        assertThat(balances.findById(account).orElseThrow().getBalance()).isEqualByComparingTo("30");
        assertThat(ledger.countByAccountId(account)).isEqualTo(2);
        assertThat(transactions.findByRequestId("REQ-1" + suffix).orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.PROCESSED);
        assertThat(transactions.findByRequestId("REQ-2" + suffix).orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.PROCESSED);
    }

    @Test
    void concurrentFirstSubmissionsForOneAccountShareOneCursor() throws Exception {
        String suffix = "-" + System.nanoTime();
        String account = "FIRST-INGEST" + suffix;
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Callable<Void> first = () -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new TimeoutException("start signal not received");
                ingestion.ingest(request("FIRST-TXN-1" + suffix, "FIRST-REQ-1" + suffix, account, 1, "4"));
                return null;
            };
            Callable<Void> second = () -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new TimeoutException("start signal not received");
                ingestion.ingest(request("FIRST-TXN-2" + suffix, "FIRST-REQ-2" + suffix, account, 2, "6"));
                return null;
            };
            Future<Void> one = pool.submit(first);
            Future<Void> two = pool.submit(second);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            one.get(10, TimeUnit.SECONDS);
            two.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(transactions.findByRequestId("FIRST-REQ-1" + suffix)).isPresent();
        assertThat(transactions.findByRequestId("FIRST-REQ-2" + suffix)).isPresent();
    }

    @Test
    void concurrentRecoveryOnlyRequeuesStaleRecordOnce() throws Exception {
        String suffix = "-" + System.nanoTime();
        String account = "RECOVERY" + suffix;
        String requestId = "RECOVERY-REQ" + suffix;
        ingestion.ingest(request("RECOVERY-TXN" + suffix, requestId, account, 1, "7"));
        TransactionRecord record = transactions.findByRequestId(requestId).orElseThrow();
        record.setAttempts(1);
        record.setStatus(TransactionStatus.PROCESSING);
        transactions.saveAndFlush(record);
        Instant cutoff = Instant.now().plusSeconds(2);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Callable<Boolean> task = () -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new TimeoutException("start signal not received");
                return worker.recoverStuckRecord(record.getId(), cutoff);
            };
            Future<Boolean> first = pool.submit(task);
            Future<Boolean> second = pool.submit(task);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            boolean firstRecovered = first.get(10, TimeUnit.SECONDS);
            boolean secondRecovered = second.get(10, TimeUnit.SECONDS);
            assertThat(firstRecovered ^ secondRecovered).isTrue();
        } finally {
            pool.shutdownNow();
        }
        assertThat(transactions.findByRequestId(requestId).orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.RETRY_PENDING);
    }

    private TransactionRequest request(String txn, String req, String account, long sequence, String amount) {
        return new TransactionRequest(txn, req, account, TransactionType.CREDIT,
            new BigDecimal(amount), "INR", sequence, false);
    }
}
