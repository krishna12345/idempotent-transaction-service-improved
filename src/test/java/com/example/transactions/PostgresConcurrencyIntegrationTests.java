package com.example.transactions;

import com.example.transactions.dto.TransactionRequest;
import com.example.transactions.model.TransactionStatus;
import com.example.transactions.model.TransactionType;
import com.example.transactions.repository.AccountBalanceRepository;
import com.example.transactions.repository.LedgerEntryRepository;
import com.example.transactions.repository.TransactionRecordRepository;
import com.example.transactions.service.TransactionIngestionService;
import com.example.transactions.service.TransactionWorker;
import com.example.transactions.service.AccountWorkLeaseService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;


@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
class PostgresConcurrencyIntegrationTests {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
        .withDatabaseName("transactions")
        .withUsername("test")
        .withPassword("test");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }

    @Autowired TransactionIngestionService ingestion;
    @Autowired TransactionWorker worker;
    @Autowired AccountBalanceRepository balances;
    @Autowired LedgerEntryRepository ledger;
    @Autowired TransactionRecordRepository transactions;
    @Autowired AccountWorkLeaseService leases;

    @Test
    void concurrentWorkersPostSameAccountSequencesExactlyOnce() throws Exception {
        String suffix = "-pg-" + System.nanoTime();
        String account = "PG-ACCOUNT" + suffix;
        ingestion.ingest(request("PG-TXN-1" + suffix, "PG-REQ-1" + suffix, account, 1, "12"));
        ingestion.ingest(request("PG-TXN-2" + suffix, "PG-REQ-2" + suffix, account, 2, "18"));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Callable<Boolean> task = () -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new TimeoutException("start signal not received");
                return worker.processNextForAccount(account);
            };
            Future<Boolean> first = executor.submit(task);
            Future<Boolean> second = executor.submit(task);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            assertThat(first.get(20, TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(20, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
        }

        assertThat(balances.findById(account).orElseThrow().getBalance()).isEqualByComparingTo("30");
        assertThat(ledger.countByAccountId(account)).isEqualTo(2);
        assertThat(transactions.findByRequestId("PG-REQ-1" + suffix).orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.PROCESSED);
        assertThat(transactions.findByRequestId("PG-REQ-2" + suffix).orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.PROCESSED);
    }

    @Test
    void retryAndLedgerPostingRemainConsistentOnPostgres() {
        String suffix = "-pg-retry-" + System.nanoTime();
        String account = "PG-RETRY" + suffix;
        String requestId = "PG-RETRY-REQ" + suffix;
        ingestion.ingest(new TransactionRequest("PG-RETRY-TXN" + suffix, requestId, account,
            TransactionType.CREDIT, new BigDecimal("9"), "INR", 1, true));

        assertThat(worker.processNextForAccount(account)).isFalse();
        assertThat(transactions.findByRequestId(requestId).orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.RETRY_PENDING);
        assertThat(worker.processNextForAccount(account)).isTrue();
        assertThat(ledger.countByAccountId(account)).isEqualTo(1);
        assertThat(balances.findById(account).orElseThrow().getBalance()).isEqualByComparingTo("9");
    }


    @Test
    void concurrentSubmissionsOfSameBusinessIdAreSerializedAcrossAccounts() throws Exception {
        String suffix = "-pg-same-business-" + System.nanoTime();
        String transactionId = "PG-SAME-TXN" + suffix;
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Callable<Void> first = () -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new TimeoutException("start signal not received");
                ingestion.ingest(request(transactionId, "PG-SAME-REQ-A" + suffix, "PG-SAME-A" + suffix, 1, "5"));
                return null;
            };
            Callable<Void> second = () -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new TimeoutException("start signal not received");
                ingestion.ingest(request(transactionId, "PG-SAME-REQ-B" + suffix, "PG-SAME-B" + suffix, 1, "7"));
                return null;
            };
            Future<Void> a = executor.submit(first);
            Future<Void> b = executor.submit(second);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            a.get(20, TimeUnit.SECONDS);
            b.get(20, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
        var a = transactions.findByRequestId("PG-SAME-REQ-A" + suffix).orElseThrow();
        var b = transactions.findByRequestId("PG-SAME-REQ-B" + suffix).orElseThrow();
        assertThat(java.util.List.of(a.getStatus(), b.getStatus()))
            .containsExactlyInAnyOrder(TransactionStatus.RECEIVED, TransactionStatus.DUPLICATE);
    }


    @Test
    void postgresLeasePreventsTwoOwnersClaimingSameAccount() {
        String account = "PG-LEASE-" + System.nanoTime();
        assertThat(leases.tryAcquire(account, "instance-A")).isTrue();
        assertThat(leases.tryAcquire(account, "instance-B")).isFalse();
        assertThat(leases.renew(account, "instance-A")).isTrue();
        leases.release(account, "instance-A");
        assertThat(leases.tryAcquire(account, "instance-B")).isTrue();
        leases.release(account, "instance-B");
    }

    private TransactionRequest request(String txn, String req, String account, long sequence, String amount) {
        return new TransactionRequest(txn, req, account, TransactionType.CREDIT,
            new BigDecimal(amount), "INR", sequence, false);
    }
}
