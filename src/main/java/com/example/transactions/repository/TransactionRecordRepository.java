package com.example.transactions.repository;

import com.example.transactions.model.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import java.time.Instant;
import java.util.*;

public interface TransactionRecordRepository extends JpaRepository<TransactionRecord, Long> {
    Optional<TransactionRecord> findByRequestId(String requestId);
    boolean existsByTransactionId(String transactionId);
    boolean existsByAccountIdAndSequenceNumber(String accountId, long sequenceNumber);
    Optional<TransactionRecord> findFirstByTransactionIdOrderByCreatedAtAsc(String transactionId);
    Optional<TransactionRecord> findFirstByAccountIdAndSequenceNumberAndStatusInOrderByCreatedAtAsc(
            String accountId, long sequenceNumber, Collection<TransactionStatus> statuses);
    List<TransactionRecord> findAllByOrderByCreatedAtAsc();
    Page<TransactionRecord> findAllByOrderByCreatedAtAscIdAsc(Pageable pageable);
    List<TransactionRecord> findByStatusIn(Collection<TransactionStatus> statuses);
    @Query("select t.id from TransactionRecord t where t.status = :status " +
           "and t.updatedAt < :cutoff and t.id > :afterId order by t.id")
    List<Long> findNextStaleIds(@Param("status") TransactionStatus status,
                                @Param("cutoff") Instant cutoff,
                                @Param("afterId") Long afterId,
                                Pageable pageable);

    @Query("select t.accountId from TransactionRecord t where t.id = :id")
    Optional<String> findAccountIdById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from TransactionRecord t where t.id = :id")
    Optional<TransactionRecord> findByIdForUpdate(@Param("id") Long id);

    /** Keyset-paged account discovery avoids loading every active account into coordinator memory. */
    @Query("select distinct t.accountId from TransactionRecord t " +
           "where t.status in :statuses and t.accountId > :afterAccountId order by t.accountId")
    List<String> findNextEligibleAccountIds(@Param("statuses") Collection<TransactionStatus> statuses,
                                             @Param("afterAccountId") String afterAccountId,
                                             org.springframework.data.domain.Pageable pageable);

    @Query("select t.status, count(t) from TransactionRecord t group by t.status")
    List<Object[]> countGroupedByStatus();
}
