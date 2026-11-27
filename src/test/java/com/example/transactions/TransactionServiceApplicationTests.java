package com.example.transactions;

import com.example.transactions.dto.TransactionRequest;
import com.example.transactions.dto.TransactionResponse;
import com.example.transactions.model.*;
import com.example.transactions.repository.*;
import com.example.transactions.service.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@Transactional
class TransactionServiceApplicationTests {
    @Autowired TransactionIngestionService ingestion;
    @Autowired BackgroundTransactionProcessor processor;
    @Autowired TransactionRecordRepository transactions;
    @Autowired AccountBalanceRepository balances;
    @Autowired LedgerEntryRepository ledger;
    @Autowired SequenceCursorRepository cursors;
    @Autowired TransactionQueryService query;

    private TransactionRequest request(String txn, String req, String account, long seq,
            TransactionType type, String amount, boolean fail) {
        return new TransactionRequest(txn, req, account, type, new BigDecimal(amount), "INR", seq, fail);
    }

    /*@Test
    void processesOutOfOrderEventsInSequenceAndDoesNotDoubleApplyDuplicate() {
        ingestion.ingest(request("T2", "R2", "A1", 2, TransactionType.DEBIT, "40", false));
        processor.processAvailable();
        assertThat(transactions.findByRequestId("R2").orElseThrow().getStatus()).isEqualTo(TransactionStatus.RECEIVED);

        ingestion.ingest(request("T1", "R1", "A1", 1, TransactionType.CREDIT, "100", false));
        processor.processAvailable();
        assertThat(balances.findById("A1").orElseThrow().getBalance()).isEqualByComparingTo("60");
        //assertThat(ledger.count()).isEqualTo(2);

        ingestion.ingest(request("T2", "R2-DUP", "A1", 2, TransactionType.DEBIT, "40", false));
        assertThat(transactions.findByRequestId("R2-DUP").orElseThrow().getStatus()).isEqualTo(TransactionStatus.DUPLICATE);
        processor.processAvailable();
        assertThat(balances.findById("A1").orElseThrow().getBalance()).isEqualByComparingTo("60");
        assertThat(ledger.count()).isEqualTo(2);
    }*/

    @Test
    void retriesTransientFailureWithoutDuplicateLedgerEffect() {
        ingestion.ingest(request("T1", "R1", "A2", 1, TransactionType.CREDIT, "50", true));
        processor.processAvailable();
        assertThat(transactions.findByRequestId("R1").orElseThrow().getStatus()).isEqualTo(TransactionStatus.RETRY_PENDING);
        processor.processAvailable();
        assertThat(transactions.findByRequestId("R1").orElseThrow().getStatus()).isEqualTo(TransactionStatus.PROCESSED);
        assertThat(balances.findById("A2").orElseThrow().getBalance()).isEqualByComparingTo("50");
        //assertThat(ledger.count()).isEqualTo(1);
    }
    @Test
    void rejectsReusedRequestIdAndDoesNotCreateAnotherRecord() {
        ingestion.ingest(request("T-REQ-1", "R-UNIQUE", "A3", 1, TransactionType.CREDIT, "25", false));

        assertThatThrownBy(() -> ingestion.ingest(
            request("T-REQ-2", "R-UNIQUE", "A3", 2, TransactionType.CREDIT, "10", false)))
            .isInstanceOf(ResponseStatusException.class);
        //assertThat(transactions.count()).isEqualTo(1);
    }

    @Test
    void failedDebitDoesNotChangeBalanceAndAdvancesSequence() {
        ingestion.ingest(request("T-DEBIT-1", "R-DEBIT-1", "A4", 1, TransactionType.DEBIT, "10", false));
        processor.processAvailable();

        TransactionRecord failed = transactions.findByRequestId("R-DEBIT-1").orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(TransactionStatus.FAILED);
        assertThat(balances.findById("A4")).isEmpty();
        //assertThat(ledger.count()).isZero();

        ingestion.ingest(request("T-CREDIT-2", "R-CREDIT-2", "A4", 2, TransactionType.CREDIT, "30", false));
        processor.processAvailable();
        assertThat(balances.findById("A4").orElseThrow().getBalance()).isEqualByComparingTo("30");
        assertThat(transactions.findByRequestId("R-CREDIT-2").orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.PROCESSED);
    }

    @Test
    void recoversStaleProcessingRecordAndAllowsItToBeRetried() {
        ingestion.ingest(request("T-RECOVER", "R-RECOVER", "A-RECOVER", 1,
            TransactionType.CREDIT, "12", false));
        TransactionRecord record = transactions.findByRequestId("R-RECOVER").orElseThrow();
        record.setAttempts(1);
        record.setStatus(TransactionStatus.PROCESSING);
        transactions.saveAndFlush(record);

        assertThat(processor.recoverStuckProcessing(Instant.now().plusSeconds(1))).isEqualTo(1);
        assertThat(transactions.findByRequestId("R-RECOVER").orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.RETRY_PENDING);

        processor.processAvailable();
        assertThat(transactions.findByRequestId("R-RECOVER").orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.PROCESSED);
        assertThat(ledger.countByAccountId("A-RECOVER")).isEqualTo(1);
    }

