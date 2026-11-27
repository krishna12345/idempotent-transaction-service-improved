package com.example.transactions.repository;

import com.example.transactions.model.SequenceCursor;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface SequenceCursorRepository extends JpaRepository<SequenceCursor, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from SequenceCursor c where c.accountId = :accountId")
    Optional<SequenceCursor> findByIdForUpdate(@Param("accountId") String accountId);
}
