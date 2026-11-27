package com.example.transactions.repository;

import com.example.transactions.model.AccountWorkLease;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;

public interface AccountWorkLeaseRepository extends JpaRepository<AccountWorkLease, String> {
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update AccountWorkLease l set l.ownerId = :ownerId, l.leaseUntil = :leaseUntil " +
           "where l.accountId = :accountId and (l.leaseUntil is null or l.leaseUntil < :now or l.ownerId = :ownerId)")
    int tryAcquire(@Param("accountId") String accountId, @Param("ownerId") String ownerId,
                   @Param("now") Instant now, @Param("leaseUntil") Instant leaseUntil);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update AccountWorkLease l set l.leaseUntil = :leaseUntil " +
           "where l.accountId = :accountId and l.ownerId = :ownerId and l.leaseUntil >= :now")
    int renew(@Param("accountId") String accountId, @Param("ownerId") String ownerId,
              @Param("now") Instant now, @Param("leaseUntil") Instant leaseUntil);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update AccountWorkLease l set l.ownerId = null, l.leaseUntil = null " +
           "where l.accountId = :accountId and l.ownerId = :ownerId")
    int release(@Param("accountId") String accountId, @Param("ownerId") String ownerId);
}
