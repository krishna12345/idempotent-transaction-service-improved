package com.example.transactions.repository;

import com.example.transactions.model.BusinessTransactionKey;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Optional;

public interface BusinessTransactionKeyRepository extends JpaRepository<BusinessTransactionKey, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select k from BusinessTransactionKey k where k.transactionId = :transactionId")
    Optional<BusinessTransactionKey> findByIdForUpdate(@Param("transactionId") String transactionId);
}