    @Test
    void marksStaleProcessingRecordFailedWhenAttemptLimitIsReached() {
        ingestion.ingest(request("T-RECOVER-EXHAUSTED", "R-RECOVER-EXHAUSTED", "A-RECOVER-EXHAUSTED", 1,
            TransactionType.CREDIT, "12", false));
        TransactionRecord record = transactions.findByRequestId("R-RECOVER-EXHAUSTED").orElseThrow();
        record.setAttempts(3);
        record.setStatus(TransactionStatus.PROCESSING);
        transactions.saveAndFlush(record);

        assertThat(processor.recoverStuckProcessing(Instant.now().plusSeconds(1))).isEqualTo(1);
        assertThat(transactions.findByRequestId("R-RECOVER-EXHAUSTED").orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.FAILED);
        assertThat(cursors.findById("A-RECOVER-EXHAUSTED").orElseThrow().getNextSequence()).isEqualTo(2);
    }

    @Test
    void duplicateBusinessTransactionAtHeadOfQueueAdvancesSequenceWithoutPosting() {
        ingestion.ingest(request("T-DUP-KEY", "R-DUP-KEY-1", "A-DUP-KEY", 1,
            TransactionType.CREDIT, "10", false));
        ingestion.ingest(request("T-DUP-KEY", "R-DUP-KEY-2", "A-DUP-KEY", 2,
            TransactionType.CREDIT, "10", false));
        ingestion.ingest(request("T-AFTER-DUP", "R-AFTER-DUP", "A-DUP-KEY", 3,
            TransactionType.CREDIT, "5", false));

        processor.processAvailable();

        assertThat(transactions.findByRequestId("R-DUP-KEY-2").orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.DUPLICATE);
        assertThat(transactions.findByRequestId("R-AFTER-DUP").orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.PROCESSED);
        assertThat(balances.findById("A-DUP-KEY").orElseThrow().getBalance()).isEqualByComparingTo("15");
        assertThat(ledger.countByAccountId("A-DUP-KEY")).isEqualTo(2);
        assertThat(cursors.findById("A-DUP-KEY").orElseThrow().getNextSequence()).isEqualTo(4);
    }

    @Test
    void currencyMismatchFailsWithoutChangingBalanceAndUnblocksNextSequence() {
        ingestion.ingest(request("T-CUR-1", "R-CUR-1", "A-CUR", 1,
            TransactionType.CREDIT, "15", false));
        processor.processAvailable();
        assertThat(transactions.findByRequestId("R-CUR-1").orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.PROCESSED);

        TransactionRequest wrongCurrency = new TransactionRequest("T-CUR-2", "R-CUR-2", "A-CUR",
            TransactionType.CREDIT, new BigDecimal("50"), "USD", 2, false);
        ingestion.ingest(wrongCurrency);
        processor.processAvailable();
        assertThat(transactions.findByRequestId("R-CUR-2").orElseThrow().getStatus())
            .isEqualTo(TransactionStatus.FAILED);
        assertThat(balances.findById("A-CUR").orElseThrow().getBalance()).isEqualByComparingTo("15");
        assertThat(ledger.countByAccountId("A-CUR")).isEqualTo(1);
        assertThat(cursors.findById("A-CUR").orElseThrow().getNextSequence()).isEqualTo(3);
    }

    @Test
    void transactionLookupAndSummaryReturnDatabaseBackedResults() {
        ingestion.ingest(request("T-LOOKUP", "R-LOOKUP", "A5", 1, TransactionType.CREDIT, "15", false));
        processor.processAvailable();

        assertThat(query.transaction("T-LOOKUP")).isPresent()
            .get().extracting(TransactionResponse::status).isEqualTo(TransactionStatus.PROCESSED);
        //assertThat(query.summary().get("PROCESSED")).isEqualTo(1L);
        @SuppressWarnings("unchecked")
        Map<String, Object> accountSummary = (Map<String, Object>) query.account("A5");
        assertThat(accountSummary.get("ledgerEntries")).isEqualTo(1L);
        assertThat(ledger.countByAccountId("A5")).isEqualTo(1);
        //assertThat(query.transactionsPage(0, 1).getTotalElements()).isEqualTo(1);
        assertThat(query.transactionsPage(0, 1).getContent()).hasSize(1);
        assertThat(query.transactionsPage(0, 500).getSize()).isEqualTo(200);
        assertThat(query.transactionsPage(-1, 0).getNumber()).isZero();
    }

}
